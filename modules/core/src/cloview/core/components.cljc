;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.components
  "Portable composite components, built only from canonical tags.

  Composites expand in `cloview.core.tree/normalize`, so hosts never see them: every
  host renders the result with its own native controls, and the same declaration means
  the same controls and events everywhere. Use them as function heads,

      [components/chip-group {:options [...] :selected #{...} :on-toggle [:filter/toggle :muscle]}]

  or call (register!) once and use the keyword tags :cloview/chip-group and
  :cloview/month-grid in data-only views. (Registration is an explicit call because
  ClojureDart does not run top-level side effects.)

  Accessibility rule followed by every component here: state is never conveyed by
  colour alone — selected chips are checked toggles, the selected calendar day is
  bracketed, plan progress is written out."
  (:require [clojure.string :as str]
            [cloview.core.i18n :as i18n]
            [cloview.core.text :as text]
            [cloview.core.theme :as theme]
            [cloview.core.tree :as t]))

;; ---------------------------------------------------------------------------
;; Multiple choice: toggle chips

(defn chip-group
  "Multiple choice as toggle chips (:ui/toggle) in a wrapping row (:ui/wrap): a stable
  set of chosen ids, independent labels and an optional explicit clear action.

  props
    :options     [{:id id :label \"text\" :disabled? bool}]  — order is kept; ids are
                 stable identities (each chip is keyed by its id)
    :selected    collection of selected ids
    :on-toggle   event vector; a chip dispatches (conj on-toggle id checked?)
                 — one event per user action, carrying the option and its new state
                 (never a recomputed whole set, which would go stale if two clicks
                 land before the next render)
    :on-clear    event vector for a trailing clear button (omitted when absent;
                 disabled while nothing is selected)
    :clear-label default \"Clear\"
    :empty-text  text shown when there are no options (e.g. \"No equipment yet\")
    :gap         spacing between chips (default 6); :run-gap between rows
    :disabled?   disables every chip and the clear button
    :test-id     prefix: <id>/<option-id>, <id>/clear; the group itself gets <id>"
  [{:keys [options selected on-toggle on-clear clear-label empty-text gap run-gap
           disabled? locale test-id style]
    :or {gap 6}}]
  (let [sel (set selected)
        loc (or locale i18n/*locale*)]
    [:ui/wrap (cond-> {:gap gap}
                run-gap (assoc :run-gap run-gap)
                style (assoc :style style)
                test-id (assoc :test-id test-id))
     (when (and (empty? options) empty-text)
       [:ui/text {:key ::empty :text (str empty-text)}])
     (for [{:keys [id label] :as option} options]
       [:ui/toggle (cond-> {:key id
                            :label (str (if (some? label) label id))
                            :checked (contains? sel id)}
                     (or disabled? (:disabled? option)) (assoc :disabled? true)
                     on-toggle (assoc :on-toggle (conj on-toggle id))
                     test-id (assoc :test-id (str test-id "/" id)))])
     (when on-clear
       [:ui/button (cond-> {:key ::clear
                            :label (or clear-label (i18n/ui-text loc :chip-group/clear))
                            :on-press on-clear}
                     (or disabled? (empty? sel)) (assoc :disabled? true)
                     test-id (assoc :test-id (str test-id "/clear")))])]))

;; ---------------------------------------------------------------------------
;; Training calendar: Monday-first 6 x 7 month grid

(def default-labels
  {:prev "<" :next ">" :today "Today" :set "set" :sets "sets" :min "min" :kcal "kcal"
   :done "done" :today-mark "(today)"})

(defn- round-int
  "Non-negative number rounded half up, as an integer (same on every host)."
  [x]
  (long (+ (double x) 0.5)))

(defn- quantity-text
  "Non-negative number as text: integers as such, otherwise one decimal (2.5 -> \"2.5\").
  Integer arithmetic only: on ClojureCLR 1.12.6 `str` of a double drops a zero fraction
  and .NET number formatting follows the current culture."
  [x]
  (let [tenths (round-int (* 10.0 (double x)))]
    (str (quot tenths 10) (when (pos? (rem tenths 10)) (str "." (rem tenths 10))))))

(defn- month-index
  "\"YYYY-MM\" -> months since year 0 (for range checks), nil when malformed."
  [s]
  (when (and (string? s) (= 7 (count s)) (= "-" (subs s 4 5)))
    (let [digits {"0" 0 "1" 1 "2" 2 "3" 3 "4" 4 "5" 5 "6" 6 "7" 7 "8" 8 "9" 9}
          num (fn [part] (reduce (fn [n ch] (when (and n (contains? digits ch)) (+ (* 10 n) (get digits ch))))
                                 0 (map #(subs part % (inc %)) (range (count part)))))
          y (num (subs s 0 4))
          m (num (subs s 5 7))]
      (when (and y m (<= 1 m 12)) (+ (* 12 y) (dec m))))))

(defn default-cell-label
  "Text of one dated calendar cell: every value is written out (no colour-only cues)."
  [{:keys [day duration-min sets planned-items completed-items]}
   kcal selected? today? labels]
  (let [minutes (or duration-min 0)
        active? (or (pos? (or sets 0)) (pos? minutes))
        lines [(str (if selected? (str "[" day "]") day)
                    (when today? (str " " (:today-mark labels))))
               (when active?
                 (str sets " " (if (= 1 sets) (:set labels) (:sets labels))
                      " · " (quantity-text minutes) " " (:min labels)))
               (when active?
                 (if (number? kcal)
                   (str (round-int kcal) " " (:kcal labels))
                   (str "? " (:kcal labels))))
               (when (pos? (or planned-items 0))
                 (str completed-items "/" planned-items " " (:done labels)))]]
    (apply str (interpose "\n" (remove nil? lines)))))

(defn month-grid
  "Monday-first month calendar: a header (previous / title / next / today) above a
  7-column :ui/grid holding the weekday names and the 42 date cells — the shape the
  fitness app's reference core returns (clogem.fitness.analytics/calendar, in
  cloview-examples).

  props
    :calendar   {:month \"YYYY-MM\" :weekdays [7 names]
                 :cells [42 x {:date \"YYYY-MM-DD\" | nil, :day n, :in-month? bool,
                               :duration-min x, :sets n, :planned-items n,
                               :completed-items n, :plan-complete? bool}]}
    :selected   \"YYYY-MM-DD\" or nil            :today \"YYYY-MM-DD\" or nil
    :kcal       {date kcal-or-nil}; a day with activity and no number shows \"? kcal\"
                (unknown energy is never shown as 0)
    :on-select  event vector; a dated cell dispatches (conj on-select date), including
                adjacent-month cells; blank (nil-date) cells are disabled and emit nothing
    :on-prev :on-next :on-today   navigation event vectors
    :min-month \"1900-01\"  :max-month \"2100-12\"  — navigation beyond is disabled
    :title      header text (default: the month)
    :labels     overrides for default-labels (localization)
    :cell-label (fn [cell kcal selected? today? labels] text) replaces default-cell-label
    :gap 4      :cell-height 76 (px; every cell has the same size)
    :test-id    prefix: <id>/prev <id>/next <id>/today <id>/<date>"
  [{:keys [calendar selected today kcal on-select on-prev on-next on-today
           min-month max-month title labels cell-label gap locale test-id style cell-height]
    :or {min-month "1900-01" max-month "2100-12" gap 4 cell-height 76}}]
  (let [labels (merge (i18n/month-grid-labels (or locale i18n/*locale*)) labels)
        cell-label (or cell-label default-cell-label)
        month (:month calendar)
        mi (month-index month)
        prev-off? (or (nil? on-prev) (nil? mi) (<= mi (or (month-index min-month) mi)))
        next-off? (or (nil? on-next) (nil? mi) (>= mi (or (month-index max-month) mi)))
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))]
    [:ui/column (cond-> {:gap gap}
                  style (assoc :style style)
                  test-id (assoc :test-id test-id))
     [:ui/row {:key ::header :gap gap :align :center}
      [:ui/button (cond-> {:label (:prev labels) :disabled? prev-off?}
                    (not prev-off?) (assoc :on-press on-prev)
                    test-id (assoc :test-id (tid "prev")))]
      [:ui/text (cond-> {:text (str (or title month)) :style {:font-size 16 :font-weight :semibold}}
                  test-id (assoc :test-id (tid "title")))]
      [:ui/spacer]
      [:ui/button (cond-> {:label (:today labels) :disabled? (nil? on-today)}
                    on-today (assoc :on-press on-today)
                    test-id (assoc :test-id (tid "today")))]
      [:ui/button (cond-> {:label (:next labels) :disabled? next-off?}
                    (not next-off?) (assoc :on-press on-next)
                    test-id (assoc :test-id (tid "next")))]]
     (into [:ui/grid {:key ::cells :gap gap :columns (vec (repeat 7 {:fr 1}))}]
           (concat
            (map-indexed (fn [i wd]
                           [:ui/text {:key (str "wd" i) :grid/row 0 :grid/col i :text (str wd)
                                      :style {:text-align :center :font-weight :semibold}}])
                         (:weekdays calendar))
            (map-indexed
             (fn [i {:keys [date in-month?] :as cell}]
               (let [selected? (and (some? date) (= date selected))
                     today? (and (some? date) (= date today))
                     props {:key (str "cell" i)
                            :grid/row (inc (quot i 7))
                            :grid/col (rem i 7)
                            :label (if date
                                     (cell-label cell (get kcal date) selected? today? labels)
                                     "")
                            ;; equal cells: a fixed height (4 text lines), full column width
                            :style (cond-> {:height cell-height}
                                     (not in-month?) (assoc :opacity 0.55)
                                     selected? (assoc :border {:width 2 :color "#3366cc"}))}]
                 [:ui/button (cond-> props
                               (and date on-select) (assoc :on-press (conj on-select date))
                               (nil? date) (assoc :disabled? true)
                               (and date test-id) (assoc :test-id (tid date)))]))
             (:cells calendar))))]))

;; ---------------------------------------------------------------------------
;; Design-system layout & feedback building blocks

(defn- slot-nodes
  "Normalize a slot prop (nil, a single hiccup vector/node, or a seq/vector of hiccup
  elements) into a vector of children."
  [x]
  (cond
    (nil? x) []
    (t/node? x) [x]
    (and (vector? x) (let [h (first x)] (or (keyword? h) (fn? h)))) [x]
    (sequential? x) (into [] (remove nil?) x)
    :else [x]))

(defn section-header
  "Section heading row with optional subtitle and trailing control/node.

  props: {:keys [title subtitle trailing design theme test-id style]}"
  [{:keys [title subtitle trailing design theme test-id style]}]
  (let [p (theme/resolve-spec design theme)
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))]
    [:ui/row (cond-> {:gap 12 :align :center}
               style (assoc :style style)
               test-id (assoc :test-id test-id))
     [:ui/column {:key ::titles :gap 2}
      (when (some? title)
        [:ui/text (cond-> {:key ::title
                           :text (str title)
                           :style (theme/text-style p :heading)}
                    test-id (assoc :test-id (tid "title")))])
      (when (some? subtitle)
        [:ui/text (cond-> {:key ::subtitle
                           :text (str subtitle)
                           :wrap? true
                           :style (theme/text-style p :caption)}
                    test-id (assoc :test-id (tid "subtitle")))])]
     (when (some? trailing) trailing)]))

(defn card
  "Themed surface container with optional header (title, subtitle, trailing) and body
  children.

  props: {:keys [title subtitle trailing padding gap radius shadow context-menu design theme test-id style]}"
  [{:keys [title subtitle trailing padding gap radius shadow context-menu design theme test-id style]
    :or {gap 12 radius :md}}
   & children]
  (let [p (theme/resolve-spec design theme)
        base-style (theme/card-style (cond-> {:theme p :radius radius}
                                       (some? padding) (assoc :padding padding)
                                       (some? shadow) (assoc :shadow shadow)))
        header? (or (some? title) (some? subtitle) (some? trailing))
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))]
    (into [:ui/column (cond-> {:gap gap
                               :style (merge base-style style)}
                        (seq context-menu) (assoc :context-menu (vec context-menu))
                        test-id (assoc :test-id test-id))
           (when header?
             [:ui/row {:key ::header :gap 12 :align :center}
              [:ui/column {:key ::titles :gap 2}
               (when (some? title)
                 [:ui/text (cond-> {:key ::title
                                    :text (str title)
                                    :style (theme/text-style p :subheading)}
                             test-id (assoc :test-id (tid "title")))])
               (when (some? subtitle)
                 [:ui/text (cond-> {:key ::subtitle
                                    :text (str subtitle)
                                    :wrap? true
                                    :style (theme/text-style p :caption)}
                             test-id (assoc :test-id (tid "subtitle")))])]
              (when (some? trailing) trailing)])]
          children)))

(defn badge
  "Compact semantic status pill (:neutral :accent :success :warning :danger).
  Rendered as a styled :ui/box wrapping :ui/text so background, border, radius and
  padding render identically across JavaFX, WPF and Flutter.

  props: {:keys [text tone design theme test-id style]}"
  [{:keys [text tone design theme test-id style]
    :or {tone :neutral}}]
  (let [p (theme/resolve-spec design theme)
        bstyle (theme/badge-style p tone)
        merged (merge bstyle style)
        box-style (dissoc merged :color :font-size :font-weight :font-family :italic? :text-align)
        txt-style (select-keys merged [:color :font-size :font-weight :font-family :italic? :text-align])]
    [:ui/box (cond-> {:style box-style}
               test-id (assoc :test-id test-id))
     [:ui/text (cond-> {:text (str (or text ""))
                        :style txt-style}
                 test-id (assoc :test-id (str test-id "/text")))]]))

(defn stat-card
  "KPI metric card displaying a label, primary value and optional hint.

  props: {:keys [label value hint tone context-menu design theme test-id style]}"
  [{:keys [label value hint tone context-menu design theme test-id style]
    :or {tone :neutral}}]
  (let [p (theme/resolve-spec design theme)
        base-style (theme/card-style {:theme p :radius :md})
        {:keys [fg]} (theme/tone-tokens p tone)
        toned? (and (some? tone) (not= tone :neutral))
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))]
    [:ui/column (cond-> {:gap 6
                         :style (merge base-style style)}
                  (seq context-menu) (assoc :context-menu (vec context-menu))
                  test-id (assoc :test-id test-id))
     (when (some? label)
       [:ui/text (cond-> {:key ::label
                          :text (str label)
                          :style (theme/text-style p :label)}
                   test-id (assoc :test-id (tid "label")))])
     [:ui/text (cond-> {:key ::value
                        :text (str (if (some? value) value "—"))
                        :style (cond-> (theme/text-style p :title)
                                 toned? (assoc :color fg))}
                 test-id (assoc :test-id (tid "value")))]
     (when (some? hint)
       [:ui/text (cond-> {:key ::hint
                          :text (str hint)
                          :wrap? true
                          :style (cond-> (theme/text-style p :caption)
                                   toned? (assoc :color fg))}
                   test-id (assoc :test-id (tid "hint")))])]))

(defn callout
  "Status, alert or empty-state banner with semantic tone styling and optional action.
  `:action` may be a hiccup element or a button map `{:label :on-press :variant :disabled?}`.

  props: {:keys [title text tone action context-menu design theme test-id style]}"
  [{:keys [title text tone action context-menu design theme test-id style]
    :or {tone :neutral}}
   & children]
  (let [p (theme/resolve-spec design theme)
        {:keys [fg bg border]} (theme/tone-tokens p tone)
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))
        base-style {:background bg
                    :border {:width 1 :color border}
                    :radius (:md (:radii p theme/radii))
                    :padding 12}
        action-node (cond
                      (nil? action) nil
                      (map? action)
                      [:ui/button (cond-> {:key ::action
                                           :label (str (:label action "Action"))}
                                    (:variant action) (assoc :variant (:variant action))
                                    (:disabled? action) (assoc :disabled? true)
                                    (:on-press action) (assoc :on-press (:on-press action))
                                    (:style action) (assoc :style (:style action))
                                    test-id (assoc :test-id (or (:test-id action) (tid "action"))))]
                      :else action)]
    (into [:ui/column (cond-> {:gap 8
                               :style (merge base-style style)}
                        (seq context-menu) (assoc :context-menu (vec context-menu))
                        test-id (assoc :test-id test-id))
           [:ui/row {:key ::body :gap 12 :align :center}
            [:ui/column {:key ::content :gap 4}
             (when (some? title)
               [:ui/text (cond-> {:key ::title
                                  :text (str title)
                                  :style (assoc (theme/text-style p :subheading) :color fg)}
                           test-id (assoc :test-id (tid "title")))])
             (when (some? text)
               [:ui/text (cond-> {:key ::text
                                  :text (str text)
                                  :wrap? true
                                  :style (theme/text-style p :body)}
                           test-id (assoc :test-id (tid "text")))])]
            (when (some? action-node) action-node)]]
          children)))

;; ---------------------------------------------------------------------------
;; GNOME HIG-inspired portable navigation & preference composites

(defn view-switcher
  "GNOME HIG pill-segmented view switcher built on canonical `:ui/box`, `:ui/row` and
  `:ui/toggle`. Each option renders a keyed toggle (`:checked (= id selected)`) whose
  `:on-toggle` vector is `(conj on-select id)` (dispatched with the boolean toggle state
  appended; match with `(fn [db [_ id]] (assoc db :view id))`).

  props: {:keys [options selected on-select design theme disabled? test-id style]}"
  [{:keys [options selected on-select design theme disabled? test-id style]}]
  (let [p (theme/resolve-spec (or design :gnome) theme)
        pill-r (if (= :modern (:design p)) 6 10)
        bar-style (merge {:background (:bg-subtle p)
                          :border {:width 1 :color (:border-subtle p)}
                          :radius (inc pill-r)
                          :padding 3}
                         style)]
    [:ui/box (cond-> {:style bar-style}
               test-id (assoc :test-id test-id))
     (into [:ui/row {:gap 4 :align :center}]
           (for [{:keys [id label] :as opt} options]
             (let [active? (= id selected)
                   seg-style (if active?
                               {:background (:bg-surface p)
                                :color (:accent p)
                                :border {:width 1 :color (:accent-border p)}
                                :radius pill-r
                                :padding [5 14]
                                :font-weight :semibold}
                               {:background "transparent"
                                :color (:text-secondary p)
                                :border {:width 1 :color "transparent"}
                                :radius pill-r
                                :padding [5 14]})]
               [:ui/toggle (cond-> {:key id
                                    :label (str (if (some? label) label id))
                                    :checked active?
                                    :style seg-style}
                             (or disabled? (:disabled? opt)) (assoc :disabled? true)
                             on-select (assoc :on-toggle (conj on-select id))
                             test-id (assoc :test-id (str test-id "/" (if (keyword? id) (name id) id))))])))]))

(defn header-bar
  "GNOME HIG / Adwaita-style top header bar with balanced leading controls, centered
  title/subtitle (or custom `:center` widget such as `view-switcher`), and trailing
  actions. Uses a 3-track `[{:fr 1} :auto {:fr 1}]` canonical `:ui/grid` so the center
  slot stays genuinely centered regardless of leading/trailing button counts.

  props: {:keys [title subtitle leading center trailing design theme test-id style]}"
  [{:keys [title subtitle leading center trailing design theme test-id style]}]
  (let [p (theme/resolve-spec (or design :gnome) theme)
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))
        bar-style (merge {:background (:bg-subtle p)
                          :border {:width 1 :color (:border-subtle p)}
                          :padding (if (= :gnome (:design p)) [10 14] [8 12])}
                         style)
        lead-items (slot-nodes leading)
        trail-items (slot-nodes trailing)
        center-node (if (some? center)
                      center
                      [:ui/column {:gap 1 :align :center}
                       (when (some? title)
                         [:ui/text (cond-> {:key ::title
                                            :text (str title)
                                            :style (assoc (theme/text-style p :subheading)
                                                          :font-weight :bold
                                                          :text-align :center)}
                                     test-id (assoc :test-id (tid "title")))])
                       (when (some? subtitle)
                         [:ui/text (cond-> {:key ::subtitle
                                            :text (str subtitle)
                                            :style (assoc (theme/text-style p :caption)
                                                          :text-align :center)}
                                     test-id (assoc :test-id (tid "subtitle")))])])]
    [:ui/box (cond-> {:style bar-style}
               test-id (assoc :test-id test-id))
     [:ui/grid {:columns [{:fr 1} :auto {:fr 1}] :gap 12}
      (into [:ui/row {:key ::leading :grid/row 0 :grid/col 0 :gap 8 :align :center}]
            lead-items)
      [:ui/align {:key ::center :grid/row 0 :grid/col 1 :align :center}
       center-node]
      (into [:ui/row {:key ::trailing :grid/row 0 :grid/col 2 :gap 8 :align :center :justify :end}]
            trail-items)]]))

(defn action-row
  "Libadwaita `AdwActionRow`-style settings or detail row pairing title + optional
  subtitle on the left with a value label and/or trailing control on the right.

  props: {:keys [title subtitle leading value trailing design theme test-id style]}"
  [{:keys [title subtitle leading value trailing design theme test-id style]}]
  (let [p (theme/resolve-spec (or design :gnome) theme)
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))
        pad (if (= :gnome (:design p)) [12 16] [10 14])]
    [:ui/row (cond-> {:gap 12
                      :align :center
                      :style (merge {:padding pad} style)}
               test-id (assoc :test-id test-id))
     (when (some? leading) leading)
     [:ui/column {:key ::titles :gap 2}
      (when (some? title)
        [:ui/text (cond-> {:key ::title
                           :text (str title)
                           :style (assoc (theme/text-style p :body) :font-weight :semibold)}
                    test-id (assoc :test-id (tid "title")))])
      (when (some? subtitle)
        [:ui/text (cond-> {:key ::subtitle
                           :text (str subtitle)
                           :wrap? true
                           :style (theme/text-style p :caption)}
                    test-id (assoc :test-id (tid "subtitle")))])]
     (when (some? value)
       [:ui/text (cond-> {:key ::value
                          :text (str value)
                          :style (theme/text-style p :label)}
                   test-id (assoc :test-id (tid "value")))])
     (when (some? trailing) trailing)]))

(defn- collect-rows [xs]
  (persistent!
   (reduce (fn add [acc x]
             (cond
               (or (nil? x) (false? x) (true? x)) acc
               (or (t/node? x) (vector? x)) (conj! acc x)
               (seq? x) (reduce add acc x)
               :else (conj! acc x)))
           (transient [])
           xs)))

(defn preference-group
  "Libadwaita `AdwPreferencesGroup`-style boxed settings/detail list: optional group
  title, description and header trailing control above a rounded, bordered surface card
  of rows separated by portable 1px `:ui/box` hairlines.

  props: {:keys [title description subtitle trailing rows design theme test-id style]}"
  [{:keys [title description subtitle trailing rows design theme test-id style]}
   & child-rows]
  (let [p (theme/resolve-spec (or design :gnome) theme)
        desc (or description subtitle)
        header? (or (some? title) (some? desc) (some? trailing))
        all-rows (collect-rows (if (seq child-rows) child-rows rows))
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))
        list-style {:background (:bg-surface p)
                    :border {:width 1 :color (:border-subtle p)}
                    :radius (:md (:radii p theme/radii))}
        interleaved (reduce (fn [acc [i r]]
                              (cond-> acc
                                (pos? i) (conj [:ui/box {:key (str "hairline-" i)
                                                         :style {:height 1
                                                                 :background (:border-subtle p)}}
                                                [:ui/spacer]])
                                true (conj r)))
                            []
                            (map-indexed vector all-rows))]
    [:ui/column (cond-> {:gap 8}
                  style (assoc :style style)
                  test-id (assoc :test-id test-id))
     (when header?
       [:ui/row {:key ::header :gap 12 :align :center}
        [:ui/column {:key ::titles :gap 2}
         (when (some? title)
           [:ui/text (cond-> {:key ::title
                              :text (str title)
                              :style (theme/text-style p :subheading)}
                       test-id (assoc :test-id (tid "title")))])
         (when (some? desc)
           [:ui/text (cond-> {:key ::description
                              :text (str desc)
                              :wrap? true
                              :style (theme/text-style p :caption)}
                       test-id (assoc :test-id (tid "description")))])]
        (when (some? trailing) trailing)])
     (into [:ui/column (cond-> {:key ::list :gap 0 :style list-style}
                         test-id (assoc :test-id (tid "list")))]
           interleaved)]))

(defn locale-switcher
  "Portable neutral-script language selector (`:pills` button row or `:select` dropdown).

  props: {:keys [locales selected on-select mode design theme disabled? test-id style]
          :or {mode :pills}}"
  [{:keys [locales selected on-select mode design theme disabled? test-id style]
    :or {mode :pills}}]
  (let [p (theme/resolve-spec design theme)
        opts-v (vec (if (seq locales) locales i18n/default-locale-options))
        sel-norm (i18n/normalize-locale (or selected i18n/*locale*))
        eff-on-select (or on-select [:cloview/set-locale])]
    (if (= :select mode)
      [:ui/select (cond-> {:options (mapv (fn [opt]
                                            (let [loc-id (i18n/normalize-locale
                                                          (if (map? opt)
                                                            (or (:id opt) (:value opt))
                                                            opt))]
                                              {:value loc-id
                                               :label (str (or (when (map? opt) (:label opt))
                                                               (i18n/locale-label loc-id)))}))
                                          opts-v)
                           :value sel-norm
                           :on-select eff-on-select}
                    disabled? (assoc :disabled? true)
                    style (assoc :style style)
                    test-id (assoc :test-id test-id))]
      (into [:ui/row (cond-> {:gap 4 :align :center}
                       style (assoc :style style)
                       test-id (assoc :test-id test-id))]
            (for [opt opts-v]
              (let [loc-id (i18n/normalize-locale
                            (if (map? opt) (or (:id opt) (:value opt)) opt))
                    lbl (str (or (when (map? opt) (:label opt))
                                 (i18n/locale-label loc-id)))
                    active? (= loc-id sel-norm)]
                [:ui/button (cond-> {:key loc-id
                                     :label lbl
                                     :variant (if active? :primary :secondary)
                                     :design (:design p)
                                     :style {:padding [4 10]}
                                     :on-press (conj eff-on-select loc-id)}
                              (or disabled? (and (map? opt) (:disabled? opt)))
                              (assoc :disabled? true)
                              test-id (assoc :test-id (str test-id "/" (name loc-id))))]))))))

;; ---------------------------------------------------------------------------
;; Stage 4 agentic, streaming & review composites (airspace-safe, pure v1-tags)

(defn- id-segment [x]
  (cond
    (keyword? x) (if-some [ns-part (namespace x)]
                   (str ns-part "_" (name x))
                   (name x))
    (some? x) (str x)
    :else "item"))

(defn- action-spec->node [action key-kw default-variant fallback-tid]
  (cond
    (nil? action) nil
    (map? action)
    [:ui/button (cond-> {:key key-kw
                         :label (str (:label action "Action"))}
                  (or (:variant action) default-variant)
                  (assoc :variant (or (:variant action) default-variant))
                  (:disabled? action) (assoc :disabled? true)
                  (:on-press action) (assoc :on-press (:on-press action))
                  (:style action) (assoc :style (:style action))
                  (or (:test-id action) fallback-tid)
                  (assoc :test-id (or (:test-id action) fallback-tid)))]
    :else action))

(defn- step-status-meta [status]
  (case (or status :pending)
    :done              {:marker "[DONE]"  :tone :success :weight :normal   :color-key :text-secondary}
    :in-progress       {:marker "[RUN]"   :tone :accent  :weight :semibold :color-key :text-primary}
    :awaiting-approval {:marker "[WAIT]"  :tone :warning :weight :semibold :color-key :text-primary}
    :paused            {:marker "[PAUSE]" :tone :warning :weight :normal   :color-key :text-primary}
    :pending           {:marker "[ ]"     :tone :neutral :weight :normal   :color-key :text-secondary}
    :failed            {:marker "[FAIL]"  :tone :danger  :weight :semibold :color-key :text-primary}
    :skipped           {:marker "[SKIP]"  :tone :neutral :weight :normal   :color-key :text-muted}
    {:marker (str "[" (text/ascii-upper (id-segment status)) "]")
     :tone :neutral
     :weight :normal
     :color-key :text-secondary}))

(defn task-steps
  "Collapsible multi-state workflow progress card for analytical pipelines and agent runs.
  Uses explicit non-color-only ASCII status badges (`[DONE]`, `[RUN]`, `[WAIT]`,
  `[PAUSE]`, `[ ]`, `[FAIL]`, `[SKIP]`) and `:shadow :none` for dense desktop performance.

  props: {:keys [summary expanded? steps selected-step-id on-select-step
                 on-toggle-expand trailing-action design theme test-id style]
          :or {expanded? true}}"
  [{:keys [summary expanded? steps selected-step-id on-select-step on-toggle-expand
           trailing-action design theme locale test-id style]
    :or {expanded? true}}]
  (let [p (theme/resolve-spec design theme)
        loc (or locale i18n/*locale*)
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))
        steps-v (vec steps)
        total (count steps-v)
        done-n (count (filter #(= :done (:status %)) steps-v))
        all-done? (and (pos? total) (= done-n total))
        card-base {:background (:bg-surface p)
                   :border {:width 1 :color (:border-subtle p)}
                   :radius (:md (:radii p theme/radii))
                   :padding 12}
        trailing-node (action-spec->node trailing-action ::trailing :secondary (tid "trailing"))]
    [:ui/column (cond-> {:gap 10
                         :style (merge card-base style)}
                  test-id (assoc :test-id test-id))
     [:ui/row {:key ::header :gap 8 :align :center}
      (when (some? summary)
        [:ui/text (cond-> {:key ::summary
                           :text (str summary)
                           :style (theme/text-style p :subheading)}
                    test-id (assoc :test-id (tid "summary")))])
      [badge (cond-> {:key ::progress
                      :text (i18n/ui-text loc :task-steps/progress {:done done-n :total total})
                      :tone (if all-done? :success :neutral)
                      :design (:design p)
                      :theme p}
               test-id (assoc :test-id (tid "progress")))]
      [:ui/spacer {:key ::spacer}]
      (when (some? trailing-node) trailing-node)
      (when on-toggle-expand
        [:ui/button (cond-> {:key ::toggle
                             :label (i18n/ui-text loc (if expanded? :task-steps/hide :task-steps/show))
                             :variant :subtle
                             :on-press (conj on-toggle-expand (not (boolean expanded?)))}
                      test-id (assoc :test-id (tid "toggle")))])]
     (when (and expanded? (seq steps-v))
       (into [:ui/column (cond-> {:key ::steps
                                  :gap 4}
                           test-id (assoc :test-id (tid "steps")))]
             (map-indexed
              (fn [idx {:keys [id title subtitle status duration-text]}]
                (let [step-id (if (some? id) id idx)
                      sid (id-segment step-id)
                      selected? (and (some? selected-step-id) (= step-id selected-step-id))
                      {:keys [marker tone weight color-key]} (step-status-meta status)
                      title-str (str (or title sid))
                      title-color (get p color-key (:text-primary p))
                      row-style (if selected?
                                  {:background (:accent-bg p)
                                   :border {:width 1 :color (:accent-border p)}
                                   :radius (:sm (:radii p theme/radii))
                                   :padding [6 8]}
                                  {:background (:bg-subtle p)
                                   :border {:width 1 :color "transparent"}
                                   :radius (:sm (:radii p theme/radii))
                                   :padding [6 8]})]
                  [:ui/row {:key step-id
                            :gap 8
                            :align :center
                            :style row-style}
                   [badge (cond-> {:key ::status
                                   :text marker
                                   :tone tone
                                   :design (:design p)
                                   :theme p}
                            test-id (assoc :test-id (str (tid sid) "/status")))]
                   (if on-select-step
                     [:ui/button (cond-> {:key ::select
                                          :grow 1
                                          :label (str (when selected? "> ")
                                                      title-str
                                                      (when (some? subtitle)
                                                        (str " - " subtitle)))
                                          :on-press (conj on-select-step step-id)
                                          :style {:background "transparent"
                                                  :border {:width 1 :color "transparent"}
                                                  :color title-color
                                                  :font-weight weight
                                                  :font-size 13
                                                  :text-align :start
                                                  :padding [2 4]}}
                                   test-id (assoc :test-id (tid sid)))]
                     [:ui/column (cond-> {:key ::titles :grow 1 :gap 2}
                                   test-id (assoc :test-id (tid sid)))
                      [:ui/text {:key ::title
                                 :text (str (when selected? "> ") title-str)
                                 :style {:color title-color
                                         :font-weight weight
                                         :font-size 13}}]
                      (when (some? subtitle)
                        [:ui/text {:key ::subtitle
                                   :text (str subtitle)
                                   :wrap? true
                                   :style (theme/text-style p :caption)}])])
                   (when (some? duration-text)
                     [:ui/text (cond-> {:key ::duration
                                        :text (str duration-text)
                                        :style (theme/text-style p :caption)}
                                 test-id (assoc :test-id (str (tid sid) "/duration")))])]))
              steps-v)))]))

(defn approval-banner
  "Airspace-safe inline Human-in-the-Loop confirmation card (never mounts `:ui/modal`, so
  it renders cleanly beside or above `:ui/webview`, `:ui/markdown-view`, and
  `:ui/stream-view` on WPF without Win32 HWND airspace occlusion).

  props: {:keys [gate-id kind title description details approve-label reject-label
                 on-approve on-reject extra-action tone design theme test-id style]
          :or {tone :warning approve-label \"Approve\" reject-label \"Reject\"}}"
  [{:keys [gate-id kind title description details approve-label reject-label
           on-approve on-reject extra-action tone design theme locale test-id style]
    :or {tone :warning}}]
  (let [p (theme/resolve-spec design theme)
        loc (or locale i18n/*locale*)
        eff-approve-label (or approve-label (i18n/ui-text loc :approval-banner/approve))
        eff-reject-label (or reject-label (i18n/ui-text loc :approval-banner/reject))
        {:keys [fg bg border]} (theme/tone-tokens p tone)
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))
        gate-badge-text (if (some? kind)
                          (str "[GATE: " (text/ascii-upper (id-segment kind)) "]")
                          (i18n/ui-text loc :approval-banner/required))
        base-style {:background bg
                    :border {:width 1 :color border}
                    :radius (:md (:radii p theme/radii))
                    :padding 14}
        extra-node (action-spec->node extra-action ::extra :secondary (tid "extra"))]
    [:ui/column (cond-> {:gap 10
                         :style (merge base-style style)}
                  test-id (assoc :test-id test-id))
     [:ui/row {:key ::header :gap 8 :align :center}
      [badge (cond-> {:key ::gate-badge
                      :text gate-badge-text
                      :tone tone
                      :design (:design p)
                      :theme p}
               test-id (assoc :test-id (tid "badge")))]
      (when (some? title)
        [:ui/text (cond-> {:key ::title
                           :text (str title)
                           :style (assoc (theme/text-style p :subheading) :color fg)}
                    test-id (assoc :test-id (tid "title")))])]
     (when (some? description)
       [:ui/text (cond-> {:key ::description
                          :text (str description)
                          :wrap? true
                          :style (theme/text-style p :body)}
                   test-id (assoc :test-id (tid "description")))])
     (when (seq details)
       (into [:ui/column (cond-> {:key ::details
                                  :gap 4
                                  :style {:background (:bg-surface p)
                                          :border {:width 1 :color (:border-subtle p)}
                                          :radius (:sm (:radii p theme/radii))
                                          :padding [8 10]}}
                           test-id (assoc :test-id (tid "details")))]
             (map-indexed
              (fn [i {:keys [label value]}]
                [:ui/row {:key i :gap 8 :align :center}
                 [:ui/text {:key ::k
                            :text (str label ":")
                            :style (theme/text-style p :label)}]
                 [:ui/text {:key ::v
                            :text (str value)
                            :wrap? true
                            :style {:color (:text-primary p)
                                    :font-family "Consolas"
                                    :font-size 12}}]])
              details)))
     [:ui/row {:key ::actions :gap 8 :align :center :justify :end}
      (when (some? extra-node) extra-node)
      [:ui/button (cond-> {:key ::reject
                           :label (str eff-reject-label)
                           :variant :danger}
                    on-reject (assoc :on-press (conj on-reject gate-id))
                    (nil? on-reject) (assoc :disabled? true)
                    test-id (assoc :test-id (tid "reject")))]
      [:ui/button (cond-> {:key ::approve
                           :label (str eff-approve-label)
                           :variant :primary}
                    on-approve (assoc :on-press (conj on-approve gate-id))
                    (nil? on-approve) (assoc :disabled? true)
                    test-id (assoc :test-id (tid "approve")))]]]))

(defn- classify-diff-line [entry]
  (if (map? entry)
    {:kind (or (:kind entry) :ctx)
     :text (str (:text entry ""))}
    (let [s (str (or entry ""))]
      (cond
        (or (str/starts-with? s "+++") (str/starts-with? s "---"))
        {:kind :meta :text s}

        (str/starts-with? s "+")
        {:kind :add :text s}

        (str/starts-with? s "-")
        {:kind :del :text s}

        (str/starts-with? s "@@")
        {:kind :hunk :text s}

        :else
        {:kind :ctx :text s}))))

(defn diff-preview
  "Monospaced unified diff card showing optional `:path` header, `+A -D` change summary,
  and line-by-line `+` / `-` / `@@` / context styling (wrapped in `:ui/scroll` when
  `:max-height` is set).

  props: {:keys [path diff lines max-height design theme test-id style]}"
  [{:keys [path diff lines max-height design theme locale test-id style]}]
  (let [p (theme/resolve-spec design theme)
        loc (or locale i18n/*locale*)
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))
        raw-lines (cond
                    (some? lines) (vec lines)
                    (string? diff) (if (empty? diff) [] (str/split-lines diff))
                    :else [])
        parsed (mapv classify-diff-line raw-lines)
        adds (count (filter #(= :add (:kind %)) parsed))
        dels (count (filter #(= :del (:kind %)) parsed))
        base-style {:background (:bg-surface p)
                    :border {:width 1 :color (:border-subtle p)}
                    :radius (:md (:radii p theme/radii))
                    :padding 0}
        lines-col
        (into [:ui/column (cond-> {:key ::lines
                                   :gap 0
                                   :style {:padding [6 0]}}
                            test-id (assoc :test-id (tid "lines")))]
              (if (seq parsed)
                (map-indexed
                 (fn [idx {:keys [kind text]}]
                   (let [row-bg (case kind
                                  :add (:success-bg p)
                                  :del (:danger-bg p)
                                  :hunk (:accent-bg p)
                                  :meta (:bg-subtle p)
                                  "transparent")
                         fg (case kind
                              :add (:success p)
                              :del (:danger p)
                              :hunk (:accent p)
                              :meta (:text-muted p)
                              (:text-primary p))]
                     [:ui/box {:key idx
                               :style {:background row-bg
                                       :padding [2 10]}}
                      [:ui/text {:text (if (empty? text) " " text)
                                 :style {:color fg
                                         :font-family "Consolas"
                                         :font-size 12}}]]))
                 parsed)
                [[:ui/box {:key ::empty :style {:padding [6 10]}}
                  [:ui/text {:text (i18n/ui-text loc :diff-preview/empty)
                             :style (theme/text-style p :caption)}]]]))]
    [:ui/column (cond-> {:gap 0
                         :style (merge base-style style)}
                  test-id (assoc :test-id test-id))
     (when (or (some? path) (pos? adds) (pos? dels))
       [:ui/row {:key ::header
                 :gap 8
                 :align :center
                 :style {:background (:bg-subtle p)
                         :padding [8 10]}}
        (when (some? path)
          [:ui/text (cond-> {:key ::path
                             :text (str path)
                             :style {:color (:text-primary p)
                                     :font-family "Consolas"
                                     :font-size 12
                                     :font-weight :semibold}}
                      test-id (assoc :test-id (tid "path")))])
        [:ui/spacer {:key ::spacer}]
        [badge (cond-> {:key ::stats
                        :text (str "+" adds " -" dels)
                        :tone (cond
                                (and (pos? adds) (zero? dels)) :success
                                (and (zero? adds) (pos? dels)) :danger
                                :else :neutral)
                        :design (:design p)
                        :theme p}
                 test-id (assoc :test-id (tid "stats")))]])
     (if (and (number? max-height) (pos? max-height))
       [:ui/scroll (cond-> {:key ::scroll
                            :direction :vertical
                            :style {:height max-height
                                    :max-height max-height}}
                     test-id (assoc :test-id (tid "scroll")))
        lines-col]
       lines-col)]))

(defn collapsible-drawer
  "Compact header bar toggling visibility of `children` when `expanded?` is true.

  props: {:keys [title subtitle expanded? toggle-label on-toggle trailing
                 design theme test-id style]
          :or {expanded? false}} & children"
  [{:keys [title subtitle expanded? toggle-label on-toggle trailing design theme locale test-id style]
    :or {expanded? false}}
   & children]
  (let [p (theme/resolve-spec design theme)
        loc (or locale i18n/*locale*)
        tid (fn [suffix] (when test-id (str test-id "/" suffix)))
        open? (boolean expanded?)
        btn-label (str (or toggle-label
                           (i18n/ui-text loc (if open? :collapsible-drawer/hide :collapsible-drawer/show))))
        base-style {:background (:bg-surface p)
                    :border {:width 1 :color (:border-subtle p)}
                    :radius (:md (:radii p theme/radii))
                    :padding 0}
        body-items (collect-rows children)]
    [:ui/column (cond-> {:gap 0
                         :style (merge base-style style)}
                  test-id (assoc :test-id test-id))
     [:ui/row {:key ::header
               :gap 8
               :align :center
               :style {:background (:bg-subtle p)
                       :padding [8 12]}}
      [:ui/button (cond-> {:key ::toggle
                           :label btn-label
                           :variant :subtle}
                    on-toggle (assoc :on-press (conj on-toggle (not open?)))
                    (nil? on-toggle) (assoc :disabled? true)
                    test-id (assoc :test-id (tid "toggle")))]
      [:ui/column {:key ::titles :gap 1}
       (when (some? title)
         [:ui/text (cond-> {:key ::title
                            :text (str title)
                            :style (theme/text-style p :subheading)}
                     test-id (assoc :test-id (tid "title")))])
       (when (some? subtitle)
         [:ui/text (cond-> {:key ::subtitle
                            :text (str subtitle)
                            :style (theme/text-style p :caption)}
                     test-id (assoc :test-id (tid "subtitle")))])]
      [:ui/spacer {:key ::spacer}]
      (when (some? trailing) trailing)]
     (when (and open? (seq body-items))
       [:ui/box {:key ::hairline
                 :style {:height 1 :background (:border-subtle p)}}
        [:ui/spacer]])
     (when (and open? (seq body-items))
       (into [:ui/column (cond-> {:key ::body
                                  :gap 8
                                  :style {:padding 12}}
                           test-id (assoc :test-id (tid "body")))]
             body-items))]))

;; ---------------------------------------------------------------------------
;; Keyword registration (optional)

(defn register!
  "Register :cloview/* composite tags (:cloview/chip-group, :cloview/month-grid,
  :cloview/card, :cloview/badge, :cloview/stat-card, :cloview/section-header,
  :cloview/callout, :cloview/header-bar, :cloview/view-switcher,
  :cloview/preference-group, :cloview/action-row, :cloview/locale-switcher,
  :cloview/task-steps, :cloview/approval-banner, :cloview/diff-preview,
  :cloview/collapsible-drawer)."
  []
  (t/reg-component! :cloview/chip-group (fn [props _children] (chip-group props)))
  (t/reg-component! :cloview/month-grid (fn [props _children] (month-grid props)))
  (t/reg-component! :cloview/card (fn [props children] (apply card props children)))
  (t/reg-component! :cloview/badge (fn [props _children] (badge props)))
  (t/reg-component! :cloview/stat-card (fn [props _children] (stat-card props)))
  (t/reg-component! :cloview/section-header (fn [props _children] (section-header props)))
  (t/reg-component! :cloview/callout (fn [props children] (apply callout props children)))
  (t/reg-component! :cloview/header-bar (fn [props _children] (header-bar props)))
  (t/reg-component! :cloview/view-switcher (fn [props _children] (view-switcher props)))
  (t/reg-component! :cloview/preference-group (fn [props children] (apply preference-group props children)))
  (t/reg-component! :cloview/action-row (fn [props _children] (action-row props)))
  (t/reg-component! :cloview/locale-switcher (fn [props _children] (locale-switcher props)))
  (t/reg-component! :cloview/task-steps (fn [props _children] (task-steps props)))
  (t/reg-component! :cloview/approval-banner (fn [props _children] (approval-banner props)))
  (t/reg-component! :cloview/diff-preview (fn [props _children] (diff-preview props)))
  (t/reg-component! :cloview/collapsible-drawer (fn [props children] (apply collapsible-drawer props children)))
  :registered)
