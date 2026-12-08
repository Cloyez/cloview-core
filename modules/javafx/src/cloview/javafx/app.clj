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
  (:require [cljfx.api :as fx]
            [cloview.core.store :as st]
            [cloview.core.theme :as core-theme]
            [cloview.core.tree :as t]
            [cloview.fx.file :as file]
            [cloview.fx.http :as http]
            [cloview.fx.lan-sync :as lan-sync]
            [cloview.fx.storage :as storage]
            [cloview.fx.timer :as timer]
            [cloview.javafx.cljfx :as cv]
            [cloview.javafx.lifecycles :as lc]
            [cloview.javafx.theme :as jfx-theme])
  (:import [javafx.application Platform]
           [javafx.event Event]
           [javafx.scene.control TextInputControl]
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

(defn map-event-handler
  "cljfx :fx.opt/map-event-handler translating JavaFX events to canonical payloads."
  [dispatch!]
  (fn [m]
    (let [kind (::cv/kind m)
          e (:fx/event m)]
      (when (and (::cv/consume? m) (instance? Event e))
        (.consume ^Event e))
      (t/emit! dispatch! (::cv/event m) (if (= kind :none) :none :value) (payload kind e m)))))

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
  (st/reg-fx :file/pick pick-files!)
  :installed)

(def ^:private db-design-keywords
  #{:fluent :gnome :modern :modena :none})

(def ^:private db-mode-keywords
  #{:light :dark :system})

(defn effective-theme-opts
  "Derive effective `:design` and `:theme` options for `db` merged onto `opts`:
    - `:design`: `(:design-fn opts)` when a fn, else `(:cloview/design db)` or `(:design db)`
      when it is one of `#{:fluent :gnome :modern :modena :none}`, else
      `(jfx-theme/resolve-design opts)` (returning `nil` for stock Modena).
    - `:theme`: `(:theme-fn opts)` when a fn, else `(:cloview/theme db)`, `(:theme-mode db)`,
      or `(:theme db)` when it is one of `#{:light :dark :system}`, else
      `(:theme opts :light)`."
  [opts db]
  (if (false? (:fluent? opts))
    (assoc opts :theme (jfx-theme/normalize-mode (:theme opts :light)))
    (let [eff-design (cond
                       (fn? (:design-fn opts))
                       (jfx-theme/normalize-design ((:design-fn opts) db))

                       (and (map? db) (contains? db-design-keywords (:cloview/design db)))
                       (jfx-theme/normalize-design (:cloview/design db))

                       (and (map? db) (contains? db-design-keywords (:design db)))
                       (jfx-theme/normalize-design (:design db))

                       :else
                       (jfx-theme/resolve-design opts))
          eff-mode (cond
                     (fn? (:theme-fn opts))
                     (jfx-theme/normalize-mode ((:theme-fn opts) db))

                     (and (map? db) (contains? db-mode-keywords (:cloview/theme db)))
                     (jfx-theme/normalize-mode (:cloview/theme db))

                     (and (map? db) (contains? db-mode-keywords (:theme-mode db)))
                     (jfx-theme/normalize-mode (:theme-mode db))

                     (and (map? db) (contains? db-mode-keywords (:theme db)))
                     (jfx-theme/normalize-mode (:theme db))

                     :else
                     (jfx-theme/normalize-mode (:theme opts :light)))]
      (-> opts
          (dissoc :fluent?)
          (assoc :design eff-design
                 :theme eff-mode)))))

(defn- attach-modal-scene-theme [desc sheets scene-fill]
  (if (and (or (seq sheets) (some? scene-fill)) (map? desc))
    (cond
      (= :scene (:fx/type desc))
      (cond-> desc
        (and (seq sheets) (not (contains? desc :stylesheets)))
        (assoc :stylesheets sheets)
        (and (some? scene-fill) (not (contains? desc :fill)))
        (assoc :fill scene-fill))

      (:refs desc)
      (update desc :refs (fn [refs]
                           (into {} (map (fn [[k v]] [k (attach-modal-scene-theme v sheets scene-fill)])) refs)))

      (:scene desc)
      (update desc :scene #(attach-modal-scene-theme % sheets scene-fill))

      (:children desc)
      (update desc :children (fn [cs] (mapv #(attach-modal-scene-theme % sheets scene-fill) cs)))

      (:items desc)
      (update desc :items (fn [cs] (mapv #(attach-modal-scene-theme % sheets scene-fill) cs)))

      (:content desc)
      (update desc :content #(attach-modal-scene-theme % sheets scene-fill))

      (:tabs desc)
      (update desc :tabs (fn [ts] (mapv #(attach-modal-scene-theme % sheets scene-fill) ts)))

      :else desc)
    desc))

(defn stage-desc
  "Wrap a root description into a stage. Uses JavaFX's native `Modena` stylesheet by
  default; pass `:design :fluent | :gnome | :modern` (with optional `:theme :light | :dark`),
  `:fluent? true`, or custom `:stylesheets` URIs to opt into a design system or custom CSS."
  [{:keys [title width height showing on-close x y]
    :or {title "cloview" width 480 height 360 showing true}
    :as opts}
   root-desc]
  (let [design (jfx-theme/resolve-design opts)
        mode (jfx-theme/normalize-mode (:theme opts :light))
        scene-fill (when design
                     (Color/web ^String (:bg-canvas (core-theme/palette design mode))))
        sheets (jfx-theme/stylesheets opts)
        styled-root (if (or (seq sheets) (some? scene-fill))
                      (attach-modal-scene-theme (or root-desc {:fx/type :region}) sheets scene-fill)
                      (or root-desc {:fx/type :region}))
        scene (cond-> {:fx/type :scene
                       :root styled-root}
                (seq sheets) (assoc :stylesheets sheets)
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

(defn create-renderer
  "cljfx renderer for `view` (db -> hiccup). `wrap-desc` (optional) post-processes the
  stage description (smoke tests use it to observe instances)."
  [{:keys [store view wrap-desc error-handler] :as opts}]
  (fx/create-renderer
   :middleware (fx/wrap-map-desc
                (fn [db]
                  (let [eff-opts (effective-theme-opts opts db)
                        design-spec {:design (or (jfx-theme/resolve-design eff-opts) :fluent)
                                     :mode (jfx-theme/normalize-mode (:theme eff-opts :light))}
                        root-desc (binding [cv/*design-spec* design-spec]
                                    (cv/translate (view db)))
                        desc (stage-desc eff-opts root-desc)]
                    (if wrap-desc (wrap-desc desc) desc))))
   :opts {:fx.opt/map-event-handler (map-event-handler #(st/dispatch! store %))
          :fx.opt/type->lifecycle lc/type->lifecycle}
   :error-handler (or error-handler (fn [^Throwable e] (.printStackTrace e)))))

(defn start!
  "Mount `view` for `store` in a JavaFX stage. Options: :store :view :title :width
  :height :app-id :exit-on-close? :install-effects? (default true). Returns
  {:renderer r :store s :stop! (fn [])}; deref (:mounted result) to wait for the first
  render."
  [{:keys [store view exit-on-close? install-effects? app-id]
    :or {install-effects? true}
    :as opts}]
  (when install-effects? (install-effects! {:app-id (or app-id "cloview")}))
  (st/set-executor! store fx-executor)
  (let [stop! (atom nil)
        renderer (create-renderer
                  (cond-> opts
                    exit-on-close? (assoc :on-close (fn [] (@stop!) (Platform/exit) (shutdown-agents)))))
        mounted (fx/mount-renderer (st/app-db store) renderer)]
    (reset! stop! (fn [] (fx/unmount-renderer (st/app-db store) renderer)))
    {:renderer renderer :store store :stop! @stop! :mounted mounted}))
