;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.bridge.rplot
  "R plots in cloview views (docs/R_VISUALIZATION_INTEGRATION.md). A long-lived R
  process (modules/bridge/backends/r/backend.R) speaks the bridge protocol and renders
  ggplot2 or base-R figures to PNG/SVG files; a canonical :ui/image shows them.

    ;; once, after cloview.bridge/install! with the R backend's manifest (id \"r\"):
    (rplot/install! {:backend :r})

    ;; from any event handler (data as columns):
    {:r/plot {:id :weight-trend :plot \"weight_trend\"
              :data {:date [\"2026-10-01\" \"2026-10-08\"] :kg [71.2 70.8]}
              :width 640 :height 360}}          ; logical px; :scale 2 (default) renders 1280x720

    ;; in the view (static :ui/image, or native desktop interactive overlay):
    (rplot/plot-view db :weight-trend {})
    (rplot/interactive-plot-view db :weight-trend {:brush :x :selection (:brush db)
                                                   :on-brush [:chart/brush]
                                                   :on-click [:chart/click]})

  :r/plot keys: :id (keyword, the slot), :plot (name of an R function plot_<name>),
  :data, :options (passed to the R function), :width :height (logical px, default
  640x400), :scale (default 2), :format \"png\"|\"svg\" (default \"png\"), :timeout-ms.

  State: [:cloview/r-plots id] =
    {:status :rendering|:ready|:failed :seq n :spec spec :pending spec
     :image {:path :width :height :width-px :height-px :format :ms :coordmap} :error \"...\"}
  One request per slot is in flight at a time. A new :r/plot for a slot that is still
  rendering replaces the waiting one (:pending) and is sent when the current render
  ends, so a window resize that asks for twenty sizes renders at most two. R works
  through requests one by one, so this matters more than cancelling would.
  While a new image renders, the previous one stays on screen.

  Every host that can start processes can use it (JVM, CLR, and ClojureDart on desktop)."
  (:require [clojure.string :as str]
            [cloview.core.store :as st]
            [cloview.fx.codec :as codec]))

(defonce ^:private cfg (atom {:backend :r}))

(defn plot-state
  "The slot of plot `id` in `db` (see the ns doc), or nil."
  [db id]
  (get-in db [:cloview/r-plots id]))

(defn- tag-of [id n]
  (str (str/replace (codec/json-key id) #"[^A-Za-z0-9_-]" "_") "-" n))

(defn- check-spec [{:keys [id plot format] :as spec}]
  (when-not (keyword? id)
    (throw (ex-info ":r/plot needs :id, a keyword naming the plot slot" {:spec spec})))
  (when-not (and (string? plot) (seq plot))
    (throw (ex-info ":r/plot needs :plot, the name of an R plot function" {:spec spec})))
  (when-not (contains? #{nil "png" "svg"} format)
    (throw (ex-info ":r/plot :format must be \"png\" or \"svg\"" {:spec spec}))))

(defn- send-fx
  "Effects that send `spec` as request number n of its slot."
  [db {:keys [id plot data options width height scale format timeout-ms] :as spec}]
  (let [n (inc (or (:seq (plot-state db id)) 0))
        params {:plot plot
                :data (or data {})
                :options (or options {})
                :width (or width 640)
                :height (or height 400)
                :scale (or scale 2)
                :format (or format "png")
                :tag (tag-of id n)}]
    {:db (update-in db [:cloview/r-plots id] merge {:status :rendering :seq n :spec spec :pending nil})
     :backend/call (cond-> {:backend (:backend @cfg)
                            :method "plot/render"
                            :id [:r/plot id n]
                            :params params
                            :on-success [:r/plot-done id n]
                            :on-failure [:r/plot-failed id n]}
                     timeout-ms (assoc :timeout-ms timeout-ms))}))

(defn request-fx
  "The effects of asking for `spec` (what the :r/plot effect does), for handlers that
  prefer to return them directly."
  [db spec]
  (check-spec spec)
  (if (= :rendering (:status (plot-state db (:id spec))))
    {:db (assoc-in db [:cloview/r-plots (:id spec) :pending] spec)}
    (send-fx db spec)))

(defn- finish
  "Effects after request n of `id` ended with `changes`; sends the waiting request."
  [db id n changes]
  (let [slot (plot-state db id)]
    (if (not= n (:seq slot))
      {}
      (let [db' (update-in db [:cloview/r-plots id] merge changes)]
        (if-some [next-spec (:pending slot)]
          (send-fx db' next-spec)
          {:db db'})))))

(def handlers
  {:events-fx
   {:r/plot-start
    (fn [{:keys [db]} [_ spec]] (request-fx db spec))

    :r/plot-done
    (fn [{:keys [db]} [_ id n result]]
      (let [{:keys [width height]} (:spec (plot-state db id))]
        (finish db id n {:status :ready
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

    :r/plot-failed
    (fn [{:keys [db]} [_ id n failure]]
      (finish db id n {:status :failed :error (or (:error failure) (str (:reason failure)))}))}})

(defn install!
  "Register the :r/plot effect and its events. Options: :backend, the bridge backend
  id of the R process (default :r). Call after cloview.bridge/install!."
  ([] (install! {}))
  ([{:keys [backend]}]
   (swap! cfg assoc :backend (or backend :r))
   (st/register-handlers! handlers)
   (st/reg-fx :r/plot (fn [v {:keys [dispatch!]}]
                        (doseq [spec (if (map? v) [v] v)] (dispatch! [:r/plot-start spec]))))
   :installed))

(def ^:private note-style {:font-size 11 :color "#5F6368"})

(defn plot-view
  "The view of plot `id`: its image at the logical size it was rendered for, the
  previous image (with a short note) while a new one renders, or a one-line text when
  there is nothing to show. Options: :style (merged into the image style),
  :empty-text."
  [db id {:keys [style empty-text]}]
  (let [{:keys [status image error]} (plot-state db id)
        test-id (str "r-plot-" (str/replace (codec/json-key id) "/" "-"))]
    (cond
      image
      [:ui/column {:key [:cloview/r-plot id] :gap 4}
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
      [:ui/text {:key [:cloview/r-plot id] :test-id (str test-id "-note") :wrap? true
                 :style (assoc note-style :color "#B3261E") :text (str "The plot could not be drawn: " error)}]

      (= :rendering status)
      [:ui/text {:key [:cloview/r-plot id] :test-id (str test-id "-note") :style note-style :text "Drawing the plot..."}]

      :else
      [:ui/text {:key [:cloview/r-plot id] :test-id (str test-id "-note") :style note-style
                 :text (or empty-text "No plot yet")}])))

(defn interactive-plot-view
  "Interactive desktop view of plot `id`: renders `:ui/interactive-plot` on JavaFX and
  WPF with 60-120 fps native Canvas range brushing, dynamic axis badges, hover crosshairs
  and bar/point click selection driven by the R worker's `:coordmap` (gracefully falling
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
    :empty-text        placeholder text before the first render"
  ([db id] (interactive-plot-view db id {}))
  ([db id {:keys [style empty-text] :as opts}]
   (let [{:keys [status image error]} (plot-state db id)
         test-id (or (:test-id opts)
                     (str "r-plot-" (str/replace (codec/json-key id) "/" "-")))]
     (cond
       image
       [:ui/column {:key [:cloview/r-plot id] :gap 4}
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
       [:ui/text {:key [:cloview/r-plot id] :test-id (str test-id "-note") :wrap? true
                  :style (assoc note-style :color "#B3261E") :text (str "The plot could not be drawn: " error)}]

       (= :rendering status)
       [:ui/text {:key [:cloview/r-plot id] :test-id (str test-id "-note") :style note-style :text "Drawing the plot..."}]

       :else
       [:ui/text {:key [:cloview/r-plot id] :test-id (str test-id "-note") :style note-style
                  :text (or empty-text "No plot yet")}]))))
