;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.app
  "JavaFX host for cloview apps (cljfx renderer + FX-thread executor + host effects).

    (app/start! {:store store :view root :title \"My app\" :width 480 :height 360})

  - the store's executor is switched to the JavaFX Application Thread, so dispatch! from
    any thread is marshalled with Platform/runLater;
  - every db change re-renders through cljfx (which diffs descriptions and only mutates
    what changed);
  - host effects are installed: :http :dispatch-later :timer/* :storage/* :file/*
    :lan/* and the JavaFX-specific :file/pick."
  (:require [cljfx.defaults :as defaults]
            [cljfx.lifecycle :as lifecycle]
            [cloview.core.i18n :as i18n]
            [cloview.core.store :as st]
            [cloview.core.stream :as stream]
            [cloview.core.theme :as core-theme]
            [cloview.core.tree :as t]
            [cloview.fx.clipboard :as clipboard]
            [cloview.fx.file :as file]
            [cloview.fx.http :as http]
            [cloview.fx.lan-sync :as lan-sync]
            [cloview.fx.storage :as storage]
            [cloview.fx.timer :as timer]
            [cloview.javafx.cljfx :as cv]
            [cloview.javafx.jdk :as jdk]
            [cloview.javafx.lifecycles :as lc]
            [cloview.javafx.theme :as jfx-theme])
  (:import [javafx.application Platform]
           [javafx.event Event EventHandler]
           [javafx.scene Node]
           [javafx.scene.control ContextMenu MenuItem SeparatorMenuItem TextInputControl]
           [javafx.scene.input Clipboard ClipboardContent ContextMenuEvent]
           [javafx.scene.paint Color]
           [javafx.stage FileChooser FileChooser$ExtensionFilter]))

(set! *warn-on-reflection* true)

(def fx-executor
  {:ui-thread? (fn [] (Platform/isFxApplicationThread))
   :post! (fn [f] (Platform/runLater ^Runnable f))})

(defn- payload [kind fx-event extra]
  (case kind
    :none nil
    :string (str fx-event)
    :boolean (boolean fx-event)
    :ratio (double fx-event)
    :select (get (::cv/options extra) fx-event)
    :tab-index (get (::cv/options extra) (int fx-event))
    :submit-text (.getText ^TextInputControl (.getSource ^Event fx-event))
    fx-event))

(defn- show-region-context-menu! [dispatch! ^ContextMenuEvent e items]
  (let [src (.getSource e)]
    (when (and (instance? Node src) (seq items))
      (let [^Node node src
            props (.getProperties node)
            _ (when-some [^ContextMenu prev (.get props ::region-context-menu)]
                (.hide prev))
            cm (ContextMenu.)]
        (doseq [item items]
          (if (or (:divider? item) (:separator? item))
            (.add (.getItems cm) (SeparatorMenuItem.))
            (let [mi (MenuItem. ^String (str (:label item "")))]
              (.setDisable mi (boolean (:disabled? item)))
              (when-some [tid (:test-id item)]
                (.setId mi ^String (str tid)))
              (when-some [on-press (:on-press item)]
                (.setOnAction mi
                              (reify EventHandler
                                (handle [_ _]
                                  (t/emit! dispatch! on-press :none nil)))))
              (.add (.getItems cm) mi))))
        (.put props ::region-context-menu cm)
        (when (some-> (.getScene node) .getWindow .isShowing)
          (.show cm node (.getScreenX e) (.getScreenY e)))))))

(defn map-event-handler
  "cljfx :fx.opt/map-event-handler translating JavaFX events to canonical payloads."
  [dispatch!]
  (fn [m]
    (let [kind (::cv/kind m)
          e (:fx/event m)]
      (when (and (::cv/consume? m) (instance? Event e))
        (.consume ^Event e))
      (if (= kind :context-menu)
        (when (instance? ContextMenuEvent e)
          (show-region-context-menu! dispatch! e (::cv/items m)))
        (t/emit! dispatch! (::cv/event m) (if (= kind :none) :none :value) (payload kind e m))))))

(defn- pick-files! [{:keys [title extensions multiple? on-picked on-cancel]} {:keys [dispatch!]}]
  (let [fc (FileChooser.)]
    (.setTitle fc (str (or title "Open")))
    (when (seq extensions)
      (.add (.getExtensionFilters fc)
            (FileChooser$ExtensionFilter. "Supported files"
                                          ^java.util.List (mapv #(str "*." %) extensions))))
    (let [files (if multiple?
                  (seq (.showOpenMultipleDialog fc nil))
                  (some-> (.showOpenDialog fc nil) list))]
      (if (seq files)
        (when on-picked (dispatch! (conj on-picked (mapv #(.getAbsolutePath ^java.io.File %) files))))
        (when on-cancel (dispatch! on-cancel))))))

(defn install-effects!
  "Install every host effect for the JVM."
  [{:keys [app-id] :or {app-id "cloview"}}]
  (timer/install!)
  (http/install!)
  (storage/install! {:app-id app-id})
  (file/install! {:app-id app-id})
  (lan-sync/install!)
  (clipboard/install!)
  (clipboard/set-backend!
   {:copy! (fn [s]
             (let [write! (fn []
                            (try
                              (let [^Clipboard cb (Clipboard/getSystemClipboard)
                                    cc (ClipboardContent.)]
                                (.putString cc ^String (str s))
                                (.setContent cb cc))
                              (catch Throwable _ nil)))]
               (if (Platform/isFxApplicationThread)
                 (write!)
                 (try
                   (Platform/runLater ^Runnable write!)
                   (catch IllegalStateException _ nil)))))
    :read! (fn []
             (when (Platform/isFxApplicationThread)
               (try
                 (let [^Clipboard cb (Clipboard/getSystemClipboard)]
                   (when (.hasString cb)
                     (.getString cb)))
                 (catch Throwable _ nil))))})
  (st/reg-fx :file/pick pick-files!)
  (stream/set-executor! fx-executor)
  :installed)

(def ^:private db-design-keywords
  #{:fluent :gnome :modern :modena :none})

(def ^:private db-mode-keywords
  #{:light :dark :system})

(defn effective-theme-opts
  "Derive effective `:design`, `:theme`, `:locale`, and `:title` options for `db` merged
  onto `opts`:
    - `:design`: `(:design-fn opts)` when a fn, else `(:cloview/design db)` or `(:design db)`
      when it is one of `#{:fluent :gnome :modern :modena :none}`, else
      `(jfx-theme/resolve-design opts)` (returning `nil` for stock Modena).
    - `:theme`: `(:theme-fn opts)` when a fn, else `(:cloview/theme db)`, `(:theme-mode db)`,
      or `(:theme db)` when it is one of `#{:light :dark :system}`, else
      `(:theme opts :light)`.
    - `:locale`: `(i18n/effective-locale opts db)`.
    - `:title`: `(:title-fn opts)` when a fn, else `(:cloview/title db)` when non-empty,
      else `(:title opts \"cloview\")`."
  [opts db]
  (let [eff-locale (i18n/effective-locale opts db)
        eff-title (binding [i18n/*locale* eff-locale]
                    (cond
                      (fn? (:title-fn opts))
                      (str ((:title-fn opts) db))

                      (and (map? db) (seq (str (:cloview/title db ""))))
                      (str (:cloview/title db))

                      :else
                      (:title opts "cloview")))
        opts' (assoc opts :locale eff-locale :title eff-title)]
    (if (false? (:fluent? opts'))
      (assoc opts' :theme (jfx-theme/normalize-mode (:theme opts' :light)))
      (let [eff-design (cond
                         (fn? (:design-fn opts'))
                         (jfx-theme/normalize-design ((:design-fn opts') db))

                         (and (map? db) (contains? db-design-keywords (:cloview/design db)))
                         (jfx-theme/normalize-design (:cloview/design db))

                         (and (map? db) (contains? db-design-keywords (:design db)))
                         (jfx-theme/normalize-design (:design db))

                         :else
                         (jfx-theme/resolve-design opts'))
            eff-mode (cond
                       (fn? (:theme-fn opts'))
                       (jfx-theme/normalize-mode ((:theme-fn opts') db))

                       (and (map? db) (contains? db-mode-keywords (:cloview/theme db)))
                       (jfx-theme/normalize-mode (:cloview/theme db))

                       (and (map? db) (contains? db-mode-keywords (:theme-mode db)))
                       (jfx-theme/normalize-mode (:theme-mode db))

                       (and (map? db) (contains? db-mode-keywords (:theme db)))
                       (jfx-theme/normalize-mode (:theme db))

                       :else
                       (jfx-theme/normalize-mode (:theme opts' :light)))]
        (-> opts'
            (dissoc :fluent?)
            (assoc :design eff-design
                   :theme eff-mode))))))

(def ^:private cached-scene-fills
  (delay
    (into {}
          (for [d [:fluent :gnome :modern]
                m [:light :dark]]
            [[d m] (Color/web ^String (:bg-canvas (core-theme/palette d m)))]))))

(defn- resolve-scene-theme [opts]
  (let [design (jfx-theme/resolve-design opts)
        mode (jfx-theme/normalize-mode (:theme opts :light))
        scene-fill (when design (get @cached-scene-fills [design mode]))
        sheets (jfx-theme/effective-stylesheets opts)]
    {:design (or design :fluent)
     :mode mode
     :stylesheets sheets
     :scene-fill scene-fill}))

(defn stage-desc
  "Wrap a root description into a stage. Uses JavaFX's native `Modena` stylesheet (plus
  lightweight button-variant classes) by default; pass `:design :fluent | :gnome | :modern`
  (with optional `:theme :light | :dark`), `:fluent? true`, or custom `:stylesheets` URIs
  to opt into a design system or custom CSS."
  [{:keys [title width height showing on-close x y]
    :or {title "cloview" width 480 height 360 showing true}
    :as opts}
   root-desc]
  (let [{:keys [stylesheets scene-fill]} (resolve-scene-theme opts)
        scene (cond-> {:fx/type :scene
                       :root (or root-desc {:fx/type :region})}
                (seq stylesheets) (assoc :stylesheets stylesheets)
                (some? scene-fill) (assoc :fill scene-fill))]
    (cond-> {:fx/type :stage
             :showing showing
             :title title
             :width (double width)
             :height (double height)
             :scene scene}
      on-close (assoc :on-close-request (fn [_] (on-close)))
      x (assoc :x (double x))
      y (assoc :y (double y)))))

(defn- advance-root [component desc fx-opts]
  (cond
    (and (nil? component) (nil? desc)) nil
    (nil? component) (lifecycle/create lifecycle/root desc fx-opts)
    (nil? desc) (do (lifecycle/delete lifecycle/root component fx-opts) nil)
    :else (lifecycle/advance lifecycle/root component desc fx-opts)))

(defn create-renderer
  "Coalescing JavaFX renderer for `view` (db -> hiccup). Updates triggered on the JavaFX
  Application Thread advance `lifecycle/root` synchronously on the current pulse (0 extra
  frame of `Platform/runLater` deferral), while off-thread or re-entrant updates coalesce
  into at most one queued FX turn. `wrap-desc` (optional) post-processes the stage
  description (smoke tests use it to observe instances)."
  [{:keys [store view wrap-desc error-handler] :as opts}]
  (when-not (::jdk-checked? opts) (jdk/enforce-policy! opts))
  (stream/set-executor! fx-executor)
  (let [fx-opts (defaults/fill-opts
                 {:fx.opt/map-event-handler (map-event-handler #(st/dispatch! store %))
                  :fx.opt/type->lifecycle lc/type->lifecycle})
        err-fn (or error-handler (fn [^Throwable e] (.printStackTrace e)))
        tcache (cv/make-translation-cache)
        db->desc (fn [db]
                   (let [eff-opts (effective-theme-opts opts db)
                         eff-locale (:locale eff-opts i18n/default-locale)
                         design-spec (assoc (resolve-scene-theme eff-opts) :locale eff-locale)
                         root-desc (binding [i18n/*locale* eff-locale
                                             cv/*design-spec* design-spec]
                                     (cv/translate-cached tcache (view db)))
                         desc (stage-desc eff-opts root-desc)]
                     (if wrap-desc (wrap-desc desc) desc)))
        *state (atom {:component nil
                      :advancing? false
                      :scheduled? false
                      :has-pending? false
                      :latest-db nil
                      :waiters []
                      :unmounted? false})
        drain-on-fx!
        (fn []
          (loop []
            (let [[old new]
                  (swap-vals!
                   *state
                   (fn [s]
                     (cond
                       (:unmounted? s)
                       (assoc s
                              :component nil
                              :has-pending? false
                              :waiters []
                              :advancing? false)

                       (:has-pending? s)
                       (assoc s
                              :has-pending? false
                              :waiters [])

                       :else
                       (assoc s :advancing? false))))]
              (cond
                (:unmounted? old)
                (do (when-some [comp (:component old)]
                      (try
                        (lifecycle/delete lifecycle/root comp fx-opts)
                        (catch Throwable e
                          (err-fn e))))
                    (doseq [w (:waiters old)]
                      (deliver w nil)))

                (:advancing? new)
                (let [comp (:component old)
                      new-comp (try
                                 (advance-root comp (db->desc (:latest-db old)) fx-opts)
                                 (catch Throwable e
                                   (err-fn e)
                                   comp))]
                  (swap! *state
                         (fn [s]
                           (if (:unmounted? s)
                             (assoc s :component new-comp)
                             (assoc s :component new-comp))))
                  (doseq [w (:waiters old)]
                    (deliver w new-comp))
                  (recur))

                :else nil))))
        run-scheduled!
        (fn []
          (let [[old new]
                (swap-vals!
                 *state
                 (fn [s]
                   (let [s' (assoc s :scheduled? false)]
                     (if (and (not (:advancing? s'))
                              (or (:unmounted? s') (:has-pending? s')))
                       (assoc s' :advancing? true)
                       s'))))]
            (when (and (not (:advancing? old)) (:advancing? new))
              (drain-on-fx!))))]
    (fn render
      ([] (render (:latest-db @*state)))
      ([db]
       (let [waiter (promise)
             on-fx? (Platform/isFxApplicationThread)
             unmount? (identical? ::unmount db)
             [old new]
             (swap-vals!
              *state
              (fn [s]
                (cond
                  (and (:unmounted? s) (not unmount?))
                  s

                  unmount?
                  (let [s' (-> s
                               (assoc :unmounted? true :has-pending? false)
                               (update :waiters conj waiter))]
                    (cond
                      (:advancing? s') s'
                      on-fx? (assoc s' :advancing? true)
                      (:scheduled? s') s'
                      :else (assoc s' :scheduled? true)))

                  :else
                  (let [s' (-> s
                               (assoc :latest-db db :has-pending? true)
                               (update :waiters conj waiter))]
                    (cond
                      (:advancing? s') s'
                      on-fx? (assoc s' :advancing? true)
                      (:scheduled? s') s'
                      :else (assoc s' :scheduled? true))))))]
         (cond
           (and (:unmounted? old) (not unmount?))
           (deliver waiter nil)

           (and (not (:advancing? old)) (:advancing? new))
           (drain-on-fx!)

           (and (not (:scheduled? old)) (:scheduled? new))
           (Platform/runLater ^Runnable run-scheduled!))
         waiter)))))

(defn start!
  "Mount `view` for `store` in a JavaFX stage. Options: :store :view :title :width
  :height :app-id :exit-on-close? :install-effects? (default true) :oracle-jdk (:ignore
  default, or :warn | :forbid-commercial | :forbid). Returns {:renderer r :store s :stop!
  (fn []) :mounted p}; deref (:mounted result) to wait for the first render."
  [{:keys [store exit-on-close? install-effects? app-id]
    :or {install-effects? true}
    :as opts}]
  (jdk/enforce-policy! opts)
  (when install-effects? (install-effects! {:app-id (or app-id "cloview")}))
  (st/set-executor! store fx-executor)
  (let [stop! (atom nil)
        renderer (create-renderer
                  (cond-> (assoc opts ::jdk-checked? true)
                    exit-on-close? (assoc :on-close (fn [] (@stop!) (Platform/exit) (shutdown-agents)))))
        app-db (st/app-db store)
        watch-key [::mount renderer]
        _ (add-watch app-db watch-key (fn [_ _ _ new-db] (renderer new-db)))
        mounted (renderer @app-db)]
    (reset! stop! (fn []
                    (remove-watch app-db watch-key)
                    (renderer ::unmount)
                    nil))
    {:renderer renderer :store store :stop! @stop! :mounted mounted}))
