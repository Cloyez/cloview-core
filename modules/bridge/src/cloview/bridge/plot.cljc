;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.bridge.plot
  "Language-agnostic Mode B visualization client for decoupled plot and interactive widget
  workers (Scicloj, R, Python, Julia, C#, Java, etc.) speaking `\"plot/render\"` and
  `\"widget/render\"` over `cloview-bridge/1`.

    ;; once, after cloview.bridge/install! with your visualization backend manifest:
    (plot/install! {:backend :plot})

    ;; Tier 1 — native static (:ui/image) or 60-120 fps Canvas overlay (:ui/interactive-plot):
    {:plot/render {:id :weight-trend :plot \"weight_trend\"
                   :data {:date [\"2026-10-01\" \"2026-10-08\"] :kg [71.2 70.8]}
                   :width 640 :height 360}}

    ;; Tier 2 — interactive HTML/JS widget island (:ui/webview + window.cloview bridge):
    {:widget/render {:id :sales-widget :widget \"plotly_bars\"
                     :data {:cat [\"Q1\" \"Q2\"] :val [120 210]}
                     :width 640 :height 400}}

    ;; in the view:
    (plot/plot-view db :weight-trend {})
    (plot/interactive-plot-view db :weight-trend {:brush :x :selection (:brush db)
                                                  :on-brush [:chart/brush]
                                                  :on-click [:chart/click]})
    (plot/widget-view db :sales-widget {:bridge-data (:widget-cmd db)
                                        :on-message [:chart/widget-event]})

  State slots:
    [:cloview/plots id] =
      {:status :rendering|:ready|:failed :seq n :spec spec :pending spec
       :image {:path :width :height :width-px :height-px :format :ms :coordmap} :error \"...\"}
    [:cloview/widgets id] =
      {:status :rendering|:ready|:failed :seq n :spec spec :pending spec
       :widget {:path :widget :width :height :format :ms} :error \"...\"}

  One request per slot is in flight at a time. A new request for a slot that is still
  rendering replaces `:pending` and is sent as soon as the active render finishes, while
  keeping the previous image or widget mounted on screen without flicker.

  For R-specific manifest helpers and `:r/plot` / `:r/widget` convenience aliases, see
  `cloview.bridge.plot-r`."
  (:require [clojure.string :as str]
            [cloview.core.store :as st]
            [cloview.fx.codec :as codec]))

(defonce ^:private cfg (atom {:backend :plot}))

(defn plot-state
  "The slot of plot `id` in `db` under `[:cloview/plots id]`, or nil."
  [db id]
  (get-in db [:cloview/plots id]))

(defn widget-state
  "The slot of widget `id` in `db` under `[:cloview/widgets id]`, or nil."
  [db id]
  (get-in db [:cloview/widgets id]))

(defn- tag-of [id n]
  (str (str/replace (codec/json-key id) #"[^A-Za-z0-9_-]" "_") "-" n))

;; ---------------------------------------------------------------------------
;; Tier 1: plot/render (:cloview/plots)

(defn- check-spec [{:keys [id plot format] :as spec}]
  (when-not (keyword? id)
    (throw (ex-info ":plot/render needs :id, a keyword naming the plot slot" {:spec spec})))
  (when-not (and (string? plot) (seq plot))
    (throw (ex-info ":plot/render needs :plot, the name of a plot function" {:spec spec})))
  (when-not (contains? #{nil "png" "svg"} format)
    (throw (ex-info ":plot/render :format must be \"png\" or \"svg\"" {:spec spec}))))

(defn- send-fx
  "Effects that send `spec` as request number n of its plot slot."
  [db {:keys [id plot data options width height scale format timeout-ms backend] :as spec}]
  (let [n (inc (or (:seq (plot-state db id)) 0))
        params {:plot plot
                :data (or data {})
                :options (or options {})
                :width (or width 640)
                :height (or height 400)
                :scale (or scale 2)
                :format (or format "png")
                :tag (tag-of id n)}]
    {:db (update-in db [:cloview/plots id] merge {:status :rendering :seq n :spec spec :pending nil})
     :backend/call (cond-> {:backend (or backend (:backend @cfg))
                            :method "plot/render"
                            :id [:plot/render id n]
                            :params params
                            :on-success [:plot/done id n]
                            :on-failure [:plot/failed id n]}
                     timeout-ms (assoc :timeout-ms timeout-ms))}))

(defn request-fx
  "The effects of asking for plot `spec` (what the `:plot/render` effect does), for
  handlers that prefer to return them directly."
  [db spec]
  (check-spec spec)
  (if (= :rendering (:status (plot-state db (:id spec))))
    {:db (assoc-in db [:cloview/plots (:id spec) :pending] spec)}
    (send-fx db spec)))

(defn- finish-plot
  "Effects after request n of plot `id` ended with `changes`; sends any waiting request."
  [db id n changes]
  (let [slot (plot-state db id)]
    (if (not= n (:seq slot))
      {}
      (let [db' (update-in db [:cloview/plots id] merge changes)]
        (if-some [next-spec (:pending slot)]
          (send-fx db' next-spec)
          {:db db'})))))

;; ---------------------------------------------------------------------------
;; Tier 2: widget/render (:cloview/widgets)

(defn- check-widget-spec [{:keys [id widget] :as spec}]
  (when-not (keyword? id)
    (throw (ex-info ":widget/render needs :id, a keyword naming the widget slot" {:spec spec})))
  (when-not (and (string? widget) (seq widget))
    (throw (ex-info ":widget/render needs :widget, the name of a widget function" {:spec spec}))))

(defn- send-widget-fx
  "Effects that send widget `spec` as request number n of its widget slot."
  [db {:keys [id widget data options width height background timeout-ms backend] :as spec}]
  (let [n (inc (or (:seq (widget-state db id)) 0))
        params (cond-> {:widget widget
                        :data (or data {})
                        :options (or options {})
                        :width (or width 640)
                        :height (or height 400)
                        :tag (tag-of id n)}
                 (some? background) (assoc :background background))]
    {:db (update-in db [:cloview/widgets id] merge {:status :rendering :seq n :spec spec :pending nil})
     :backend/call (cond-> {:backend (or backend (:backend @cfg))
                            :method "widget/render"
                            :id [:widget/render id n]
                            :params params
                            :on-success [:widget/done id n]
                            :on-failure [:widget/failed id n]}
                     timeout-ms (assoc :timeout-ms timeout-ms))}))

(defn widget-request-fx
  "The effects of asking for widget `spec` (what the `:widget/render` effect does), for
  handlers that prefer to return them directly."
  [db spec]
  (check-widget-spec spec)
  (if (= :rendering (:status (widget-state db (:id spec))))
    {:db (assoc-in db [:cloview/widgets (:id spec) :pending] spec)}
    (send-widget-fx db spec)))

(defn- finish-widget
  "Effects after request n of widget `id` ended with `changes`; sends any waiting request."
  [db id n changes]
  (let [slot (widget-state db id)]
    (if (not= n (:seq slot))
      {}
      (let [db' (update-in db [:cloview/widgets id] merge changes)]
        (if-some [next-spec (:pending slot)]
          (send-widget-fx db' next-spec)
          {:db db'})))))

;; ---------------------------------------------------------------------------
;; Store handlers & effect installation

(def handlers
  {:events-fx
   {:plot/start
    (fn [{:keys [db]} [_ spec]] (request-fx db spec))

    :plot/done
    (fn [{:keys [db]} [_ id n result]]
      (let [{:keys [width height]} (:spec (plot-state db id))]
        (finish-plot db id n {:status :ready
                              :error nil
                              :image (cond-> {:path (:path result)
                                              :width (or width 640)
                                              :height (or height 400)
                                              :width-px (:width_px result)
                                              :height-px (:height_px result)
                                              :format (:format result)
                                              :ms (:ms result)}
                                       (some? (:coordmap result))
                                       (assoc :coordmap (:coordmap result)))})))

    :plot/failed
    (fn [{:keys [db]} [_ id n failure]]
      (finish-plot db id n {:status :failed :error (or (:error failure) (str (:reason failure)))}))

    :widget/start
    (fn [{:keys [db]} [_ spec]] (widget-request-fx db spec))

    :widget/done
    (fn [{:keys [db]} [_ id n result]]
      (let [{:keys [width height widget]} (:spec (widget-state db id))]
        (finish-widget db id n {:status :ready
                                :error nil
                                :widget {:path (:path result)
                                         :widget (or (:widget result) widget)
                                         :width (or (:width result) width 640)
                                         :height (or (:height result) height 400)
                                         :format (or (:format result) "html")
                                         :ms (:ms result)}})))

    :widget/failed
    (fn [{:keys [db]} [_ id n failure]]
      (finish-widget db id n {:status :failed :error (or (:error failure) (str (:reason failure)))}))}})

(defn install!
  "Register the `:plot/render` and `:widget/render` effects and their store event handlers.
  Options: `:backend`, the default bridge backend id (default `:plot`; individual specs
  may also pass `:backend` to target a specific worker). Call after `cloview.bridge/install!`."
  ([] (install! {}))
  ([{:keys [backend]}]
   (swap! cfg assoc :backend (or backend :plot))
   (st/register-handlers! handlers)
   (st/reg-fx :plot/render (fn [v {:keys [dispatch!]}]
                             (doseq [spec (if (map? v) [v] v)]
                               (dispatch! [:plot/start spec]))))
   (st/reg-fx :widget/render (fn [v {:keys [dispatch!]}]
                               (doseq [spec (if (map? v) [v] v)]
                                 (dispatch! [:widget/start spec]))))
   :installed))

;; ---------------------------------------------------------------------------
;; Views

(def ^:private note-style {:font-size 11 :color "#5F6368"})

(defn plot-view
  "Static view of plot `id`: its `:ui/image` at the logical size it was rendered for, the
  previous image (with a short note) while a new one renders, or a one-line `:ui/text`
  when there is nothing to show. Options: `:style`, `:empty-text`, `:test-id` (defaults to
  `\"plot-<id>\"`)."
  ([db id] (plot-view db id {}))
  ([db id {:keys [style empty-text] :as opts}]
   (let [{:keys [status image error]} (plot-state db id)
         test-id (or (:test-id opts)
                     (str "plot-" (str/replace (codec/json-key id) "/" "-")))]
     (cond
       image
       [:ui/column {:key [:cloview/plot id] :gap 4}
        [:ui/image {:test-id test-id
                    :src {:file (:path image)}
                    :fit :contain
                    :style (merge {:width (:width image) :height (:height image)} style)}]
        (case status
          :rendering [:ui/text {:test-id (str test-id "-note") :style note-style :text "Updating the plot..."}]
          :failed [:ui/text {:test-id (str test-id "-note") :style (assoc note-style :color "#B3261E") :wrap? true
                             :text (str "The plot could not be updated: " error)}]
          nil)]

       (= :failed status)
       [:ui/text {:key [:cloview/plot id] :test-id (str test-id "-note") :wrap? true
                  :style (assoc note-style :color "#B3261E") :text (str "The plot could not be drawn: " error)}]

       (= :rendering status)
       [:ui/text {:key [:cloview/plot id] :test-id (str test-id "-note") :style note-style :text "Drawing the plot..."}]

       :else
       [:ui/text {:key [:cloview/plot id] :test-id (str test-id "-note") :style note-style
                  :text (or empty-text "No plot yet")}]))))

(defn interactive-plot-view
  "Tier 1 interactive desktop view of plot `id`: renders `:ui/interactive-plot` on JavaFX
  and WPF with 60-120 fps native Canvas range brushing, dynamic axis badges, hover
  crosshairs and bar/point click selection driven by the worker's `:coordmap` (falling
  back to `:ui/image` on the frozen V1 ClojureDart target).

  Options:
    :brush             `:x` (default), `:y`, `:xy`, or `:none`
    :selection         persisted brush selection map (`{:x-range ...}`, `{:x-labels ...}`)
    :show-crosshair?   boolean (default true; `:hovered?` alias also accepted)
    :show-axis-guides? boolean (default true)
    :show-tooltip?     boolean (default true)
    :fit               `:fill` (default, 1:1 coordinate alignment), `:contain`, `:cover`
    :design :theme     design system (`:fluent` | `:gnome` | `:modern`) & mode (`:light` | `:dark`)
    :on-brush          event vector dispatched with brush map on release, or nil on clear
    :on-click          event vector dispatched with `{:panel :x :y :x-label :y-label :item}`
    :on-hover          optional event vector (omit to keep 120 fps hover 100% local)
    :on-error          optional image load error event vector
    :style             style map merged onto the plot size
    :empty-text        placeholder text before the first render
    :test-id           override test-id (defaults to `\"plot-<id>\"`)"
  ([db id] (interactive-plot-view db id {}))
  ([db id {:keys [style empty-text] :as opts}]
   (let [{:keys [status image error]} (plot-state db id)
         test-id (or (:test-id opts)
                     (str "plot-" (str/replace (codec/json-key id) "/" "-")))]
     (cond
       image
       [:ui/column {:key [:cloview/plot id] :gap 4}
        #?(:cljd
           [:ui/image (cond-> {:test-id test-id
                               :src {:file (:path image)}
                               :fit :contain
                               :style (merge {:width (:width image) :height (:height image)} style)}
                        (some? (:on-error opts)) (assoc :on-error (:on-error opts)))]
           :default
           [:ui/interactive-plot
            (cond-> {:test-id test-id
                     :src {:file (:path image)}
                     :width (:width image)
                     :height (:height image)
                     :coordmap (:coordmap image)
                     :brush (or (:brush opts) :x)
                     :style (merge {:width (:width image) :height (:height image)} style)}
              (contains? opts :fit) (assoc :fit (:fit opts))
              (contains? opts :selection) (assoc :selection (:selection opts))
              (contains? opts :hovered?) (assoc :hovered? (:hovered? opts))
              (contains? opts :show-crosshair?) (assoc :show-crosshair? (:show-crosshair? opts))
              (contains? opts :show-axis-guides?) (assoc :show-axis-guides? (:show-axis-guides? opts))
              (contains? opts :show-tooltip?) (assoc :show-tooltip? (:show-tooltip? opts))
              (some? (:design opts)) (assoc :design (:design opts))
              (some? (:theme opts)) (assoc :theme (:theme opts))
              (some? (:on-brush opts)) (assoc :on-brush (:on-brush opts))
              (some? (:on-click opts)) (assoc :on-click (:on-click opts))
              (some? (:on-hover opts)) (assoc :on-hover (:on-hover opts))
              (some? (:on-error opts)) (assoc :on-error (:on-error opts)))])
        (case status
          :rendering [:ui/text {:test-id (str test-id "-note") :style note-style :text "Updating the plot..."}]
          :failed [:ui/text {:test-id (str test-id "-note") :style (assoc note-style :color "#B3261E") :wrap? true
                             :text (str "The plot could not be updated: " error)}]
          nil)]

       (= :failed status)
       [:ui/text {:key [:cloview/plot id] :test-id (str test-id "-note") :wrap? true
                  :style (assoc note-style :color "#B3261E") :text (str "The plot could not be drawn: " error)}]

       (= :rendering status)
       [:ui/text {:key [:cloview/plot id] :test-id (str test-id "-note") :style note-style :text "Drawing the plot..."}]

       :else
       [:ui/text {:key [:cloview/plot id] :test-id (str test-id "-note") :style note-style
                  :text (or empty-text "No plot yet")}]))))

(defn widget-view
  "Tier 2 interactive HTML/JS widget view of slot `id` (`[:cloview/widgets id]`): renders
  `:ui/webview` on JavaFX and WPF pointing at the local HTML bundle written by
  `\"widget/render\"` (with bidirectional `window.cloview` JS messaging), and falls back
  gracefully to a text note on the frozen V1 ClojureDart target.

  Options:
    :on-message  event vector dispatched with decoded JS payload (`:on-select` alias accepted)
    :on-select   alias for `:on-message` when `:on-message` is nil
    :bridge-data JSON-serializable Clojure value pushed to `window.cloview.onHostData`
    :init-script optional JS string evaluated on page load
    :on-load     optional event vector dispatched with `{:src ...}` on load
    :on-error    optional event vector dispatched with `{:src :error}` on failure
    :fill-width? when true, omits fixed `:width` so `:ui/webview` stretches 100% full-width
    :style       style map merged onto the widget's `{:width :height}` (or `{:height}` when `:fill-width?`)
    :empty-text  placeholder text before the first render
    :test-id     override test-id (defaults to `\"widget-<id>\"`)"
  ([db id] (widget-view db id {}))
  ([db id {:keys [style empty-text] :as opts}]
   (let [{:keys [status widget error]} (widget-state db id)
         test-id (or (:test-id opts)
                     (str "widget-" (str/replace (codec/json-key id) "/" "-")))
         on-msg (or (:on-message opts) (:on-select opts))
         fill-w? (boolean (:fill-width? opts))]
     (cond
       widget
       [:ui/column {:key [:cloview/widget id] :gap 4}
        #?(:cljd
           [:ui/text {:test-id test-id
                      :style note-style
                      :wrap? true
                      :text (str "Interactive widget (" (:widget widget) ") is available on desktop targets.")}]
           :default
           [:ui/webview
            (let [base-style (if fill-w?
                               {:height (:height widget)}
                               {:width (:width widget) :height (:height widget)})]
              (cond-> {:test-id test-id
                       :src {:file (:path widget)}
                       :height (:height widget)
                       :style (merge base-style style)}
                (not fill-w?) (assoc :width (:width widget))
                (contains? opts :bridge-data) (assoc :bridge-data (:bridge-data opts))
                (some? (:init-script opts)) (assoc :init-script (:init-script opts))
                (some? on-msg) (assoc :on-message on-msg)
                (some? (:on-load opts)) (assoc :on-load (:on-load opts))
                (some? (:on-error opts)) (assoc :on-error (:on-error opts))))])
        (case status
          :rendering [:ui/text {:test-id (str test-id "-note") :style note-style :text "Updating the widget..."}]
          :failed [:ui/text {:test-id (str test-id "-note") :style (assoc note-style :color "#B3261E") :wrap? true
                             :text (str "The widget could not be updated: " error)}]
          nil)]

       (= :failed status)
       [:ui/text {:key [:cloview/widget id] :test-id (str test-id "-note") :wrap? true
                  :style (assoc note-style :color "#B3261E") :text (str "The widget could not be drawn: " error)}]

       (= :rendering status)
       [:ui/text {:key [:cloview/widget id] :test-id (str test-id "-note") :style note-style :text "Drawing the widget..."}]

       :else
       [:ui/text {:key [:cloview/widget id] :test-id (str test-id "-note") :style note-style
                  :text (or empty-text "No widget yet")}]))))
