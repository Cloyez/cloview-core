;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns greeter.javafx.smoke
  "Off-screen JavaFX smoke test (verify step 03).

  Mounts the Greeter in a hidden stage through the real cljfx renderer, simulates typing,
  dispatches [:app/set-name \"Ada\"] and [:app/greet], checks the live JavaFX nodes, then
  mounts the kitchen sink (every V1 tag), applies prop patches and reports per-tag
  results. Writes JSON (default verify/out/03-jvm-cljfx-smoke.json); exit code 0 when
  every critical Greeter check passed.

    clj -M:smoke-javafx [out.json]"
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [cloview.core.components :as comp]
            [cloview.core.i18n :as i18n]
            [cloview.core.memo :as memo]
            [cloview.core.store :as st]
            [cloview.core.stream :as stream]
            [cloview.fx.clipboard :as clipboard]
            [cloview.javafx.app :as app]
            [cloview.javafx.plot-canvas :as plot-canvas]
            [cloview.javafx.stream-view :as stream-view]
            [cloview.javafx.theme :as jfx-theme]
            [cloview.javafx.webview :as webview]
            [cloview.verify.report :as report]
            [greeter.core :as g]
            [greeter.kitchen-sink :as ks])
  (:import [java.nio.file Files Path]
           [java.util Base64]
           [javafx.application Platform]
           [javafx.event Event]
           [javafx.geometry Orientation]
           [javafx.scene Cursor Node Parent Scene]
           [javafx.scene.control Button CheckBox ComboBox ContextMenu Label MenuItem ProgressBar
            ScrollPane Separator SeparatorMenuItem Slider SplitPane Tab TabPane TextArea TextField
            ToggleButton]
           [javafx.scene.effect DropShadow]
           [javafx.scene.image ImageView]
           [javafx.scene.input ContextMenuEvent ScrollEvent ScrollEvent$HorizontalTextScrollUnits
            ScrollEvent$VerticalTextScrollUnits]
           [javafx.scene.layout StackPane]
           [javafx.scene.paint Color]
           [javafx.scene.shape Rectangle]
           [javafx.stage Stage Window]))

(set! *warn-on-reflection* true)

(def ^:private timeout-ms 20000)

(defn- on-fx
  "Run (f) on the JavaFX Application Thread and wait for its value (rethrows)."
  [f]
  (if (Platform/isFxApplicationThread)
    (f)
    (let [p (promise)]
      (Platform/runLater (fn [] (deliver p (try [nil (f)] (catch Throwable e [e nil])))))
      (let [r (deref p timeout-ms ::timeout)]
        (when (= r ::timeout) (throw (ex-info "FX thread timeout" {})))
        (let [[e v] r] (if e (throw e) v))))))

(defn- settle!
  "Let queued FX-thread work (posted dispatches, cljfx renders) run: renders are posted
  with runLater, so a few FIFO round-trips drain them."
  []
  (dotimes [_ 5] (on-fx (fn [] nil))))

(defn- children-of [^Node n]
  (cond-> []
    (instance? ScrollPane n) (conj (.getContent ^ScrollPane n))
    (instance? TabPane n) (into (keep #(.getContent ^Tab %)) (.getTabs ^TabPane n))
    (instance? SplitPane n) (into (.getItems ^SplitPane n))
    (instance? Parent n) (into (.getChildrenUnmodifiable ^Parent n))))

(defn- lookup ^Node [^Stage stage id]
  (when-some [root (some-> stage .getScene .getRoot)]
    (let [seen (java.util.IdentityHashMap.)]
      (letfn [(walk [^Node n]
                (when (and n (not (.containsKey seen n)))
                  (.put seen n true)
                  (if (= id (.getId n))
                    n
                    (some walk (children-of n)))))]
        (walk root)))))

(defn- mount!
  "Mount `view` for `store` in a hidden stage; returns the Stage."
  ([store view title errors] (mount! store view title errors {}))
  ([store view title errors extra-opts]
   (let [stage-p (promise)
         {:keys [mounted]} (app/start! (merge {:store store
                                               :view view
                                               :title title
                                               :showing false
                                               :install-effects? false
                                               :error-handler (fn [^Throwable e]
                                                                (swap! errors conj (str e))
                                                                (.printStackTrace e))
                                               :wrap-desc (fn [desc]
                                                            {:fx/type fx/ext-on-instance-lifecycle
                                                             :on-created #(deliver stage-p %)
                                                             :desc desc})}
                                              extra-opts))]
     (deref mounted timeout-ms nil)
     (settle!)
     (let [stage (deref stage-p timeout-ms nil)]
       (when-not stage (throw (ex-info (str "stage for " title " was not created") {})))
       stage))))

(defn- greeter-checks! [rep]
  (let [events (atom [])
        errors (atom [])
        store (st/create-store {:db g/initial-db
                                :on-event (fn [e _] (swap! events conj e))})
        ^Stage stage (mount! store g/root "greeter smoke" errors)
        ^TextField tf (on-fx #(lookup stage "name"))
        ^Label title (on-fx #(lookup stage "title"))]
    (report/check! rep "greeter/textfield-found" true (instance? TextField tf))
    (report/check! rep "greeter/modena-native-default"
                   [(jfx-theme/modena-variant-uri)]
                   (on-fx #(vec (.getStylesheets (.getScene stage))))
                   {:critical? false})
    (report/check! rep "greeter/title-text" "Greeter" (on-fx #(.getText title)))
    (on-fx #(.applyCss (.getRoot (.getScene stage))))
    (report/check! rep "greeter/title-font-size" 20.0 (on-fx #(.getSize (.getFont title))))
    (report/check! rep "greeter/title-bold" true
                   (on-fx #(boolean (re-find #"(?i)bold" (.getStyle (.getFont title))))))
    (report/check! rep "greeter/title-color" "0x3366ccff"
                   (on-fx #(str (.getTextFill title))) {:critical? false})
    ;; simulated typing: the user edits the field, the store follows
    (on-fx #(do (.setText tf "A") (.positionCaret tf 1)))
    (settle!)
    (on-fx #(do (.setText tf "Ad") (.positionCaret tf 2)))
    (settle!)
    (report/check! rep "typing/db-follows-user" "Ad" (:name (st/db store)))
    (report/check! rep "typing/text-not-rewritten" "Ad" (on-fx #(.getText tf)))
    (report/check! rep "typing/caret-kept" 2 (on-fx #(.getCaretPosition tf)))
    ;; programmatic events, as required by the spike
    (st/dispatch! store [:app/set-name "Ada"])
    (settle!)
    (report/check! rep "external/textfield-text" "Ada" (on-fx #(.getText tf)))
    (report/check! rep "external/caret-intact" 2 (on-fx #(.getCaretPosition tf))
                   {:note "caret preserved (clamped), not reset by the external write"})
    (st/dispatch! store [:app/greet])
    (settle!)
    (report/check! rep "greet/greeting-text" "Hello, Ada!"
                   (on-fx #(some-> ^Label (lookup stage "greeting") .getText)))
    (report/check! rep "events/no-echo"
                   [[:app/set-name "A"] [:app/set-name "Ad"] [:app/set-name "Ada"] [:app/greet]]
                   @events
                   {:note "programmatic :value writes must not re-dispatch :on-change"})
    (report/check! rep "greeter/render-errors" [] @errors)
    (on-fx #(.close stage))))

(def ^:private native-host
  {:create (fn [] (Rectangle. 20.0 20.0))
   :update (fn [^Rectangle r props] (.setWidth r (double (+ 20 (:n props 0)))))})

(defn- tag-check [stage tag id]
  (try
    (let [node (on-fx #(lookup stage id))
          cls (some-> node class .getSimpleName)]
      (case tag
        :ui/tab (let [^TabPane tp (on-fx #(lookup stage "ks-tabs"))]
                  {:tag tag :ok (= 2 (on-fx #(.size (.getTabs tp)))) :host "Tab"})
        :ui/modal {:tag tag :ok true :host "Stage (off-tree, see modal checks)"}
        {:tag tag :ok (some? node) :host cls}))
    (catch Throwable e {:tag tag :ok false :error (str e)})))

(defn- item-label
  "The Label showing `text` among the keyed items of the kitchen sink's scroll box."
  ^Label [^Stage stage text]
  (let [^Parent box (.getContent ^ScrollPane (lookup stage "ks-scroll"))]
    (some (fn [n] (when (and (instance? Label n) (= text (.getText ^Label n))) n))
          (.getChildrenUnmodifiable box))))

(defn- showing-titles []
  (on-fx #(into [] (keep (fn [^Window w] (when (and (instance? Stage w) (.isShowing w))
                                           (.getTitle ^Stage w))))
                (Window/getWindows))))

(defn- kitchen-sink! [rep]
  (let [errors (atom [])
        events (atom [])
        store (st/create-store {:db ks/initial-db :on-event (fn [e _] (swap! events conj e))})
        ^Stage stage (mount! store #(ks/view % native-host) "kitchen sink" errors)
        coverage (mapv (fn [[tag id]] (tag-check stage tag id)) (sort-by (comp str key) ks/tag->test-id))
        item-a (on-fx #(item-label stage "item a"))]
    (swap! rep assoc :tag_coverage coverage)
    (report/check! rep "kitchen-sink/all-tags-mounted" [] (mapv :tag (remove :ok coverage)) {:critical? false})
    (doseq [e ks/patch-events]
      (st/dispatch! store e)
      (settle!)
      (when (= e [:ks/open-modal])
        (report/check! rep "kitchen-sink/modal-shown" true
                       (boolean (some #{"Kitchen sink dialog"} (showing-titles))) {:critical? false})))
    (report/check! rep "kitchen-sink/modal-hidden-after-close" false
                   (boolean (some #{"Kitchen sink dialog"} (showing-titles))) {:critical? false})
    (report/check! rep "kitchen-sink/input-patched" "typed"
                   (on-fx #(.getText ^TextField (lookup stage "ks-input"))) {:critical? false})
    (report/check! rep "kitchen-sink/checkbox-patched" true
                   (on-fx #(.isSelected ^CheckBox (lookup stage "ks-checkbox"))) {:critical? false})
    (report/check! rep "kitchen-sink/select-patched" "Alpha"
                   (on-fx #(.getValue ^ComboBox (lookup stage "ks-select"))) {:critical? false})
    (report/check! rep "kitchen-sink/tab-patched" 1
                   (on-fx #(.getSelectedIndex (.getSelectionModel ^TabPane (lookup stage "ks-tabs"))))
                   {:critical? false})
    (report/check! rep "kitchen-sink/split-ratio-patched" 0.6
                   (on-fx #(let [^SplitPane sp (lookup stage "ks-split")]
                             (/ (Math/round (* 10.0 (first (.getDividerPositions sp)))) 10.0)))
                   {:critical? false})
    (report/check! rep "kitchen-sink/native-props-updated" 21.0
                   (on-fx #(.getWidth ^Rectangle (lookup stage "ks-native"))) {:critical? false})
    (report/check! rep "kitchen-sink/keyed-reorder-reuses-node" true
                   (on-fx #(and (some? item-a) (identical? item-a (item-label stage "item a"))))
                   {:critical? false :note "[:ks/rotate] moved the keyed Label (:fx/key) instead of relabelling"})
    (report/check! rep "kitchen-sink/keyed-reorder-moved-node" 2
                   (on-fx #(let [^Parent box (.getContent ^ScrollPane (lookup stage "ks-scroll"))]
                             (.indexOf (.getChildrenUnmodifiable box) item-a)))
                   {:critical? false})
    (report/check! rep "kitchen-sink/toggle-patched" [false true]
                   (on-fx #(vector (.isSelected ^ToggleButton (lookup stage "ks-toggle"))
                                   (.isSelected ^ToggleButton (lookup stage "ks-toggle-y"))))
                   {:critical? false})
    (report/check! rep "kitchen-sink/no-echo" ks/patch-events @events
                   {:critical? false
                    :note "programmatic writes of checked/value/ratio/selected never re-dispatch (cljfx suppresses listeners while rendering)"})
    (report/check! rep "kitchen-sink/render-errors" [] @errors {:critical? false})
    (on-fx #(.close stage))))

(def ^:private png-1x1-b64
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")

(defn- wait-until! [pred]
  (loop [i 0]
    (settle!)
    (when (and (< i 120) (not (pred)))
      (Thread/sleep 20)
      (recur (inc i)))))

(def ^:private sample-plot-coordmap
  {:width 640
   :height 360
   :panels
   [{:panel 1
     :bbox {:left 40.0 :right 600.0 :top 20.0 :bottom 320.0}
     :domain {:x [0.5 4.5] :y [0.0 250.0]}
     :axes {:x {:kind "discrete"
                :ticks [{:pos 1 :label "Q1"}
                        {:pos 2 :label "Q2"}
                        {:pos 3 :label "Q3"}
                        {:pos 4 :label "Q4"}]}
            :y {:kind "continuous"
                :ticks [{:pos 0 :label "0"}
                        {:pos 100 :label "100"}
                        {:pos 200 :label "200"}]}}
     :items [{:index 1 :kind "bar" :x 1 :y 120
              :xmin 0.65 :xmax 1.35 :ymin 0 :ymax 120
              :bbox {:left 61.0 :right 159.0 :top 176.0 :bottom 320.0}
              :label "Q1"}
             {:index 2 :kind "bar" :x 2 :y 210
              :xmin 1.65 :xmax 2.35 :ymin 0 :ymax 210
              :bbox {:left 201.0 :right 299.0 :top 68.0 :bottom 320.0}
              :label "Q2"}
             {:index 3 :kind "bar" :x 3 :y 220
              :xmin 2.65 :xmax 3.35 :ymin 0 :ymax 220
              :bbox {:left 341.0 :right 439.0 :top 56.0 :bottom 320.0}
              :label "Q3"}
             {:index 4 :kind "bar" :x 4 :y 180
              :xmin 3.65 :xmax 4.35 :ymin 0 :ymax 180
              :bbox {:left 481.0 :right 579.0 :top 104.0 :bottom 320.0}
              :label "Q4"}]}]})

(def ^:private desktop-handlers
  {:events-db
   {:ds/progress (fn [db [_ v indet?]] (assoc db :progress v :indet? (boolean indet?)))
    :ds/slider (fn [db [_ v]] (assoc db :slider v))
    :ds/notes (fn [db [_ s]] (assoc db :notes s))
    :ds/view (fn [db [_ id]] (assoc db :view id))
    :ds/img-src (fn [db [_ src]] (assoc db :img-src src))
    :ds/img-err (fn [db [_ payload]] (update db :img-errors conj payload))
    :ds/plot-brush (fn [db [_ b]] (assoc db :plot-sel b))
    :ds/plot-click (fn [db [_ c]] (assoc db :plot-click c))}})

(defn- desktop-view [db]
  [:ui/column {:gap 8 :style {:padding 12} :test-id "ds-root"}
   [:cloview/header-bar
    {:leading [:ui/button {:test-id "ds-hb-back" :label "Back" :variant :subtle}]
     :center [:cloview/view-switcher {:options [{:id :controls :label "Controls"}
                                                {:id :prefs :label "Preferences"}]
                                      :selected (:view db :controls)
                                      :on-select [:ds/view]
                                      :test-id "ds-vs"}]
     :trailing [:cloview/badge {:text "Ready" :tone :success :test-id "ds-badge"}]
     :test-id "ds-header-bar"}]
   [:cloview/section-header {:title "Desktop Visual System"
                             :subtitle "Universal design systems and HIG composites"
                             :test-id "ds-header"}]
   [:cloview/card {:title "Controls" :shadow :md :style {:cursor :pointer} :test-id "ds-card"}
    [:ui/progress {:test-id "ds-progress" :value (:progress db) :indeterminate? (:indet? db)}]
    [:ui/slider {:test-id "ds-slider" :value (:slider db) :min 0 :max 100 :step 5
                 :on-change [:ds/slider]}]
    [:ui/divider {:test-id "ds-divider"}]
    [:ui/row {:gap 8}
     [:ui/button {:test-id "ds-btn-primary" :label "Save" :variant :primary}]
     [:ui/divider {:test-id "ds-divider-v" :orientation :vertical}]
     [:ui/button {:test-id "ds-btn-danger" :label "Delete" :variant :danger}]]
    [:ui/text-area {:test-id "ds-textarea" :value (:notes db) :placeholder "Multiline notes"
                    :rows 5 :wrap? true :on-change [:ds/notes]}]]
   [:cloview/preference-group {:title "Preferences" :description "HIG boxed rows" :test-id "ds-prefs"}
    [:cloview/action-row {:title "Notifications" :subtitle "Desktop alerts" :value "On"
                          :test-id "ds-action-1"}]
    [:cloview/action-row {:title "Sync" :value "Idle" :test-id "ds-action-2"}]]
   [:cloview/stat-card {:label "Throughput" :value "120 fps" :hint "Smooth" :tone :accent
                        :test-id "ds-stat"}]
   [:cloview/callout {:title "Notice" :text "Design systems active" :tone :accent :test-id "ds-callout"}]
   [:ui/image {:test-id "ds-image" :src (:img-src db) :on-error [:ds/img-err]
               :style {:width 32 :height 32}}]
   [:ui/interactive-plot {:test-id "ds-plot"
                          :src (:plot-src db)
                          :coordmap sample-plot-coordmap
                          :width 640
                          :height 360
                          :brush :x
                          :selection (:plot-sel db)
                          :design :fluent
                          :on-brush [:ds/plot-brush]
                          :on-click [:ds/plot-click]
                          :on-error [:ds/img-err]}]])

(defn- desktop-system-checks! [rep]
  (comp/register!)
  (st/register-handlers! desktop-handlers)
  (let [^Path tmp-dir (Files/createTempDirectory "cloview-jfx-smoke"
                                                 (make-array java.nio.file.attribute.FileAttribute 0))
        valid-file (.toFile (.resolve tmp-dir "valid.png"))
        corrupt-file (.toFile (.resolve tmp-dir "corrupt.png"))
        missing-path (str (.resolve tmp-dir "does-not-exist.png"))]
    (try
      (with-open [os (java.io.FileOutputStream. valid-file)]
        (.write os (.decode (Base64/getDecoder) ^String png-1x1-b64)))
      (spit corrupt-file "not-a-valid-png" :encoding "UTF-8")
      (let [errors (atom [])
            events (atom [])
            valid-src {:file (.getAbsolutePath valid-file)}
            missing-src {:file missing-path}
            corrupt-src {:file (.getAbsolutePath corrupt-file)}
            store (st/create-store {:db {:progress 0.4 :indet? false :slider 25.0
                                         :notes "line 1\nline 2" :view :controls
                                         :img-src valid-src :plot-src valid-src
                                         :plot-sel nil :plot-click nil :img-errors []}
                                    :on-event (fn [e _] (swap! events conj e))})
            ^Stage stage (mount! store desktop-view "desktop system" errors {:design :fluent})
            ^Stage gnome-stage (mount! (st/create-store {:db g/initial-db})
                                       g/root "gnome dark" errors {:design :gnome :theme :dark})
            ^Stage modern-stage (mount! (st/create-store {:db g/initial-db})
                                        g/root "modern custom" errors
                                        {:design :modern
                                         :stylesheets ["data:text/css;base64,LnJvb3QgeyAtZngtZm9udC1zaXplOiAxM3B4OyB9"]})]
        (on-fx #(.applyCss (.getRoot (.getScene stage))))
        (on-fx #(.applyCss (.getRoot (.getScene gnome-stage))))
        (on-fx #(.applyCss (.getRoot (.getScene modern-stage))))
        (report/check! rep "design/fluent-opt-in-stylesheet" 1
                       (on-fx #(count (.getStylesheets (.getScene stage))))
                       {:critical? false})
        (report/check! rep "design/gnome-dark-stylesheet" 1
                       (on-fx #(count (.getStylesheets (.getScene gnome-stage))))
                       {:critical? false})
        (report/check! rep "design/modern-plus-custom-stylesheets" 2
                       (on-fx #(count (.getStylesheets (.getScene modern-stage))))
                       {:critical? false})
        (on-fx #(.close gnome-stage))
        (on-fx #(.close modern-stage))
        ;; HIG composites check
        (let [^ToggleButton vs-prefs (on-fx #(lookup stage "ds-vs/prefs"))]
          (report/check! rep "hig/composites-mounted" [true true]
                         (on-fx #(vector (some? (lookup stage "ds-header-bar"))
                                         (some? (lookup stage "ds-prefs"))))
                         {:critical? false})
          (on-fx #(.fire vs-prefs))
          (settle!)
          (report/check! rep "hig/view-switcher-dispatches" :prefs
                         (:view (st/db store)) {:critical? false}))
        ;; Desktop controls & styles
        (let [^ProgressBar pb (on-fx #(lookup stage "ds-progress"))
              ^Slider sl (on-fx #(lookup stage "ds-slider"))
              ^Separator div-h (on-fx #(lookup stage "ds-divider"))
              ^Separator div-v (on-fx #(lookup stage "ds-divider-v"))
              ^TextArea ta (on-fx #(lookup stage "ds-textarea"))
              ^Button btn-p (on-fx #(lookup stage "ds-btn-primary"))
              ^Button btn-d (on-fx #(lookup stage "ds-btn-danger"))
              ^Node card (on-fx #(lookup stage "ds-card"))
              ^ImageView iv (on-fx #(lookup stage "ds-image"))
              ^StackPane plot-node (on-fx #(lookup stage "ds-plot"))
              drv (on-fx #(plot-canvas/driver plot-node))]
          (report/check! rep "desktop/progress-mounted" 0.4 (on-fx #(.getProgress pb)) {:critical? false})
          (st/dispatch! store [:ds/progress 0.8 true])
          (settle!)
          (report/check! rep "desktop/progress-indeterminate" -1.0 (on-fx #(.getProgress pb)) {:critical? false})
          (report/check! rep "desktop/divider-orientations"
                         [Orientation/HORIZONTAL Orientation/VERTICAL]
                         (on-fx #(vector (.getOrientation div-h) (.getOrientation div-v)))
                         {:critical? false})
          (report/check! rep "desktop/button-variants"
                         [true true]
                         (on-fx #(vector (boolean (some #{"cloview-btn-primary"} (.getStyleClass btn-p)))
                                         (boolean (some #{"cloview-btn-danger"} (.getStyleClass btn-d)))))
                         {:critical? false})
          (report/check! rep "desktop/card-shadow-and-cursor"
                         [true Cursor/HAND]
                         (on-fx #(vector (instance? DropShadow (.getEffect card))
                                         (.getCursor card)))
                         {:critical? false})
          ;; Controlled Slider: user edit -> store; external dispatch -> no echo
          (on-fx #(.setValue sl 55.0))
          (settle!)
          (report/check! rep "desktop/slider-follows-user" 55.0 (:slider (st/db store)) {:critical? false})
          (st/dispatch! store [:ds/slider 75.0])
          (settle!)
          (report/check! rep "desktop/slider-external-patch" 75.0 (on-fx #(.getValue sl)) {:critical? false})
          ;; Controlled TextArea: multiline + caret preservation + no echo
          (report/check! rep "desktop/textarea-rows-and-wrap" [5 true]
                         (on-fx #(vector (.getPrefRowCount ta) (.isWrapText ta))) {:critical? false})
          (on-fx #(do (.setText ta "alpha\nbeta") (.positionCaret ta 4)))
          (settle!)
          (report/check! rep "desktop/textarea-follows-user" "alpha\nbeta" (:notes (st/db store)) {:critical? false})
          (st/dispatch! store [:ds/notes "abc"])
          (settle!)
          (report/check! rep "desktop/textarea-caret-clamped" ["abc" 3]
                         (on-fx #(vector (.getText ta) (.getCaretPosition ta))) {:critical? false})
          ;; :ui/image valid load -> missing file -> corrupt file (:on-error once each, clears image)
          (wait-until! (fn [] (some? (on-fx #(.getImage iv)))))
          (report/check! rep "desktop/image-valid-loaded" true
                         (on-fx #(some? (.getImage iv))) {:critical? false})
          (report/check! rep "desktop/image-no-error-on-valid" [] (:img-errors (st/db store)) {:critical? false})
          (st/dispatch! store [:ds/img-src missing-src])
          (wait-until! #(= 1 (count (:img-errors (st/db store)))))
          (report/check! rep "desktop/image-cleared-on-missing" nil
                         (on-fx #(.getImage iv)) {:critical? false})
          (report/check! rep "desktop/image-missing-error-src" missing-src
                         (:src (first (:img-errors (st/db store)))) {:critical? false})
          (st/dispatch! store [:ds/img-src corrupt-src])
          (wait-until! #(= 2 (count (:img-errors (st/db store)))))
          (report/check! rep "desktop/image-cleared-on-corrupt" nil
                         (on-fx #(.getImage iv)) {:critical? false})
          (report/check! rep "desktop/image-corrupt-error-src" corrupt-src
                         (:src (second (:img-errors (st/db store)))) {:critical? false})
          (report/check! rep "desktop/slider-textarea-no-echo"
                         [[:ds/slider 55.0] [:ds/slider 75.0]
                          [:ds/notes "alpha\nbeta"] [:ds/notes "abc"]]
                         (vec (filter #(contains? #{:ds/slider :ds/notes} (first %)) @events))
                         {:critical? false})
          ;; :ui/interactive-plot hover, bar click, X-range brushing, dynamic axis badges, persisted :selection, and clear
          (wait-until! (fn [] (:image-loaded? (on-fx #((:state drv))))))
          (report/check! rep "plot/mounted-and-crosshair-cursor"
                         [true true Cursor/CROSSHAIR]
                         (on-fx #(let [s ((:state drv))]
                                   [(:image-loaded? s) (:has-coordmap? s) (.getCursor plot-node)]))
                         {:critical? false})
          (let [ev-count-before (count @events)
                h-state (on-fx #((:hover! drv) 250.0 170.0))]
            (settle!)
            (report/check! rep "plot/hover-local-zero-store-traffic"
                           [ev-count-before "Q2: 210" ["Q2" "125"]]
                           [(count @events) (:tooltip h-state) (:axis-badges h-state)]
                           {:critical? false}))
          (on-fx #((:click! drv) 250.0 200.0))
          (settle!)
          (report/check! rep "plot/bar-click-dispatches"
                         ["Q2" 210]
                         [(get-in (st/db store) [:plot-click :x-label])
                          (get-in (st/db store) [:plot-click :y])]
                         {:critical? false})
          (on-fx #((:brush! drv) [190.0 180.0] [450.0 120.0]))
          (settle!)
          (report/check! rep "plot/x-brush-range-and-dynamic-badges"
                         [["Q2" "Q3"] 430 ["Q2" "Q3"] "Q2 .. Q3 (2 bars, sum 430)"]
                         (let [s (on-fx #((:state drv)))]
                           [(get-in (st/db store) [:plot-sel :x-labels])
                            (get-in (st/db store) [:plot-sel :y-sum])
                            (:axis-badges s)
                            (:summary-pill s)])
                         {:critical? false})
          (st/dispatch! store [:ds/plot-brush {:x-labels ["Q4"]}])
          (settle!)
          (report/check! rep "plot/persisted-selection-and-merged-badge"
                         [1 ["Q4"] "Q4 (1 bar, sum 180)"]
                         (let [s (on-fx #((:state drv)))]
                           [(:highlighted-count s) (:axis-badges s) (:summary-pill s)])
                         {:critical? false})
          (on-fx #((:clear! drv)))
          (settle!)
          (report/check! rep "plot/clear-resets-selection"
                         [nil nil nil]
                         (let [s (on-fx #((:state drv)))]
                           [(:plot-sel (st/db store)) (:active-brush s) (:summary-pill s)])
                         {:critical? false})
          (report/check! rep "desktop/render-errors" [] @errors {:critical? false}))
        (on-fx #(.close stage)))
      (finally
        (.delete valid-file)
        (.delete corrupt-file)
        (.delete (.toFile tmp-dir))))))

(def ^:private webview-smoke-html
  (str "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>"
       "<div id=\"w\">cloview webview smoke</div>"
       "<script>"
       "window.cloview.postMessage({source: \"plotly\", kind: \"brush\", keys: [\"Q2\", \"Q3\"]});"
       "window.cloview.onHostData(function(d) {"
       "  if (d && d.echo) {"
       "    window.cloview.postMessage({kind: \"ack\", echo: d.echo});"
       "  }"
       "});"
       "</script></body></html>"))

(def ^:private webview-rapid-a-html
  (str "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>"
       "<div>rapid page A</div>"
       "<script>setTimeout(function(){ window.cloview.postMessage({page: \"A\"}); }, 50);</script>"
       "</body></html>"))

(def ^:private webview-rapid-b-html
  (str "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>"
       "<div>rapid page B</div>"
       "<script>window.cloview.postMessage({page: \"B\"});</script>"
       "</body></html>"))

(def ^:private webview-init-order-html
  "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body><div>init order</div></body></html>")

(def ^:private webview-init-boom-html
  "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body><div>init boom</div></body></html>")

(def ^:private webview-order-init-script
  "window.__seq = ['init']; window.cloview.onHostData(function(d){ window.cloview.postMessage({seq: window.__seq.concat([d.tag])}); });")

(def ^:private webview-handlers
  {:events-db
   {:wv/loaded (fn [db [_ payload]] (update db :loads conj payload))
    :wv/msg (fn [db [_ payload]] (update db :messages conj payload))
    :wv/err (fn [db [_ payload]] (update db :errors conj payload))
    :wv/bridge (fn [db [_ data]] (assoc db :bridge-data data))
    :wv/src (fn [db [_ src]] (assoc db :src src))
    :wv/reset-log (fn [db _] (assoc db :loads [] :messages [] :errors []))
    :wv/mount-init-test (fn [db [_ {:keys [src init-script bridge-data]}]]
                          {:wv-key :init-test
                           :src src
                           :init-script init-script
                           :bridge-data bridge-data
                           :loads []
                           :messages []
                           :errors []})
    :wv/switch-init (fn [db [_ {:keys [src init-script]}]]
                      (-> db
                          (dissoc :bridge-data)
                          (assoc :src src
                                 :init-script init-script
                                 :loads []
                                 :messages []
                                 :errors [])))}})

(defn- webview-smoke-view [db]
  [:ui/column {:gap 6 :style {:padding 8} :test-id "wv-root"}
   [:ui/webview (cond-> {:key (:wv-key db :main)
                         :test-id "wv-island"
                         :src (:src db)
                         :width 480
                         :height 300
                         :on-load [:wv/loaded]
                         :on-message [:wv/msg]
                         :on-error [:wv/err]}
                  (contains? db :init-script)
                  (assoc :init-script (:init-script db))
                  (contains? db :bridge-data)
                  (assoc :bridge-data (:bridge-data db)))]])

(defn- wait-webview-until! [pred max-ms]
  (let [deadline (+ (System/currentTimeMillis) (long max-ms))]
    (loop []
      (settle!)
      (cond
        (pred) true
        (>= (System/currentTimeMillis) deadline) false
        :else (do (Thread/sleep 25) (recur))))))

(defn- webview-checks! [rep]
  (st/register-handlers! webview-handlers)
  (let [errors (atom [])
        init-src {:html webview-smoke-html}
        rapid-a-src {:html webview-rapid-a-html}
        rapid-b-src {:html webview-rapid-b-html}
        init-order-src {:html webview-init-order-html}
        init-boom-src {:html webview-init-boom-html}
        missing-src {:file "v:/Cloview/cloview-core/target/nonexistent-widget.html"}
        store (st/create-store {:db {:wv-key :main
                                     :src init-src
                                     :loads []
                                     :messages []
                                     :errors []}})
        stage-p (promise)
        {:keys [mounted stop!]}
        (app/start! {:store store
                     :view webview-smoke-view
                     :title "webview smoke"
                     :showing false
                     :install-effects? false
                     :error-handler (fn [^Throwable e]
                                      (swap! errors conj (str e))
                                      (.printStackTrace e))
                     :wrap-desc (fn [desc]
                                  {:fx/type fx/ext-on-instance-lifecycle
                                   :on-created #(deliver stage-p %)
                                   :desc desc})})]
    (deref mounted timeout-ms nil)
    (settle!)
    (let [^Stage stage (deref stage-p timeout-ms nil)
          ^StackPane wv-node (on-fx #(lookup stage "wv-island"))]
      (report/check! rep "webview/node-mounted" true (instance? StackPane wv-node)
                     {:critical? false})
      (wait-webview-until!
       #(and (= 1 (count (:loads (st/db store))))
             (= 1 (count (:messages (st/db store)))))
       8000)
      (report/check! rep "webview/on-load-dispatched"
                     [init-src]
                     (mapv :src (:loads (st/db store)))
                     {:critical? false})
      (report/check! rep "webview/js-post-message-received"
                     {:source "plotly" :kind "brush" :keys ["Q2" "Q3"]}
                     (first (:messages (st/db store)))
                     {:critical? false})
      ;; Force JVM GC before round-trip to prove strong JNI bridge retention
      (System/gc)
      (st/dispatch! store [:wv/bridge {:echo "from-clojure"}])
      (wait-webview-until! #(= 2 (count (:messages (st/db store)))) 8000)
      (report/check! rep "webview/bridge-data-round-trip-ack"
                     {:kind "ack" :echo "from-clojure"}
                     (second (:messages (st/db store)))
                     {:critical? false})
      ;; Test A: Rapid :src switch A -> B before A settles (0 :on-error, only B's message)
      (st/dispatch! store [:wv/reset-log])
      (settle!)
      (st/dispatch! store [:wv/src rapid-a-src])
      (on-fx (fn [] nil))
      (st/dispatch! store [:wv/src rapid-b-src])
      (wait-webview-until!
       #(and (some (fn [l] (= rapid-b-src (:src l))) (:loads (st/db store)))
             (seq (:messages (st/db store))))
       8000)
      (Thread/sleep 80)
      (settle!)
      (report/check! rep "webview/rapid-switch-no-error"
                     []
                     (:errors (st/db store))
                     {:critical? false})
      (report/check! rep "webview/rapid-switch-only-b-message"
                     [{:page "B"}]
                     (:messages (st/db store))
                     {:critical? false})
      ;; Missing file :on-error
      (st/dispatch! store [:wv/reset-log])
      (settle!)
      (st/dispatch! store [:wv/src missing-src])
      (wait-webview-until! #(= 1 (count (:errors (st/db store)))) 4000)
      (report/check! rep "webview/missing-file-dispatches-on-error"
                     missing-src
                     (:src (first (:errors (st/db store))))
                     {:critical? false})
      ;; Test B: :init-script ordering before initial :bridge-data + throwing :init-script -> :on-error
      (st/dispatch! store [:wv/mount-init-test {:src init-order-src
                                                :init-script webview-order-init-script
                                                :bridge-data {:tag "host"}}])
      (wait-webview-until!
       #(and (= 1 (count (:loads (st/db store))))
             (= 1 (count (:messages (st/db store)))))
       8000)
      (report/check! rep "webview/init-script-before-bridge-data"
                     {:seq ["init" "host"]}
                     (first (:messages (st/db store)))
                     {:critical? false})
      (st/dispatch! store [:wv/switch-init {:src init-boom-src
                                            :init-script "throw new Error('init-boom');"}])
      (wait-webview-until! #(= 1 (count (:errors (st/db store)))) 8000)
      (settle!)
      (report/check! rep "webview/init-script-error-dispatches-on-error"
                     [init-boom-src true []]
                     [(:src (first (:errors (st/db store))))
                      (str/includes? (str (:error (first (:errors (st/db store))))) "init-boom")
                      (:loads (st/db store))]
                     {:critical? false})
      (let [^StackPane wv-node-active (on-fx #(lookup stage "wv-island"))]
        (report/check! rep "webview/render-errors" [] @errors {:critical? false})
        (stop!)
        (settle!)
        (report/check! rep "webview/disposed-on-unmount" [true true]
                       [(:disposed? (on-fx #(webview/webview-state wv-node)))
                        (:disposed? (on-fx #(webview/webview-state wv-node-active)))]
                       {:critical? false}))
      (on-fx #(.close stage)))))

(def ^:private scroll-smoke-handlers
  {:events-db
   {:sw/set-height (fn [db [_ h]] (assoc db :content-h (double h)))}})

(defn- scroll-smoke-view [db]
  [:ui/column {:style {:width 320 :height 220} :test-id "sw-root"}
   [:ui/scroll {:direction :vertical
                :test-id "sw-scroll"
                :style {:width 300 :height 200}}
    [:ui/box {:test-id "sw-content"
              :style {:width 280 :height (:content-h db 280.0)}}
     [:ui/text {:text "Scrollable content"}]]]])

(defn- make-wheel-event ^ScrollEvent [^double delta-y]
  (ScrollEvent. ScrollEvent/SCROLL
                50.0 50.0 50.0 50.0
                false false false false
                false false
                0.0 delta-y
                0.0 delta-y
                ScrollEvent$HorizontalTextScrollUnits/NONE 0.0
                ScrollEvent$VerticalTextScrollUnits/NONE 0.0
                0
                nil))

(defn- layout-stage! [^Stage stage]
  (on-fx
   #(when-some [^Parent root (some-> stage .getScene .getRoot)]
      (.applyCss root)
      (.autosize root)
      (.layout root)
      (.applyCss root)
      (.layout root))))

(defn- scroll-wheel-checks! [rep]
  (st/register-handlers! scroll-smoke-handlers)
  (let [errors (atom [])
        store (st/create-store {:db {:content-h 280.0}})
        ^Stage stage (mount! store scroll-smoke-view "scroll wheel smoke" errors
                             {:width 340 :height 260})]
    (layout-stage! stage)
    (let [^ScrollPane sp (on-fx #(lookup stage "sw-scroll"))
          ^Node content (on-fx #(lookup stage "sw-content"))]
      ;; 1. Small overflow (~80 px: viewport ~200 px, content 280 px):
      ;; 1 wheel notch (deltaY = -40.0 -> +104 px) reaches 1.0 immediately (vs OpenJFX's ~0.14)
      (on-fx #(Event/fireEvent content (make-wheel-event -40.0)))
      (settle!)
      (report/check! rep "scroll/small-overflow-one-notch-reaches-bottom"
                     1.0
                     (on-fx #(.getVvalue sp))
                     {:critical? false})
      (on-fx #(Event/fireEvent content (make-wheel-event 40.0)))
      (settle!)
      (report/check! rep "scroll/small-overflow-one-notch-returns-top"
                     0.0
                     (on-fx #(.getVvalue sp))
                     {:critical? false})
      ;; 2. Large content (1,000 px, ~800 px overflow): 1 notch moves ~104 px (vvalue ~0.13 > 0.10)
      (st/dispatch! store [:sw/set-height 1000.0])
      (settle!)
      (layout-stage! stage)
      (on-fx #(Event/fireEvent content (make-wheel-event -40.0)))
      (settle!)
      (report/check! rep "scroll/large-content-pixel-accurate-step"
                     true
                     (let [vv (double (on-fx #(.getVvalue sp)))]
                       (and (> vv 0.10) (< vv 0.20)))
                     {:critical? false})
      (report/check! rep "scroll/render-errors" [] @errors {:critical? false}))
    (on-fx #(.close stage))))

(def ^:private stage4-initial-md
  (str "# Synthesis Report\n\n"
       "Findings cite [doc:paper-7] and [Spec](docs/spec.md).\n\n"
       "```clojure\n(+ 1 2)\n```\n\n"
       "<script>window.__xss = 1;</script><kbd>Ctrl+K</kbd>"))

(def ^:private stage4-handlers
  {:events-db
   {:s4/select-step (fn [db [_ id]] (assoc db :selected-step id))
    :s4/toggle-steps (fn [db [_ open?]] (assoc db :steps-expanded? open?))
    :s4/approve (fn [db [_ gid]] (update db :approvals conj gid))
    :s4/reject (fn [db [_ gid]] (update db :rejections conj gid))
    :s4/toggle-drawer (fn [db [_ open?]] (assoc db :drawer-open? open?))
    :s4/set-md (fn [db [_ md]] (assoc db :markdown md))
    :s4/set-theme (fn [db [_ mode]] (assoc db :cloview/theme mode))
    :s4/set-log-stream (fn [db [_ sid]] (assoc db :log-stream sid))
    :s4/md-loaded (fn [db [_ p]] (update db :md-loads conj p))
    :s4/md-cite (fn [db [_ p]] (update db :citations conj p))
    :s4/md-link (fn [db [_ p]] (update db :links conj p))
    :s4/md-copy (fn [db [_ p]] (update db :copies conj p))
    :s4/md-err (fn [db [_ p]] (update db :errors conj p))
    :s4/stream-loaded (fn [db [_ p]] (update db :stream-loads conj p))}})

(defn- stage4-smoke-view [db]
  [:ui/column {:gap 8 :style {:padding 10} :test-id "s4-root"}
   [:cloview/task-steps
    {:test-id "s4-steps"
     :summary "Worked for 14s"
     :expanded? (:steps-expanded? db true)
     :selected-step-id (:selected-step db :step-1)
     :on-select-step [:s4/select-step]
     :on-toggle-expand [:s4/toggle-steps]
     :steps [{:id :step-1 :title "Ingest corpus" :status :done :duration-text "2s"}
             {:id :step-2 :title "Stream synthesis" :status :in-progress}
             {:id :step-3 :title "Export report" :status :awaiting-approval}]}]
   [:cloview/approval-banner
    {:test-id "s4-approval"
     :gate-id "gate-export-1"
     :kind :file-write
     :title "Approve report export"
     :description "Confirm writing outside scratch/."
     :details [{:label "Target" :value "reports/q4.md"}]
     :on-approve [:s4/approve]
     :on-reject [:s4/reject]}]
   [:cloview/diff-preview
    {:test-id "s4-diff"
     :path "src/pipeline.clj"
     :diff "--- a/src/pipeline.clj\n+++ b/src/pipeline.clj\n@@ -1,2 +1,2 @@\n- (def limit 10)\n+ (def limit 50)"
     :max-height 120}]
   [:cloview/collapsible-drawer
    {:test-id "s4-drawer"
     :title "Sandbox Log"
     :expanded? (:drawer-open? db true)
     :on-toggle [:s4/toggle-drawer]}
    [:ui/stream-view {:test-id "s4-stream-log"
                      :stream-id (:log-stream db :s4-jfx/log-a)
                      :format :log
                      :max-lines 4
                      :height 110}]]
   [:ui/markdown-view
    {:test-id "s4-md"
     :markdown (:markdown db)
     :height 180
     :on-load [:s4/md-loaded]
     :on-citation-click [:s4/md-cite]
     :on-link-click [:s4/md-link]
     :on-copy-code [:s4/md-copy]
     :on-error [:s4/md-err]}]
   [:ui/stream-view
    {:test-id "s4-stream-md"
     :stream-id :s4-jfx/md-stream
     :format :markdown
     :height 180
     :on-load [:s4/stream-loaded]
     :on-citation-click [:s4/md-cite]
     :on-error [:s4/md-err]}]])

(defn- stage4-checks! [rep]
  (comp/register!)
  (st/register-handlers! stage4-handlers)
  (stream/open! :s4-jfx/log-a {:reset? true})
  (stream/open! :s4-jfx/log-b {:reset? true})
  (stream/open! :s4-jfx/md-stream {:reset? true})
  (try
    (stream/append! :s4-jfx/log-a "boot-1\n")
    (stream/append! :s4-jfx/log-b "alt-stream\n")
    (stream/append! :s4-jfx/md-stream "# Stream Heading\n\nFirst completed block.\n\nActive tail")
    (let [errors (atom [])
          store (st/create-store {:db {:cloview/design :modern
                                       :cloview/theme :light
                                       :steps-expanded? true
                                       :selected-step :step-1
                                       :drawer-open? true
                                       :log-stream :s4-jfx/log-a
                                       :markdown stage4-initial-md
                                       :approvals []
                                       :rejections []
                                       :md-loads []
                                       :stream-loads []
                                       :citations []
                                       :links []
                                       :copies []
                                       :errors []}})
          stage-p (promise)
          {:keys [mounted stop!]}
          (app/start! {:store store
                       :view stage4-smoke-view
                       :title "stage4 smoke"
                       :width 720
                       :height 860
                       :showing false
                       :install-effects? false
                       :design :modern
                       :error-handler (fn [^Throwable e]
                                        (swap! errors conj (str e))
                                        (.printStackTrace e))
                       :wrap-desc (fn [desc]
                                    {:fx/type fx/ext-on-instance-lifecycle
                                     :on-created #(deliver stage-p %)
                                     :desc desc})})]
      (deref mounted timeout-ms nil)
      (settle!)
      (let [^Stage stage (deref stage-p timeout-ms nil)
            ^Button step2-btn (on-fx #(lookup stage "s4-steps/step-2"))
            ^Button approve-btn (on-fx #(lookup stage "s4-approval/approve"))
            ^StackPane log-sp (on-fx #(lookup stage "s4-stream-log"))
            ^StackPane md-sp (on-fx #(lookup stage "s4-md"))
            ^StackPane smd-sp (on-fx #(lookup stage "s4-stream-md"))]
        (report/check! rep "stage4/composites-mounted"
                       [true true true true]
                       (on-fx #(vector (some? (lookup stage "s4-steps"))
                                       (some? (lookup stage "s4-approval"))
                                       (some? (lookup stage "s4-diff/scroll"))
                                       (some? (lookup stage "s4-drawer"))))
                       {:critical? false})
        (on-fx #(.fire step2-btn))
        (on-fx #(.fire approve-btn))
        (settle!)
        (report/check! rep "stage4/task-steps-and-approval-dispatch"
                       [:step-2 ["gate-export-1"]]
                       [(:selected-step (st/db store)) (:approvals (st/db store))]
                       {:critical? false})
        ;; :ui/stream-view (:format :log) snapshot, live off-thread append, :max-lines=4 trimming, and :stream-id switch
        (report/check! rep "stage4/stream-log-initial-snapshot"
                       "boot-1\n"
                       (:text (on-fx #(stream-view/stream-view-state log-sp)))
                       {:critical? false})
        (let [bg-done (future
                        (doseq [ln ["line-2\n" "line-3\n" "line-4\n" "line-5\n"]]
                          (stream/append! :s4-jfx/log-a ln))
                        true)]
          (deref bg-done 5000 nil)
          (wait-webview-until!
           (fn []
             (= "line-2\nline-3\nline-4\nline-5\n"
                (:text (on-fx #(stream-view/stream-view-state log-sp)))))
           4000))
        (report/check! rep "stage4/stream-log-append-and-max-lines-trim"
                       "line-2\nline-3\nline-4\nline-5\n"
                       (:text (on-fx #(stream-view/stream-view-state log-sp)))
                       {:critical? false})
        (st/dispatch! store [:s4/set-log-stream :s4-jfx/log-b])
        (settle!)
        (stream/append! :s4-jfx/log-a "stale-a\n")
        (stream/append! :s4-jfx/log-b "live-b\n")
        (settle!)
        (report/check! rep "stage4/stream-log-id-switch-and-unsubscribe"
                       "alt-stream\nlive-b\n"
                       (:text (on-fx #(stream-view/stream-view-state log-sp)))
                       {:critical? false})
        ;; :ui/markdown-view & :ui/stream-view (:format :markdown)
        (wait-webview-until!
         #(and (= 1 (count (:md-loads (st/db store))))
               (= 1 (count (:stream-loads (st/db store)))))
         8000)
        (report/check! rep "stage4/markdown-sanitized-and-rendered"
                       ["undefined" "Ctrl+K"]
                       (on-fx #(vector (str (stream-view/eval-markdown-js! md-sp "typeof window.__xss"))
                                       (str (stream-view/eval-markdown-js! md-sp "document.querySelector('kbd') ? document.querySelector('kbd').textContent : ''"))))
                       {:critical? false})
        (on-fx #(do
                  (stream-view/eval-markdown-js! md-sp "document.querySelector('.cv-chip').click();")
                  (stream-view/eval-markdown-js! md-sp "document.querySelector('a').click();")
                  (stream-view/eval-markdown-js! md-sp "document.querySelector('.cv-copy-btn').click();")))
        (wait-webview-until!
         #(and (= 1 (count (:citations (st/db store))))
               (= 1 (count (:links (st/db store))))
               (= 1 (count (:copies (st/db store)))))
         5000)
        (report/check! rep "stage4/markdown-citation-link-copy-events"
                       [{:kind :doc :id "paper-7" :href "doc:paper-7"}
                        ["docs/spec.md" false]
                        {:lang "clojure" :code "(+ 1 2)"}]
                       [(first (:citations (st/db store)))
                        ((juxt :href :external?) (first (:links (st/db store))))
                        (first (:copies (st/db store)))]
                       {:critical? false})
        ;; Zero-reload doc + dark theme update
        (st/dispatch! store [:s4/set-theme :dark])
        (st/dispatch! store [:s4/set-md "# Updated In Place\n\nZero reload."])
        (settle!)
        (wait-webview-until!
         (fn []
           (= "Updated In Place"
              (on-fx #(str (stream-view/eval-markdown-js! md-sp "document.querySelector('h1') ? document.querySelector('h1').textContent : ''")))))
         4000)
        (report/check! rep "stage4/markdown-zero-reload-doc-and-dark-theme"
                       [1 "#161B22"]
                       (on-fx #(vector (:load-count (stream-view/markdown-view-state md-sp))
                                       (str (stream-view/eval-markdown-js!
                                             md-sp
                                             "document.documentElement.style.getPropertyValue('--cv-surface').trim()"))))
                       {:critical? false})
        ;; Block-frozen incremental streaming (#cv-frozen DOM immutability across deltas)
        (wait-webview-until!
         (fn []
           (>= (long (or (on-fx #(stream-view/eval-stream-js!
                                  smd-sp
                                  "document.getElementById('cv-frozen').children.length"))
                         0))
               2))
         5000)
        (on-fx #(stream-view/eval-stream-js!
                 smd-sp
                 "window.__firstFrozen = document.getElementById('cv-frozen').firstElementChild; true;"))
        (stream/append! :s4-jfx/md-stream " continues.\n\nThird block streaming...")
        (wait-webview-until!
         (fn []
           (>= (long (or (on-fx #(stream-view/eval-stream-js!
                                  smd-sp
                                  "document.getElementById('cv-frozen').children.length"))
                         0))
               3))
         5000)
        (report/check! rep "stage4/stream-markdown-block-frozen-dom-preserved"
                       [1 true "Third block streaming..."]
                       (on-fx #(vector (:load-count (stream-view/stream-view-state smd-sp))
                                       (boolean (stream-view/eval-stream-js!
                                                 smd-sp
                                                 "window.__firstFrozen === document.getElementById('cv-frozen').firstElementChild"))
                                       (str (stream-view/eval-stream-js!
                                             smd-sp
                                             "document.getElementById('cv-tail').textContent.trim()"))))
                       {:critical? false})
        (report/check! rep "stage4/render-errors" [] (into @errors (:errors (st/db store)))
                       {:critical? false})
        (stop!)
        (settle!)
        (report/check! rep "stage4/unsubscribed-and-disposed-on-unmount"
                       [true false true false]
                       (on-fx #(let [ls (stream-view/stream-view-state log-sp)
                                     ms (stream-view/stream-view-state smd-sp)]
                                 [(:disposed? ls) (:subscribed? ls)
                                  (:disposed? ms) (:subscribed? ms)]))
                       {:critical? false})
        (on-fx #(.close stage))))
    (finally
      (stream/close-and-evict! :s4-jfx/log-a)
      (stream/close-and-evict! :s4-jfx/log-b)
      (stream/close-and-evict! :s4-jfx/md-stream))))

(def ^:private ux-i18n-catalog
  (i18n/make-catalog
   {:ux/window-title {:en "Domain Desk"
                      :zh-Hant "域名工作台"
                      :zh-Hans "域名工作台"}
    :ux/active-domain {:en "Active domain: {domain}"
                       :zh-Hant "當前域名：{domain}"
                       :zh-Hans "当前域名：{domain}"}}))

(def ^:private ux-tr* (i18n/tr ux-i18n-catalog))

(def ^:private ux-memo-banner*
  (memo/memo-view
   (fn [domain]
     [:ui/text {:test-id "ux-greeting"
                :text (ux-tr* :ux/active-domain {:domain domain})}])))

(def ^:private ux-handlers
  {:events-fx
   {:ux/copy-domain
    (fn [_ [_ domain]]
      {:clipboard/copy {:text domain
                        :on-success [:ux/copied]}})}
   :events-db
   {:ux/copied (fn [db [_ s]] (update db :copied-items conj s))
    :ux/card-action (fn [db [_ act]] (update db :card-actions conj act))}})

(defn- ux-smoke-view [db]
  (let [domain (:domain db "research.acm.org")]
    [:ui/column {:gap 8 :style {:padding 10} :test-id "ux-root"}
     [:cloview/locale-switcher {:test-id "ux-lang"
                                :selected (:cloview/locale db :en)}]
     (ux-memo-banner* domain)
     [:cloview/task-steps {:test-id "ux-steps"
                           :summary "Pipeline"
                           :steps [{:id :s1 :title "Fetch" :status :done}
                                   {:id :s2 :title "Verify" :status :in-progress}]}]
     [:cloview/approval-banner {:test-id "ux-approval"
                                :gate-id "g-ux"
                                :title "Confirm"
                                :on-approve [:ux/card-action]
                                :on-reject [:ux/card-action]}]
     [:cloview/card {:test-id "ux-card"
                     :title "Domain Entry"
                     :context-menu [{:key :inspect
                                     :label "Inspect Card"
                                     :on-press [:ux/card-action :inspect]}
                                    {:divider? true}
                                    {:key :archive
                                     :label "Archive"
                                     :disabled? true
                                     :on-press [:ux/card-action :archive]}]}
      [:ui/row {:gap 8 :align :center}
       [:ui/text {:test-id "ux-domain"
                  :text domain
                  :selectable? true
                  :context-menu [{:key :copy
                                  :label "Copy Domain"
                                  :on-press [:ux/copy-domain domain]}]}]]]]))

(defn- i18n-and-clipboard-ux-checks! [rep]
  (comp/register!)
  (i18n/register!)
  (st/register-handlers! ux-handlers)
  (clipboard/reset-memory-clipboard!)
  (let [errors (atom [])
        store (st/create-store {:db {:cloview/locale :en
                                     :domain "research.acm.org"
                                     :copied-items []
                                     :card-actions []}})
        ^Stage stage (mount! store ux-smoke-view "Domain Desk" errors
                             {:install-effects? true
                              :design :modern
                              :title-fn (fn [_db] (ux-tr* :ux/window-title))})]
    (layout-stage! stage)
    (report/check! rep "i18n/initial-en-title-and-memo-text"
                   ["Domain Desk" "Active domain: research.acm.org" "1/2 steps"]
                   (on-fx #(vector (.getTitle stage)
                                   (.getText ^Label (lookup stage "ux-greeting"))
                                   (.getText ^Label (lookup stage "ux-steps/progress/text"))))
                   {:critical? false})
    ;; Switch live to :zh-Hant via :cloview/locale-switcher pill
    (on-fx #(.fire ^Button (lookup stage "ux-lang/zh-Hant")))
    (settle!)
    (report/check! rep "i18n/switch-zh-hant-updates-title-memo-and-composites"
                   [:zh-Hant "域名工作台" "當前域名：research.acm.org" "已完成 1/2 步" "[需人工審批]"]
                   (on-fx #(vector (:cloview/locale (st/db store))
                                   (.getTitle stage)
                                   (.getText ^Label (lookup stage "ux-greeting"))
                                   (.getText ^Label (lookup stage "ux-steps/progress/text"))
                                   (.getText ^Label (lookup stage "ux-approval/badge/text"))))
                   {:critical? false})
    ;; Switch live to :zh-Hans via :cloview/locale-switcher pill
    (on-fx #(.fire ^Button (lookup stage "ux-lang/zh-Hans")))
    (settle!)
    (report/check! rep "i18n/switch-zh-hans-updates-memo-and-composites"
                   [:zh-Hans "域名工作台" "当前域名：research.acm.org" "已完成 1/2 步" "[需人工审批]"]
                   (on-fx #(vector (:cloview/locale (st/db store))
                                   (.getTitle stage)
                                   (.getText ^Label (lookup stage "ux-greeting"))
                                   (.getText ^Label (lookup stage "ux-steps/progress/text"))
                                   (.getText ^Label (lookup stage "ux-approval/badge/text"))))
                   {:critical? false})
    ;; Verify selectable :ui/text (read-only TextField + exact glyph width + ContextMenu)
    (let [^Node dom-node (on-fx #(lookup stage "ux-domain"))
          ^Node card-node (on-fx #(lookup stage "ux-card"))]
      (report/check! rep "ux/selectable-text-readonly-textfield-and-width"
                     [true false false "research.acm.org" true]
                     (on-fx #(let [^TextField tf dom-node]
                               [(instance? TextField dom-node)
                                (.isEditable tf)
                                (.isFocusTraversable tf)
                                (.getText tf)
                                (> (.getPrefWidth tf) 40.0)]))
                     {:critical? false})
      (on-fx #(let [^TextField tf dom-node
                    ^ContextMenu cm (.getContextMenu tf)
                    ^MenuItem mi (first (.getItems cm))]
                (.fire mi)))
      (settle!)
      (report/check! rep "ux/context-menu-copy-and-clipboard-fx"
                     ["research.acm.org" ["research.acm.org"]]
                     [(clipboard/last-copied-text)
                      (:copied-items (st/db store))]
                     {:critical? false})
      ;; Verify :cloview/card Region right-click ContextMenuEvent
      (on-fx #(Event/fireEvent
               card-node
               (ContextMenuEvent. ContextMenuEvent/CONTEXT_MENU_REQUESTED
                                  12.0 12.0 120.0 120.0 false nil)))
      (settle!)
      (report/check! rep "ux/card-context-menu-items-and-dispatch"
                     [3 true true [:inspect]]
                     (on-fx #(let [^ContextMenu cm (.get (.getProperties card-node)
                                                         :cloview.javafx.app/region-context-menu)
                                   items (when cm (vec (.getItems cm)))
                                   ^MenuItem first-mi (first items)
                                   ^MenuItem third-mi (nth items 2 nil)]
                               (when first-mi (.fire first-mi))
                               [(count items)
                                (instance? SeparatorMenuItem (second items))
                                (boolean (and third-mi (.isDisable third-mi)))
                                (:card-actions (st/db store))]))
                     {:critical? false}))
    (report/check! rep "ux/render-errors" [] @errors {:critical? false})
    (on-fx #(.close stage))))

(defn run-smoke! [out]
  (g/register!)
  (ks/register!)
  (let [started (report/now-ms)
        rep (report/new-report "jvm-cljfx-smoke" "jvm/javafx")]
    (swap! rep assoc :env (report/host-info))
    (try
      (greeter-checks! rep)
      (catch Throwable e (report/error! rep "greeter" e) (.printStackTrace e)))
    (try
      (kitchen-sink! rep)
      (catch Throwable e
        (swap! rep update :checks conj {:id "kitchen-sink/run" :ok false :critical false :actual (str e)})
        (.printStackTrace e)))
    (try
      (desktop-system-checks! rep)
      (catch Throwable e
        (swap! rep update :checks conj {:id "desktop-system/run" :ok false :critical false :actual (str e)})
        (.printStackTrace e)))
    (try
      (webview-checks! rep)
      (catch Throwable e
        (swap! rep update :checks conj {:id "webview/run" :ok false :critical false :actual (str e)})
        (.printStackTrace e)))
    (try
      (scroll-wheel-checks! rep)
      (catch Throwable e
        (swap! rep update :checks conj {:id "scroll/run" :ok false :critical false :actual (str e)})
        (.printStackTrace e)))
    (try
      (stage4-checks! rep)
      (catch Throwable e
        (swap! rep update :checks conj {:id "stage4/run" :ok false :critical false :actual (str e)})
        (.printStackTrace e)))
    (try
      (i18n-and-clipboard-ux-checks! rep)
      (catch Throwable e
        (swap! rep update :checks conj {:id "i18n-clipboard-ux/run" :ok false :critical false :actual (str e)})
        (.printStackTrace e)))
    (let [final (report/finish rep started (report/now-ms))]
      (report/write-json! out final)
      (println (str "jvm cljfx smoke: " (if (:ok final) "OK" "FAILED")
                    " (" (:checks_passed final) "/" (:checks_total final) " checks) -> " out))
      (if (:ok final) 0 1))))

(defn -main [& [out]]
  (let [code (run-smoke! (or out "verify/out/03-jvm-cljfx-smoke.json"))]
    (shutdown-agents)
    (javafx.application.Platform/exit)
    (System/exit code)))
