;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.webview
  "JavaFX WebView island for :ui/webview (:cloview/webview).

  Wraps javafx.scene.web.WebView inside a StackPane with a strong JNI GC reference to the
  Java bridge callback object (JSObject.setMember holds only a weak reference in OpenJFX
  WebKit) and exposes the unified `window.cloview` bidirectional JS bridge contract:
    - `window.cloview.postMessage(payload)` -> `:on-message` (decoded Clojure data)
    - `:bridge-data` -> `window.cloview.onHostData(fn)` / `window.cloview.hostData` /
      `CustomEvent('cloview:host-data', {detail: data})`

  Cross-host lifecycle & timing guarantees:
    - Monotonic `:load-token` guards `:on-load`, `:on-error`, and `:on-message` so stale
      callbacks queued across rapid `:src` switches or unmount are dropped.
    - On `Worker$State/SUCCEEDED`, `window.cloview` bootstrap runs first, followed strictly by
      `:init-script` -> initial `:bridge-data` delivery -> `:on-load` (any `:init-script`
      exception routes to `:on-error` and suppresses `:on-load`).
    - Pre-init timing note (OpenJFX WebKit vs WebView2): unlike WebView2's
      `AddScriptToExecuteOnDocumentCreatedAsync`, OpenJFX WebKit attaches `window.__cloviewHost`
      on `Worker$State/SUCCEEDED`. Inline `<script>` calls executed during `{:html ...}`
      parsing before `SUCCEEDED` are captured by `inject-queue-shim` (`window.__cloviewQueue`)
      and flushed once the bridge attaches (and Cloview's `\"widget/render\"` HTML bundles embed
      their own bridge script), whereas custom external `{:file ...}` or `{:url ...}` pages on
      JavaFX should invoke `window.cloview` after `DOMContentLoaded` / `load` or on the
      `cloview:host-data` event."
  (:require [cljfx.component :as component]
            [cljfx.composite :as composite]
            [cljfx.fx.stack-pane :as fx.stack-pane]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [cloview.fx.codec :as codec])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.concurrent Worker$State]
           [javafx.geometry Pos]
           [javafx.scene.layout StackPane]
           [javafx.scene.web WebEngine WebView]
           [netscape.javascript JSObject]))

(set! *warn-on-reflection* true)

(definterface ICloViewJsBridge
  (^void postMessage [^String json]))

(deftype CloViewJsBridge [handler]
  ICloViewJsBridge
  (^void postMessage [_ ^String json]
    (handler json)))

(def ^:private queue-shim-tag
  "<script id=\"cloview-preinit-shim\">(function(){var w=window,q=w.__cloviewQueue=w.__cloviewQueue||[],c=w.cloview=w.cloview||{};c._listeners=c._listeners||[];if(typeof c.postMessage!=='function'){c.postMessage=function(p){var j=JSON.stringify(p===undefined?null:p);if(w.__cloviewHost&&typeof w.__cloviewHost.postMessage==='function'){w.__cloviewHost.postMessage(j);}else{q.push(j);}};}if(typeof c.onHostData!=='function'){c.onHostData=function(fn){if(typeof fn==='function'){c._listeners.push(fn);if(c.hostData!==undefined){try{fn(c.hostData);}catch(e){}}}};}if(typeof c._deliverHostData!=='function'){c._deliverHostData=function(d){c.hostData=d;var ls=c._listeners?c._listeners.slice():[];for(var i=0;i<ls.length;i++){try{ls[i](d);}catch(e){}}if(typeof c._onHostData==='function'){try{c._onHostData(d);}catch(e){}}try{w.dispatchEvent(new CustomEvent('cloview:host-data',{detail:d}));}catch(e){}};}})();</script>")

(def ^:private bootstrap-js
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
       if (typeof c._onHostData === 'function') {
         try { c._onHostData(data); } catch (e) {}
       }
       try {
         w.dispatchEvent(new CustomEvent('cloview:host-data', {detail: data}));
       } catch (e) {}
     };
     w.__cloviewQueue = [];
     for (var i = 0; i < q.length; i++) {
       if (w.__cloviewHost && typeof w.__cloviewHost.postMessage === 'function') {
         w.__cloviewHost.postMessage(q[i]);
       }
     }
   })();")

(defn inject-queue-shim
  "Inject the `window.cloview` pre-SUCCEEDED queue shim into `html` before user scripts."
  ^String [^String html]
  (let [s (str html)]
    (cond
      (str/includes? s "id=\"cloview-preinit-shim\"")
      s

      (re-find #"(?i)<head(?:\s[^>]*)?>" s)
      (str/replace-first s #"(?i)<head(?:\s[^>]*)?>" #(str % queue-shim-tag))

      (re-find #"(?i)<html(?:\s[^>]*)?>" s)
      (str/replace-first s #"(?i)<html(?:\s[^>]*)?>" #(str % "<head>" queue-shim-tag "</head>"))

      :else
      (str queue-shim-tag s))))

(defn- fire-listener-later! [state-atom k token-guard payload]
  (Platform/runLater
   (fn []
     (let [st @state-atom]
       (when (and (not (:disposed? st))
                  (or (not= k :on-message) (not (:idle-blank? st)))
                  (or (nil? token-guard) (= token-guard (:load-token st))))
         (when-some [^ChangeListener l (get st k)]
           (.changed l nil nil payload)))))))

(defn- post-web-error! [state-atom token src msg]
  (let [st @state-atom]
    (when (and (not (:disposed? st))
               (= token (:load-token st))
               (not= token (:err-token st)))
      (swap! state-atom assoc :err-token token :loaded-ok? false)
      (fire-listener-later! state-atom :on-error token {:src src :error (str msg)}))))

(defn- deliver-bridge-data! [^WebEngine engine state-atom bridge-data]
  (try
    (let [json (codec/write-json bridge-data)]
      (swap! state-atom assoc :delivered-bridge-data bridge-data :has-delivered-bridge-data? true)
      (.executeScript engine (str "window.cloview && window.cloview._deliverHostData(" json ");")))
    (catch Throwable _
      nil)))

(defn- handle-js-post-message! [state-atom ^String json-str]
  (let [st @state-atom]
    (when (and (some? json-str) (not (:disposed? st)) (not (:idle-blank? st)))
      (let [msg-token (:load-token st)
            parsed (try
                     [::ok (codec/read-json json-str {:keywordize? true})]
                     (catch Throwable _
                       [::malformed nil]))]
        (when (= ::ok (first parsed))
          (fire-listener-later! state-atom :on-message msg-token (second parsed)))))))

(defn- idle-blank-html ^String [bg]
  (let [s (str (or bg "#ffffff"))
        safe-bg (if (re-matches #"#[0-9A-Fa-f]{3,8}|rgba?\([0-9.,\s%]+\)|[A-Za-z-]+" s)
                  s
                  "#ffffff")]
    (str "<!DOCTYPE html><html><body style=\"margin:0;background:" safe-bg ";\"></body></html>")))

(defn- load-webview-src! [^WebEngine engine state-atom has-src? src bg]
  (let [token (long (inc (long (:load-token @state-atom 0))))
        blank-html (idle-blank-html bg)]
    (swap! state-atom assoc
           :load-token token
           :err-token nil
           :active-src src
           :loaded-ok? false
           :has-delivered-bridge-data? false
           :delivered-bridge-data nil)
    (cond
      (or (not has-src?) (nil? src))
      (do
        (swap! state-atom assoc :idle-blank? true)
        (.loadContent engine blank-html))

      (string? src)
      (if (str/blank? src)
        (do
          (swap! state-atom assoc :idle-blank? true)
          (.loadContent engine blank-html)
          (post-web-error! state-atom token src "Empty WebView URL"))
        (do
          (swap! state-atom assoc :idle-blank? false)
          (.load engine src)))

      (map? src)
      (cond
        (contains? src :file)
        (let [p (str (:file src))
              f (io/file p)]
          (if (and (not (str/blank? p)) (.isFile f))
            (do
              (swap! state-atom assoc :idle-blank? false)
              (.load engine (str (.toURI f))))
            (do
              (swap! state-atom assoc :idle-blank? true)
              (.loadContent engine blank-html)
              (post-web-error! state-atom token src (str "WebView file not found: " p)))))

        (contains? src :url)
        (let [u (str (:url src))]
          (if (str/blank? u)
            (do
              (swap! state-atom assoc :idle-blank? true)
              (.loadContent engine blank-html)
              (post-web-error! state-atom token src "Empty WebView :url"))
            (do
              (swap! state-atom assoc :idle-blank? false)
              (.load engine u))))

        (contains? src :html)
        (do
          (swap! state-atom assoc :idle-blank? false)
          (.loadContent engine (inject-queue-shim (str (:html src)))))

        :else
        (do
          (swap! state-atom assoc :idle-blank? true)
          (.loadContent engine blank-html)
          (post-web-error! state-atom token src (str "Unsupported WebView :src " (pr-str src)))))

      :else
      (do
        (swap! state-atom assoc :idle-blank? true)
        (.loadContent engine blank-html)
        (post-web-error! state-atom token src (str "Unsupported WebView :src " (pr-str src)))))))

(defn- ensure-webview-node! [^StackPane sp]
  (let [props (.getProperties sp)]
    (or (.get props ::bundle)
        (let [wv (doto (WebView.)
                   (.setMinSize 0.0 0.0)
                   (.setMaxSize Double/MAX_VALUE Double/MAX_VALUE)
                   (.setContextMenuEnabled false))
              engine (.getEngine wv)
              state-atom (atom {:has-src? false
                                :src ::uninitialized
                                :background "#ffffff"
                                :init-script nil
                                :has-bridge-data? false
                                :bridge-data nil
                                :load-token 0
                                :idle-blank? true
                                :loaded-ok? false
                                :disposed? false})
              bridge (CloViewJsBridge.
                      (fn [^String json-str]
                        (handle-js-post-message! state-atom json-str)))
              worker (.getLoadWorker engine)
              state-listener
              (reify ChangeListener
                (changed [_ _ _ new-state]
                  (let [st @state-atom
                        token (:load-token st)
                        cur-src (:active-src st)]
                    (when (and (not (:disposed? st)) (not (:idle-blank? st)))
                      (cond
                        (= new-state Worker$State/SUCCEEDED)
                        (try
                          (let [^JSObject win (.executeScript engine "window")]
                            (.setMember win "__cloviewHost" bridge))
                          (.executeScript engine bootstrap-js)
                          (let [init-js (:init-script @state-atom)]
                            (when (and (string? init-js) (not (str/blank? init-js)))
                              (.executeScript engine ^String init-js)))
                          (swap! state-atom assoc :loaded-ok? true)
                          (let [st' @state-atom]
                            (when (:has-bridge-data? st')
                              (deliver-bridge-data! engine state-atom (:bridge-data st'))))
                          (fire-listener-later! state-atom :on-load token {:src cur-src})
                          (catch Throwable e
                            (post-web-error! state-atom token cur-src
                                             (or (.getMessage e) (str e)))))

                        (= new-state Worker$State/FAILED)
                        (let [ex (.getException worker)
                              msg (or (some-> ex .getMessage)
                                      (some-> ex str)
                                      (str "Failed to load WebView source: " (pr-str cur-src)))]
                          (post-web-error! state-atom token cur-src msg)))))))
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
          ;; CRITICAL: JSObject.setMember holds only a weak JNI reference in JavaFX WebKit;
          ;; retain strong references on both Node properties maps so JVM GC never collects bridge.
          (.put props ::bridge bridge)
          (.put (.getProperties wv) ::bridge bridge)
          (.put props ::bundle bundle)
          bundle))))

(defn webview-state
  "Inspect the current state of a mounted `:cloview/webview` StackPane (for smoke tests)."
  [^StackPane sp]
  (let [{:keys [^WebEngine engine state]} (ensure-webview-node! sp)
        st @state]
    {:src (:src st)
     :loaded-ok? (boolean (:loaded-ok? st))
     :location (.getLocation engine)
     :has-bridge-data? (boolean (:has-bridge-data? st))
     :bridge-data (:bridge-data st)
     :disposed? (boolean (:disposed? st))}))

(defn eval-js!
  "Evaluate `script` on the mounted WebEngine of `sp` (must run on the FX Application Thread)."
  [^StackPane sp ^String script]
  (let [{:keys [^WebEngine engine]} (ensure-webview-node! sp)]
    (.executeScript engine script)))

(defn dispose-webview!
  "Mark the WebView disposed and unload active document content."
  [^StackPane sp]
  (when-some [{:keys [^WebView wv ^WebEngine engine state ^ChangeListener state-listener]}
              (.get (.getProperties sp) ::bundle)]
    (swap! state assoc :disposed? true :idle-blank? true :loaded-ok? false)
    (try
      (.removeListener (.stateProperty (.getLoadWorker engine)) state-listener)
      (catch Throwable _ nil))
    (try
      (.loadContent engine "")
      (catch Throwable _ nil))
    (.remove (.getProperties sp) ::bridge)
    (.remove (.getProperties wv) ::bridge))
  nil)

(defn- listener-mutator [k]
  (mutator/adder-remover
   (fn [^StackPane sp ^ChangeListener l]
     (let [{:keys [state]} (ensure-webview-node! sp)]
       (swap! state assoc k l)))
   (fn [^StackPane sp ^ChangeListener l]
     (let [{:keys [state]} (ensure-webview-node! sp)]
       (swap! state (fn [s] (if (identical? l (get s k)) (dissoc s k) s)))))))

(defn- apply-webview-spec! [^StackPane sp spec]
  (let [{:keys [^WebEngine engine state]} (ensure-webview-node! sp)
        old @state
        has-src? (boolean (:has-src? spec))
        src (:src spec)
        bg (or (:background spec) "#ffffff")
        init-script (:init-script spec)
        has-bd? (boolean (:has-bridge-data? spec))
        bd (:bridge-data spec)
        src-changed? (or (= ::uninitialized (:src old))
                         (not= has-src? (:has-src? old))
                         (not= src (:src old)))
        bg-changed? (not= bg (:background old))
        bd-changed? (or (not= has-bd? (:has-delivered-bridge-data? old))
                        (not= bd (:delivered-bridge-data old)))]
    (swap! state assoc
           :has-src? has-src?
           :src src
           :background bg
           :init-script init-script
           :has-bridge-data? has-bd?
           :bridge-data bd)
    (cond
      src-changed?
      (load-webview-src! engine state has-src? src bg)

      (and (:idle-blank? @state) bg-changed? (or (not has-src?) (nil? src)))
      (.loadContent engine (idle-blank-html bg))

      (and (:loaded-ok? @state) has-bd? bd-changed?)
      (deliver-bridge-data! engine state bd))))

(def ^:private base-webview-lifecycle
  (composite/describe StackPane
    :ctor []
    :prop-order {:cloview/on-web-message 0
                 :cloview/on-web-load 0
                 :cloview/on-web-error 0
                 :cloview/webview-spec 1}
    :props (merge fx.stack-pane/props
                  {:cloview/on-web-message (prop/make (listener-mutator :on-message)
                                                      lifecycle/change-listener)
                   :cloview/on-web-load (prop/make (listener-mutator :on-load)
                                                   lifecycle/change-listener)
                   :cloview/on-web-error (prop/make (listener-mutator :on-error)
                                                    lifecycle/change-listener)
                   :cloview/webview-spec (prop/make (mutator/setter apply-webview-spec!)
                                                    lifecycle/scalar)})))

(def webview
  (lifecycle/annotate
   (with-meta
     [::webview base-webview-lifecycle]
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
            (dispose-webview! inst)))
        (lifecycle/delete base comp opts))})
   :cloview/webview))
