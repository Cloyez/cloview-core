;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.stream-view
  "JavaFX host lifecycles for Stage 4 `:ui/markdown-view` (`:cloview/markdown-view`) and
  `:ui/stream-view` (`:cloview/stream-view`).

  - `:cloview/markdown-view`: mounts a persistent `WebView` initialized once with
    `cloview.core.markdown/shell-html`, pushing `{:type \"doc\" ...}` and live `--cv-*`
    palette updates through `window.__cvDeliver` without reloading the HTML document.
  - `:cloview/stream-view`:
    - `:format :plain | :log`: zero-WebView native read-only monospaced `TextArea`
      subscribing to `cloview.core.stream/subscribe!`, appending coalesced delta batches
      via `.appendText`, trimming excess leading lines past `:max-lines`, tracking
      `< 24 px` Smart Follow-Bottom, and unsubscribing cleanly on `:stream-id` switch or
      unmount.
    - `:format :markdown` (default): persistent `WebView` initialized once with
      `markdown/shell-html {:stream? true}`, pushing `stream-reset`, `stream-delta`, and
      live theme CSS variable updates with zero page reload."
  (:require [cljfx.component :as component]
            [cljfx.composite :as composite]
            [cljfx.fx.stack-pane :as fx.stack-pane]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [cloview.core.markdown :as markdown]
            [cloview.core.stream :as stream]
            [cloview.core.theme :as core-theme]
            [cloview.fx.codec :as codec]
            [cloview.javafx.webview :as jfx-webview])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.concurrent Worker$State]
           [javafx.event EventHandler]
           [javafx.geometry Bounds Pos]
           [javafx.scene Node]
           [javafx.scene.control ScrollPane TextArea]
           [javafx.scene.input ScrollEvent]
           [javafx.scene.layout StackPane]
           [javafx.scene.web WebEngine WebView]
           [netscape.javascript JSObject]))

(set! *warn-on-reflection* true)

(def ^:private bridge-bootstrap-js
  "(function(){
     var w = window;
     var q = Array.isArray(w.__cloviewQueue) ? w.__cloviewQueue.slice() : [];
     var old = w.cloview || {};
     var listeners = Array.isArray(old._listeners) ? old._listeners : [];
     var c = w.cloview = old;
     c._listeners = listeners;
     c.postMessage = function(payload) {
       var json = JSON.stringify(payload === undefined ? null : payload);
       if (w.__cloviewHost && typeof w.__cloviewHost.postMessage === 'function') {
         w.__cloviewHost.postMessage(json);
       } else {
         (w.__cloviewQueue = w.__cloviewQueue || []).push(json);
       }
     };
     c.onHostData = function(fn) {
       if (typeof fn === 'function') {
         c._listeners.push(fn);
         if (c.hostData !== undefined) {
           try { fn(c.hostData); } catch (e) {}
         }
       }
     };
     c._deliverHostData = function(data) {
       c.hostData = data;
       var ls = c._listeners ? c._listeners.slice() : [];
       for (var i = 0; i < ls.length; i++) {
         try { ls[i](data); } catch (e) {}
       }
     };
     w.__cloviewQueue = [];
     for (var i = 0; i < q.length; i++) {
       if (w.__cloviewHost && typeof w.__cloviewHost.postMessage === 'function') {
         w.__cloviewHost.postMessage(q[i]);
       }
     }
   })();")

(defn- fire-later! [state-atom listener-kw payload]
  (Platform/runLater
   (fn []
     (let [st @state-atom]
       (when-not (:disposed? st)
         (when-some [^ChangeListener l (get st listener-kw)]
           (.changed l nil nil payload)))))))

(defn- listener-mutator [ensure-fn k]
  (mutator/adder-remover
   (fn [^StackPane sp ^ChangeListener l]
     (let [{:keys [state]} (ensure-fn sp)]
       (swap! state assoc k l)))
   (fn [^StackPane sp ^ChangeListener l]
     (let [{:keys [state]} (ensure-fn sp)]
       (swap! state (fn [s] (if (identical? l (get s k)) (dissoc s k) s)))))))

(defn- route-inbound-web-msg! [state-atom ^String json-str]
  (when (and (some? json-str) (not (:disposed? @state-atom)))
    (let [parsed (try
                   [::ok (codec/read-json json-str {:keywordize? true})]
                   (catch Throwable _
                     [::bad nil]))]
      (when (= ::ok (first parsed))
        (let [msg (second parsed)]
          (when (map? msg)
            (case (:type msg)
              "citation-click"
              (fire-later! state-atom :on-citation-click
                           {:kind (keyword (or (not-empty (str (:kind msg ""))) "doc"))
                            :id (str (:id msg ""))
                            :href (str (:href msg ""))})

              "link-click"
              (let [ext? (boolean (:external msg))]
                (fire-later! state-atom :on-link-click
                             {:href (str (:href msg ""))
                              :external? ext?
                              :external ext?}))

              "copy-code"
              (fire-later! state-atom :on-copy-code
                           {:lang (str (:lang msg ""))
                            :code (str (:code msg ""))})

              "follow-state"
              (let [pinned? (boolean (:pinned msg))]
                (swap! state-atom assoc :pinned? pinned?)
                (fire-later! state-atom :on-follow-change pinned?))

              nil)))))))

(defn- send-web-msg! [^WebEngine engine state-atom msg-map]
  (let [json (codec/write-json msg-map)]
    (if (:web-ready? @state-atom)
      (try
        (swap! state-atom update :push-count (fnil inc 0))
        (.executeScript engine (str "window.__cvDeliver && window.__cvDeliver(" json ");"))
        (catch Throwable _ nil))
      (swap! state-atom update :pending-web-msgs (fnil conj []) json))))

(defn- flush-pending-web-msgs! [^WebEngine engine state-atom]
  (let [[old _] (swap-vals! state-atom assoc :pending-web-msgs [])]
    (doseq [json (:pending-web-msgs old)]
      (try
        (swap! state-atom update :push-count (fnil inc 0))
        (.executeScript engine (str "window.__cvDeliver && window.__cvDeliver(" json ");"))
        (catch Throwable _ nil)))))

;; ---------------------------------------------------------------------------
;; :cloview/markdown-view

(defn- resolve-markdown-source [spec]
  (cond
    (:has-markdown? spec)
    {:ok? true :markdown (str (:markdown spec "")) :src {:markdown true}}

    (and (:has-src? spec) (some? (:src spec)))
    (let [src (:src spec)]
      (cond
        (and (map? src) (contains? src :markdown))
        {:ok? true :markdown (str (:markdown src "")) :src src}

        (and (map? src) (contains? src :file))
        (let [p (str (:file src ""))
              f (io/file p)]
          (if (and (not (str/blank? p)) (.isFile f))
            (try
              {:ok? true :markdown (slurp f :encoding "UTF-8") :src src}
              (catch Throwable e
                {:ok? false :error (or (.getMessage e) (str e)) :src src}))
            {:ok? false :error (str "Markdown file not found: " p) :src src}))

        :else
        {:ok? false :error (str "Unsupported :ui/markdown-view :src " (pr-str src)) :src src}))

    :else
    {:ok? true :markdown "" :src nil}))

(defn- ensure-markdown-node! [^StackPane sp]
  (let [props (.getProperties sp)]
    (or (.get props ::md-bundle)
        (let [wv (doto (WebView.)
                   (.setMinSize 0.0 0.0)
                   (.setMaxSize Double/MAX_VALUE Double/MAX_VALUE)
                   (.setContextMenuEnabled false))
              engine (.getEngine wv)
              state-atom (atom {:initialized? false
                                :web-ready? false
                                :disposed? false
                                :load-count 0
                                :push-count 0
                                :pending-web-msgs []
                                :markdown nil
                                :src ::uninit
                                :allow-html? true
                                :math? true
                                :design :fluent
                                :theme :light
                                :css-vars nil})
              bridge (jfx-webview/->CloViewJsBridge
                      (fn [^String json-str]
                        (route-inbound-web-msg! state-atom json-str)))
              worker (.getLoadWorker engine)
              state-listener
              (reify ChangeListener
                (changed [_ _ _ new-state]
                  (when-not (:disposed? @state-atom)
                    (cond
                      (= new-state Worker$State/SUCCEEDED)
                      (try
                        (let [^JSObject win (.executeScript engine "window")]
                          (.setMember win "__cloviewHost" bridge))
                        (.executeScript engine bridge-bootstrap-js)
                        (swap! state-atom assoc :web-ready? true)
                        (flush-pending-web-msgs! engine state-atom)
                        (fire-later! state-atom :on-load {:src (:active-src @state-atom)})
                        (catch Throwable e
                          (fire-later! state-atom :on-error
                                       {:src (:active-src @state-atom)
                                        :error (or (.getMessage e) (str e))})))

                      (= new-state Worker$State/FAILED)
                      (let [ex (.getException worker)]
                        (fire-later! state-atom :on-error
                                     {:src (:active-src @state-atom)
                                      :error (or (some-> ex .getMessage)
                                                 "Markdown WebView failed to load")}))))))
              bundle {:wv wv
                      :engine engine
                      :state state-atom
                      :bridge bridge
                      :state-listener state-listener}]
          (.setAlignment sp Pos/CENTER)
          (let [^java.util.List ch (.getChildren sp)]
            (.clear ch)
            (.add ch wv))
          (.addListener (.stateProperty worker) state-listener)
          (.put props ::md-bridge bridge)
          (.put (.getProperties wv) ::md-bridge bridge)
          (.put props ::md-bundle bundle)
          bundle))))

(defn- apply-markdown-spec! [^StackPane sp spec]
  (let [{:keys [^WebEngine engine state]} (ensure-markdown-node! sp)
        old @state
        design (or (:design spec) :fluent)
        theme (or (:theme spec) :light)
        allow-html? (if (contains? spec :allow-html?) (boolean (:allow-html? spec)) true)
        math? (if (contains? spec :math?) (boolean (:math? spec)) true)
        css-vars (markdown/palette-css-vars design theme)
        src-changed? (or (not (:initialized? old))
                         (not= (:has-markdown? spec) (:has-markdown? old))
                         (not= (:markdown spec) (:raw-markdown old))
                         (not= (:has-src? spec) (:has-src? old))
                         (not= (:src spec) (:raw-src old)))
        res (if src-changed?
              (resolve-markdown-source spec)
              {:ok? true :markdown (:markdown old "") :src (:active-src old)})
        doc-md (if (:ok? res) (:markdown res) "")
        doc-changed? (or (not (:initialized? old))
                         (not= doc-md (:markdown old))
                         (not= allow-html? (:allow-html? old))
                         (not= math? (:math? old)))
        theme-changed? (not= css-vars (:css-vars old))]
    (swap! state assoc
           :has-markdown? (:has-markdown? spec)
           :raw-markdown (:markdown spec)
           :has-src? (:has-src? spec)
           :raw-src (:src spec)
           :active-src (:src res)
           :markdown doc-md
           :allow-html? allow-html?
           :math? math?
           :design design
           :theme theme
           :css-vars css-vars)
    (when (and src-changed? (not (:ok? res)))
      (fire-later! state :on-error {:src (:src res) :error (:error res)}))
    (cond
      (not (:initialized? old))
      (let [html (markdown/shell-html {:design design
                                       :theme theme
                                       :allow-html? allow-html?
                                       :math? math?
                                       :stream? false
                                       :initial-markdown doc-md})]
        (swap! state assoc
               :initialized? true
               :web-ready? false
               :load-count (inc (long (:load-count old 0)))
               :pending-web-msgs [])
        (.loadContent engine html))

      doc-changed?
      (send-web-msg! engine state
                     (cond-> {:type "doc"
                              :markdown doc-md
                              :allowHtml allow-html?
                              :math math?}
                       theme-changed? (assoc :cssVars css-vars)))

      theme-changed?
      (send-web-msg! engine state {:type "theme" :cssVars css-vars}))))

(defn dispose-markdown-view! [^StackPane sp]
  (when-some [{:keys [^WebView wv ^WebEngine engine state ^ChangeListener state-listener]}
              (.get (.getProperties sp) ::md-bundle)]
    (swap! state assoc :disposed? true :web-ready? false :pending-web-msgs [])
    (try (.removeListener (.stateProperty (.getLoadWorker engine)) state-listener)
         (catch Throwable _ nil))
    (try (.loadContent engine "") (catch Throwable _ nil))
    (.remove (.getProperties sp) ::md-bridge)
    (.remove (.getProperties wv) ::md-bridge))
  nil)

(defn markdown-view-state
  "Inspect mounted `:cloview/markdown-view` state (for headless smoke verification)."
  [^StackPane sp]
  (let [{:keys [state]} (ensure-markdown-node! sp)
        st @state]
    {:loaded-ok? (boolean (:web-ready? st))
     :load-count (long (:load-count st 0))
     :push-count (long (:push-count st 0))
     :design (:design st)
     :theme (:theme st)
     :disposed? (boolean (:disposed? st))}))

(defn eval-markdown-js!
  "Evaluate `script` on a mounted `:cloview/markdown-view` WebEngine."
  [^StackPane sp ^String script]
  (let [{:keys [^WebEngine engine]} (ensure-markdown-node! sp)]
    (.executeScript engine script)))

(def ^:private base-markdown-view-lifecycle
  (composite/describe StackPane
    :ctor []
    :prop-order {:cloview/on-md-citation-click 0
                 :cloview/on-md-link-click 0
                 :cloview/on-md-copy-code 0
                 :cloview/on-md-load 0
                 :cloview/on-md-error 0
                 :cloview/markdown-spec 1}
    :props (merge fx.stack-pane/props
                  {:cloview/on-md-citation-click (prop/make (listener-mutator ensure-markdown-node! :on-citation-click)
                                                            lifecycle/change-listener)
                   :cloview/on-md-link-click (prop/make (listener-mutator ensure-markdown-node! :on-link-click)
                                                        lifecycle/change-listener)
                   :cloview/on-md-copy-code (prop/make (listener-mutator ensure-markdown-node! :on-copy-code)
                                                       lifecycle/change-listener)
                   :cloview/on-md-load (prop/make (listener-mutator ensure-markdown-node! :on-load)
                                                  lifecycle/change-listener)
                   :cloview/on-md-error (prop/make (listener-mutator ensure-markdown-node! :on-error)
                                                   lifecycle/change-listener)
                   :cloview/markdown-spec (prop/make (mutator/setter apply-markdown-spec!)
                                                     lifecycle/scalar)})))

(def markdown-view
  (lifecycle/annotate
   (with-meta
     [::markdown-view base-markdown-view-lifecycle]
     {`lifecycle/create
      (fn [[_ base] desc opts]
        (lifecycle/create base desc opts))
      `lifecycle/advance
      (fn [[_ base] comp desc opts]
        (lifecycle/advance base comp desc opts))
      `lifecycle/delete
      (fn [[_ base] comp opts]
        (when-some [inst (component/instance comp)]
          (when (instance? StackPane inst)
            (dispose-markdown-view! inst)))
        (lifecycle/delete base comp opts))})
   :cloview/markdown-view))

;; ---------------------------------------------------------------------------
;; :cloview/stream-view (:format :plain | :log | :markdown)

(defn trim-cut-index
  "Return the character index `cut` (`0` when no trimming is needed) so `(subs s cut)`
  retains at most `max-lines` trailing lines. Trailing newline does not count as an
  extra blank line."
  ^long [^String s ^long max-lines]
  (let [len (.length s)
        eff-len (if (and (pos? len) (= \newline (.charAt s (dec len))))
                  (dec len)
                  len)]
    (if (or (<= max-lines 0) (<= eff-len 0))
      0
      (loop [i (dec eff-len)
             newlines 0]
        (if (< i 0)
          0
          (if (= \newline (.charAt s i))
            (let [nl (inc newlines)]
              (if (>= nl max-lines)
                (inc i)
                (recur (dec i) nl)))
            (recur (dec i) newlines)))))))

(defn- style-log-textarea! [^TextArea ta design theme]
  (let [p (core-theme/palette (or design :fluent) (or theme :light))
        bg (:bg-surface p)
        fg (:text-primary p)
        border (:border-subtle p)]
    (.setStyle ta
               (str "-fx-control-inner-background: " bg "; "
                    "-fx-background-color: " bg "; "
                    "-fx-text-fill: " fg "; "
                    "-fx-border-color: " border "; "
                    "-fx-border-width: 1px; "
                    "-fx-font-family: \"Cascadia Mono\", \"Consolas\", \"Courier New\", monospace; "
                    "-fx-font-size: 12px;"))))

(defn- textarea-distance-from-bottom ^double [^TextArea ta]
  (if-some [^Node n (.lookup ta ".scroll-pane")]
    (if (instance? ScrollPane n)
      (let [^ScrollPane sp n
            ^Node content (.getContent sp)
            ^Bounds cb (when content (.getBoundsInLocal content))
            ^Bounds vp (.getViewportBounds sp)
            ch (if cb (.getHeight cb) 0.0)
            vh (if vp (.getHeight vp) 0.0)
            overflow (max 0.0 (- ch vh))
            vmin (.getVmin sp)
            vmax (.getVmax sp)
            vrange (- vmax vmin)
            frac (if (> vrange 0.0)
                   (max 0.0 (min 1.0 (/ (- (.getVvalue sp) vmin) vrange)))
                   1.0)]
        (* overflow (- 1.0 frac)))
      0.0)
    0.0))

(defn- update-pinned-state! [state-atom ^double dist-px]
  (let [now-pinned? (< dist-px 24.0)
        prev-pinned? (boolean (:pinned? @state-atom true))]
    (when (not= now-pinned? prev-pinned?)
      (swap! state-atom assoc :pinned? now-pinned?)
      (fire-later! state-atom :on-follow-change now-pinned?))))

(defn- scroll-textarea-to-bottom! [^TextArea ta state-atom]
  (when (and (:follow-bottom? @state-atom true) (:pinned? @state-atom true))
    (swap! state-atom assoc :writing-scroll? true)
    (try
      (.setScrollTop ta Double/MAX_VALUE)
      (when-some [^Node n (.lookup ta ".scroll-pane")]
        (when (instance? ScrollPane n)
          (.setVvalue ^ScrollPane n (.getVmax ^ScrollPane n))))
      (finally
        (swap! state-atom assoc :writing-scroll? false)))))

(defn- set-textarea-content! [^TextArea ta state-atom ^String raw-text]
  (let [max-l (long (:max-lines @state-atom 2000))
        s (or raw-text "")
        cut (trim-cut-index s max-l)
        trimmed (if (pos? cut) (subs s cut) s)]
    (swap! state-atom assoc :writing-scroll? true)
    (try
      (.setText ta trimmed)
      (finally
        (swap! state-atom assoc :writing-scroll? false)))
    (scroll-textarea-to-bottom! ta state-atom)))

(defn- append-textarea-delta! [^TextArea ta state-atom ^String delta]
  (when (and (some? delta) (pos? (.length delta)))
    (let [max-l (long (:max-lines @state-atom 2000))]
      (swap! state-atom assoc :writing-scroll? true)
      (try
        (.appendText ta delta)
        (let [cur (.getText ta)
              cut (trim-cut-index cur max-l)]
          (when (pos? cut)
            (.deleteText ta 0 (int cut))))
        (finally
          (swap! state-atom assoc :writing-scroll? false)))
      (scroll-textarea-to-bottom! ta state-atom))))

(defn- unsubscribe-current! [state-atom]
  (let [[old _] (swap-vals! state-atom assoc :unsubscribe! nil :sub-target nil)]
    (when-some [u (:unsubscribe! old)]
      (try (u) (catch Throwable _ nil)))))

(defn- ensure-stream-node! [^StackPane sp]
  (let [props (.getProperties sp)]
    (or (.get props ::stream-bundle)
        (let [listener-key [::jfx-stream (Object.)]
              state-atom (atom {:listener-key listener-key
                                :mode nil
                                :ta nil
                                :wv nil
                                :engine nil
                                :web-ready? false
                                :web-initialized? false
                                :load-count 0
                                :push-count 0
                                :pending-web-msgs []
                                :unsubscribe! nil
                                :sub-target nil
                                :follow-bottom? true
                                :pinned? true
                                :writing-scroll? false
                                :max-lines 2000
                                :allow-html? true
                                :math? true
                                :design :fluent
                                :theme :light
                                :css-vars nil
                                :disposed? false})
              bundle {:sp sp :state state-atom}]
          (.setAlignment sp Pos/CENTER)
          (.put props ::stream-bundle bundle)
          bundle))))

(defn- mount-text-mode! [^StackPane sp state-atom fmt spec]
  (when-some [^WebEngine eng (:engine @state-atom)]
    (when-some [^ChangeListener sl (:state-listener @state-atom)]
      (try (.removeListener (.stateProperty (.getLoadWorker eng)) sl) (catch Throwable _ nil)))
    (try (.loadContent eng "") (catch Throwable _ nil)))
  (.remove (.getProperties sp) ::stream-bridge)
  (let [ta (or (:ta @state-atom)
               (let [t (doto (TextArea.)
                         (.setEditable false)
                         (.setMinSize 0.0 0.0)
                         (.setMaxSize Double/MAX_VALUE Double/MAX_VALUE))]
                 (.addListener (.scrollTopProperty t)
                               (reify ChangeListener
                                 (changed [_ _ _ _]
                                   (when-not (or (:disposed? @state-atom)
                                                 (:writing-scroll? @state-atom))
                                     (update-pinned-state! state-atom
                                                           (textarea-distance-from-bottom t))))))
                 (.addEventFilter t ScrollEvent/SCROLL
                                  (reify EventHandler
                                    (handle [_ _]
                                      (Platform/runLater
                                       (fn []
                                         (when-not (or (:disposed? @state-atom)
                                                       (:writing-scroll? @state-atom))
                                           (update-pinned-state! state-atom
                                                                 (textarea-distance-from-bottom t))))))))
                 t))
        wrap? (if (some? (:wrap? spec)) (boolean (:wrap? spec)) (= fmt :plain))]
    (.setWrapText ^TextArea ta wrap?)
    (style-log-textarea! ta (:design spec) (:theme spec))
    (let [^java.util.List ch (.getChildren sp)]
      (when-not (and (= 1 (.size ch)) (identical? ta (.get ch 0)))
        (.clear ch)
        (.add ch ta)))
    (swap! state-atom assoc
           :mode :text
           :ta ta
           :wv nil
           :engine nil
           :state-listener nil
           :web-ready? false
           :web-initialized? false
           :pending-web-msgs [])
    ta))

(defn- mount-markdown-mode! [^StackPane sp state-atom spec]
  (if (and (= :markdown (:mode @state-atom)) (:wv @state-atom))
    (:engine @state-atom)
    (let [wv (doto (WebView.)
               (.setMinSize 0.0 0.0)
               (.setMaxSize Double/MAX_VALUE Double/MAX_VALUE)
               (.setContextMenuEnabled false))
          engine (.getEngine wv)
          bridge (jfx-webview/->CloViewJsBridge
                  (fn [^String json-str]
                    (route-inbound-web-msg! state-atom json-str)))
          worker (.getLoadWorker engine)
          state-listener
          (reify ChangeListener
            (changed [_ _ _ new-state]
              (when (and (not (:disposed? @state-atom))
                         (= :markdown (:mode @state-atom)))
                (cond
                  (= new-state Worker$State/SUCCEEDED)
                  (try
                    (let [^JSObject win (.executeScript engine "window")]
                      (.setMember win "__cloviewHost" bridge))
                    (.executeScript engine bridge-bootstrap-js)
                    (swap! state-atom assoc :web-ready? true)
                    (flush-pending-web-msgs! engine state-atom)
                    (fire-later! state-atom :on-load {:stream-id (second (:sub-target @state-atom))})
                    (catch Throwable e
                      (fire-later! state-atom :on-error
                                   {:stream-id (second (:sub-target @state-atom))
                                    :error (or (.getMessage e) (str e))})))

                  (= new-state Worker$State/FAILED)
                  (let [ex (.getException worker)]
                    (fire-later! state-atom :on-error
                                 {:stream-id (second (:sub-target @state-atom))
                                  :error (or (some-> ex .getMessage)
                                             "Stream WebView failed to load")}))))))
          design (or (:design spec) :fluent)
          theme (or (:theme spec) :light)
          allow-html? (if (contains? spec :allow-html?) (boolean (:allow-html? spec)) true)
          math? (if (contains? spec :math?) (boolean (:math? spec)) true)
          follow? (if (contains? spec :follow-bottom?) (boolean (:follow-bottom? spec)) true)
          html (markdown/shell-html {:design design
                                     :theme theme
                                     :allow-html? allow-html?
                                     :math? math?
                                     :stream? true
                                     :follow-bottom? follow?})]
      (.addListener (.stateProperty worker) state-listener)
      (.put (.getProperties sp) ::stream-bridge bridge)
      (.put (.getProperties wv) ::stream-bridge bridge)
      (let [^java.util.List ch (.getChildren sp)]
        (.clear ch)
        (.add ch wv))
      (swap! state-atom assoc
             :mode :markdown
             :ta nil
             :wv wv
             :engine engine
             :state-listener state-listener
             :web-initialized? true
             :web-ready? false
             :load-count (inc (long (:load-count @state-atom 0)))
             :pending-web-msgs [])
      (.loadContent engine html)
      engine)))

(defn- subscribe-stream-target! [state-atom reg stream-id]
  (unsubscribe-current! state-atom)
  (when (some? stream-id)
    (let [target [reg stream-id]
          lkey (:listener-key @state-atom)
          on-batch
          (fn [batch]
            (let [st @state-atom]
              (when (and (not (:disposed? st)) (= target (:sub-target st)))
                (if (= :text (:mode st))
                  (when-some [^TextArea ta (:ta st)]
                    (if (:reset? batch)
                      (do
                        (when (:follow-bottom? st true)
                          (swap! state-atom assoc :pinned? true))
                        (set-textarea-content! ta state-atom ""))
                      (append-textarea-delta! ta state-atom (:text batch ""))))
                  (when-some [^WebEngine eng (:engine st)]
                    (if (:reset? batch)
                      (send-web-msg! eng state-atom {:type "stream-reset" :text ""})
                      (when (pos? (count (:text batch "")))
                        (send-web-msg! eng state-atom {:type "stream-delta"
                                                       :text (:text batch "")}))))))))
          {:keys [snapshot unsubscribe!]} (stream/subscribe! reg stream-id lkey on-batch)]
      (swap! state-atom assoc :sub-target target :unsubscribe! unsubscribe!)
      snapshot)))

(defn- apply-stream-spec! [^StackPane sp spec]
  (let [{:keys [state]} (ensure-stream-node! sp)
        old @state
        fmt (case (:format spec :markdown) (:plain :log) (:format spec) :markdown)
        want-mode (if (or (= fmt :plain) (= fmt :log)) :text :markdown)
        reg (let [r (:registry spec)]
              (if (stream/registry? r) r stream/default-registry))
        stream-id (:stream-id spec)
        target [reg stream-id]
        follow? (if (contains? spec :follow-bottom?) (boolean (:follow-bottom? spec)) true)
        max-l (max 1 (long (or (:max-lines spec) 2000)))
        allow-html? (if (contains? spec :allow-html?) (boolean (:allow-html? spec)) true)
        math? (if (contains? spec :math?) (boolean (:math? spec)) true)
        design (or (:design spec) :fluent)
        theme (or (:theme spec) :light)
        css-vars (markdown/palette-css-vars design theme)
        mode-changed? (not= want-mode (:mode old))
        target-changed? (or mode-changed? (not= target (:sub-target old)))
        theme-changed? (or (not= design (:design old))
                           (not= theme (:theme old))
                           (not= css-vars (:css-vars old)))
        follow-changed? (not= follow? (:follow-bottom? old))
        doc-opts-changed? (or (not= allow-html? (:allow-html? old))
                              (not= math? (:math? old)))]
    (swap! state assoc
           :follow-bottom? follow?
           :max-lines max-l
           :allow-html? allow-html?
           :math? math?
           :design design
           :theme theme
           :css-vars css-vars)
    (if (= want-mode :text)
      (let [^TextArea ta (mount-text-mode! sp state fmt spec)]
        (when (and follow-changed? follow?)
          (swap! state assoc :pinned? true)
          (scroll-textarea-to-bottom! ta state))
        (when target-changed?
          (when follow? (swap! state assoc :pinned? true))
          (let [snap (subscribe-stream-target! state reg stream-id)]
            (set-textarea-content! ta state (:text snap "")))))
      (let [^WebEngine eng (mount-markdown-mode! sp state spec)]
        (cond
          target-changed?
          (let [snap (subscribe-stream-target! state reg stream-id)]
            (when follow? (swap! state assoc :pinned? true))
            (send-web-msg! eng state {:type "stream-reset"
                                      :text (:text snap "")
                                      :followBottom follow?
                                      :allowHtml allow-html?
                                      :math math?
                                      :cssVars css-vars}))

          (or theme-changed? doc-opts-changed?)
          (send-web-msg! eng state {:type "theme"
                                    :allowHtml allow-html?
                                    :math math?
                                    :cssVars css-vars}))
        (when (and (not target-changed?) follow-changed?)
          (send-web-msg! eng state {:type "follow" :followBottom follow?}))))))

(defn dispose-stream-view! [^StackPane sp]
  (when-some [{:keys [state]} (.get (.getProperties sp) ::stream-bundle)]
    (unsubscribe-current! state)
    (let [{:keys [^WebView wv ^WebEngine engine ^ChangeListener state-listener]} @state]
      (swap! state assoc :disposed? true :web-ready? false :pending-web-msgs [])
      (when (and engine state-listener)
        (try (.removeListener (.stateProperty (.getLoadWorker engine)) state-listener)
             (catch Throwable _ nil)))
      (when engine
        (try (.loadContent engine "") (catch Throwable _ nil)))
      (.remove (.getProperties sp) ::stream-bridge)
      (when wv
        (.remove (.getProperties wv) ::stream-bridge))))
  nil)

(defn stream-view-state
  "Inspect mounted `:cloview/stream-view` state (for headless smoke verification)."
  [^StackPane sp]
  (let [{:keys [state]} (ensure-stream-node! sp)
        st @state
        ^TextArea ta (:ta st)]
    {:mode (:mode st)
     :stream-id (second (:sub-target st))
     :subscribed? (fn? (:unsubscribe! st))
     :text (when ta (.getText ta))
     :web-ready? (boolean (:web-ready? st))
     :load-count (long (:load-count st 0))
     :push-count (long (:push-count st 0))
     :pinned? (boolean (:pinned? st true))
     :design (:design st)
     :theme (:theme st)
     :disposed? (boolean (:disposed? st))}))

(defn eval-stream-js!
  "Evaluate `script` on a mounted `:format :markdown` `:cloview/stream-view` WebEngine."
  [^StackPane sp ^String script]
  (let [{:keys [state]} (ensure-stream-node! sp)
        ^WebEngine eng (:engine @state)]
    (when eng
      (.executeScript eng script))))

(def ^:private base-stream-view-lifecycle
  (composite/describe StackPane
    :ctor []
    :prop-order {:cloview/on-stream-citation-click 0
                 :cloview/on-stream-link-click 0
                 :cloview/on-stream-copy-code 0
                 :cloview/on-stream-follow-change 0
                 :cloview/on-stream-load 0
                 :cloview/on-stream-error 0
                 :cloview/stream-spec 1}
    :props (merge fx.stack-pane/props
                  {:cloview/on-stream-citation-click (prop/make (listener-mutator ensure-stream-node! :on-citation-click)
                                                                lifecycle/change-listener)
                   :cloview/on-stream-link-click (prop/make (listener-mutator ensure-stream-node! :on-link-click)
                                                            lifecycle/change-listener)
                   :cloview/on-stream-copy-code (prop/make (listener-mutator ensure-stream-node! :on-copy-code)
                                                           lifecycle/change-listener)
                   :cloview/on-stream-follow-change (prop/make (listener-mutator ensure-stream-node! :on-follow-change)
                                                               lifecycle/change-listener)
                   :cloview/on-stream-load (prop/make (listener-mutator ensure-stream-node! :on-load)
                                                      lifecycle/change-listener)
                   :cloview/on-stream-error (prop/make (listener-mutator ensure-stream-node! :on-error)
                                                       lifecycle/change-listener)
                   :cloview/stream-spec (prop/make (mutator/setter apply-stream-spec!)
                                                   lifecycle/scalar)})))

(def stream-view
  (lifecycle/annotate
   (with-meta
     [::stream-view base-stream-view-lifecycle]
     {`lifecycle/create
      (fn [[_ base] desc opts]
        (lifecycle/create base desc opts))
      `lifecycle/advance
      (fn [[_ base] comp desc opts]
        (lifecycle/advance base comp desc opts))
      `lifecycle/delete
      (fn [[_ base] comp opts]
        (when-some [inst (component/instance comp)]
          (when (instance? StackPane inst)
            (dispose-stream-view! inst)))
        (lifecycle/delete base comp opts))})
   :cloview/stream-view))
