;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.plot
  "Pure coordinate mapping, item hit-testing, axis value formatting and range brushing for
  interactive native and Mode B plots (:ui/interactive-plot, cloview.bridge.plot,
  cloview.bridge.plot-r).

  Coordmap shape (produced by modules/bridge/backends/r/backend.R or built in Clojure):
    {:width  640
     :height 360
     :panels [{:panel  1
               :bbox   {:left 36.5 :right 632.0 :top 8.0 :bottom 333.4}  ; logical px
               :domain {:x [0.4 4.6] :y [-11.0 231.0]}                   ; data units
               :axes   {:x {:kind \"discrete\"|\"date\"|\"datetime\"|\"continuous\"
                            :ticks [{:pos 1 :label \"Q1\"} ...]}
                        :y {:kind \"continuous\" :ticks [...]}}
               :items  [{:index 1 :kind \"bar\" :x 1 :y 120
                         :xmin 0.66 :xmax 1.34 :ymin 0 :ymax 120
                         :bbox {:left ... :right ... :top ... :bottom ...}
                         :label \"Q1\"}
                        {:index 1 :kind \"point\" :x 20727 :y 71.2
                         :px 84.6 :py 22.8 :label \"2026-10-01\"}]}]}

  100% pure .cljc (no reader conditionals, no host interop, no `(str double)`): produces
  identical results across Clojure/JVM, ClojureCLR and ClojureDart.")

;; ---------------------------------------------------------------------------
;; Portable scalar arithmetic & deterministic number/date formatting

(defn- abs-d [x]
  (let [d (double x)]
    (if (neg? d) (- d) d)))

(defn- round-long
  "Round half away from zero to a long without host Math interop."
  [x]
  (let [d (double x)]
    (if (neg? d)
      (- (long (+ (- d) 0.5)))
      (long (+ d 0.5)))))

(defn- floor-div
  "Floored integer division for positive divisor `b` (exact for negative dividends)."
  [a b]
  (let [a (long a)
        b (long b)
        r (mod a b)]
    (quot (- a r) b)))

(defn clamp
  "Clamp `v` into `[lo hi]` (ordering `lo` and `hi` automatically)."
  [v lo hi]
  (let [d (double v)
        a (double lo)
        b (double hi)
        mn (if (<= a b) a b)
        mx (if (<= a b) b a)]
    (cond
      (< d mn) mn
      (> d mx) mx
      :else d)))

(defn- pad-zeros [n width]
  (let [s (str n)
        missing (- (long width) (count s))]
    (if (pos? missing)
      (str (apply str (repeat missing "0")) s)
      s)))

(defn- trim-trailing-zeros [s]
  (loop [end (count s)]
    (if (and (pos? end) (= "0" (subs s (dec end) end)))
      (recur (dec end))
      (subs s 0 end))))

(defn format-fixed
  "Format number `v` rounded to `decimals` (0..4) fractional places via pure integer
  arithmetic, trimming trailing fractional zeros and avoiding `-0` and host `(str double)`
  differences."
  [v decimals]
  (let [dec-n (long (clamp decimals 0 4))
        scale (case dec-n 0 1, 1 10, 2 100, 3 1000, 10000)
        scaled (round-long (* (double v) (double scale)))]
    (if (zero? scaled)
      "0"
      (let [neg? (neg? scaled)
            mag (if neg? (- scaled) scaled)
            sign (if neg? "-" "")]
        (if (zero? dec-n)
          (str sign mag)
          (let [whole (quot mag scale)
                frac (rem mag scale)
                frac-str (trim-trailing-zeros (pad-zeros frac dec-n))]
            (if (seq frac-str)
              (str sign whole "." frac-str)
              (str sign whole))))))))

(defn days->iso-date
  "Convert integer epoch days since 1970-01-01 (R `Date` numeric representation) into
  `\"YYYY-MM-DD\"` using Howard Hinnant's civil-from-days algorithm."
  [days]
  (let [z (+ (long days) 719468)
        era (floor-div z 146097)
        doe (- z (* era 146097))
        yoe (quot (- (+ doe (- (quot doe 1460)) (quot doe 36524))
                     (quot doe 146096))
                  365)
        y (+ yoe (* era 400))
        doy (- doe (- (+ (* 365 yoe) (quot yoe 4)) (quot yoe 100)))
        mp (quot (+ (* 5 doy) 2) 153)
        d (inc (- doy (quot (+ (* 153 mp) 2) 5)))
        m (+ mp (if (< mp 10) 3 -9))
        year (+ y (if (<= m 2) 1 0))
        year-str (if (neg? year)
                   (str "-" (pad-zeros (- year) 4))
                   (pad-zeros year 4))]
    (str year-str "-" (pad-zeros m 2) "-" (pad-zeros d 2))))

(def ^:private digit-map
  {"0" 0 "1" 1 "2" 2 "3" 3 "4" 4 "5" 5 "6" 6 "7" 7 "8" 8 "9" 9})

(defn- parse-uint [s]
  (when (and (string? s) (pos? (count s)))
    (reduce (fn [acc i]
              (if-some [d (get digit-map (subs s i (inc i)))]
                (+ (* 10 acc) d)
                (reduced nil)))
            0
            (range (count s)))))

(defn iso-date->days
  "Convert `\"YYYY-MM-DD\"` into integer days since 1970-01-01 (Howard Hinnant's
  days-from-civil), or nil when malformed."
  [s]
  (when (and (string? s) (= 10 (count s))
             (= "-" (subs s 4 5)) (= "-" (subs s 7 8)))
    (let [y0 (parse-uint (subs s 0 4))
          m (parse-uint (subs s 5 7))
          d (parse-uint (subs s 8 10))]
      (when (and y0 m d (<= 1 m 12) (<= 1 d 31))
        (let [y (- y0 (if (<= m 2) 1 0))
              era (floor-div y 400)
              yoe (- y (* era 400))
              mp (+ m (if (> m 2) -3 9))
              doy (+ (quot (+ (* 153 mp) 2) 5) (dec d))
              doe (+ (* yoe 365) (quot yoe 4) (- (quot yoe 100)) doy)]
          (- (+ (* era 146097) doe) 719468))))))

(defn secs->iso-datetime
  "Convert integer epoch seconds since 1970-01-01T00:00:00Z into `\"YYYY-MM-DD HH:MM\"`."
  [secs]
  (let [s (long secs)
        days (floor-div s 86400)
        rem-s (- s (* days 86400))
        hh (quot rem-s 3600)
        mm (quot (rem rem-s 3600) 60)]
    (str (days->iso-date days) " " (pad-zeros hh 2) ":" (pad-zeros mm 2))))

;; ---------------------------------------------------------------------------
;; Axis & item normalization helpers

(defn axis-kind
  "Normalized axis kind keyword (`:discrete`, `:date`, `:datetime`, `:continuous`)."
  [axis-spec]
  (let [k (:kind axis-spec)]
    (case (if (keyword? k) (name k) (str k))
      "discrete" :discrete
      "date" :date
      "datetime" :datetime
      :continuous)))

(defn item-kind
  "Normalized item kind keyword (`:bar`, `:point`)."
  [item]
  (let [k (:kind item)]
    (case (if (keyword? k) (name k) (str k))
      ("bar" "rect") :bar
      :point)))

(defn- infer-span [axis-spec domain-range]
  (cond
    (and (sequential? domain-range) (= 2 (count domain-range)))
    (abs-d (- (double (second domain-range)) (double (first domain-range))))

    (and (sequential? (:domain axis-spec)) (= 2 (count (:domain axis-spec))))
    (abs-d (- (double (second (:domain axis-spec))) (double (first (:domain axis-spec)))))

    (>= (count (:ticks axis-spec)) 2)
    (let [ps (keep :pos (:ticks axis-spec))]
      (if (>= (count ps) 2)
        (abs-d (- (double (reduce max ps)) (double (reduce min ps))))
        10.0))

    :else 10.0))

(defn format-axis-value
  "Format numeric data value `v` according to `axis-spec` (`{:kind :ticks :domain}`) and
  optional `[d0 d1]` domain range:
    - `:discrete`   snaps `v` to the nearest discrete tick `:pos` (within 0.55 units, or
                    nearest tick when present) and returns its `:label`;
    - `:date`       converts epoch day count to `\"YYYY-MM-DD\"`;
    - `:datetime`   converts epoch seconds to `\"YYYY-MM-DD HH:MM\"`;
    - `:continuous` adaptive fixed-point integer formatting (`>= 100` -> 0 decimals,
                    `>= 10` -> 1 decimal, `>= 1` -> 2 decimals, else 3 decimals)."
  ([axis-spec v] (format-axis-value axis-spec v nil))
  ([axis-spec v domain-range]
   (let [d (double v)]
     (case (axis-kind axis-spec)
       :discrete
       (let [ticks (:ticks axis-spec)]
         (if (seq ticks)
           (let [best (reduce (fn [acc tk]
                                (let [dist (abs-d (- (double (:pos tk)) d))]
                                  (if (< dist (:dist acc))
                                    {:tk tk :dist dist}
                                    acc)))
                              {:tk (first ticks)
                               :dist (abs-d (- (double (:pos (first ticks))) d))}
                              (rest ticks))]
             (if (<= (:dist best) 0.55)
               (str (:label (:tk best)))
               (str (:label (:tk best)))))
           (format-fixed d 0)))

       :date
       (days->iso-date (round-long d))

       :datetime
       (secs->iso-datetime (round-long d))

       ;; :continuous
       (let [span (infer-span axis-spec domain-range)
             decimals (cond
                        (>= span 100.0) 0
                        (>= span 10.0) 1
                        (>= span 1.0) 2
                        :else 3)]
         (format-fixed d decimals))))))

;; ---------------------------------------------------------------------------
;; Panel lookup & affine coordinate transforms

(defn point-in-bbox?
  "True when `[px py]` lies within `{:keys [left right top bottom]}` (inclusive)."
  [{:keys [left right top bottom] :as bbox} px py]
  (and (map? bbox)
       (number? left) (number? right) (number? top) (number? bottom)
       (<= (double left) (double px) (double right))
       (<= (double top) (double py) (double bottom))))

(defn- bbox-dist-sq [{:keys [left right top bottom]} px py]
  (let [x (double px)
        y (double py)
        cx (clamp x left right)
        cy (clamp y top bottom)
        dx (- x cx)
        dy (- y cy)]
    (+ (* dx dx) (* dy dy))))

(defn find-panel
  "Find the panel in `coordmap` whose `:bbox` contains logical pixel `[px py]`. When
  `clamp?` is true and `[px py]` lies outside all panels, returns the nearest panel."
  ([coordmap px py] (find-panel coordmap px py false))
  ([coordmap px py clamp?]
   (let [panels (:panels coordmap)]
     (when (seq panels)
       (or (some (fn [p] (when (point-in-bbox? (:bbox p) px py) p)) panels)
           (when clamp?
             (first (sort-by #(bbox-dist-sq (:bbox %) px py) panels))))))))

(defn data->px
  "Map data coordinates `[dx dy]` to logical pixel coordinates `[px py]` within `panel`."
  ([panel [dx dy]] (data->px panel dx dy))
  ([panel dx dy]
   (let [{:keys [left right top bottom]} (:bbox panel)
         [x0 x1] (get-in panel [:domain :x])
         [y0 y1] (get-in panel [:domain :y])
         left (double left) right (double right)
         top (double top) bottom (double bottom)
         x0 (double x0) x1 (double x1)
         y0 (double y0) y1 (double y1)
         x-span (- x1 x0)
         y-span (- y1 y0)
         px (if (zero? x-span) left (+ left (* (/ (- (double dx) x0) x-span) (- right left))))
         py (if (zero? y-span) bottom (- bottom (* (/ (- (double dy) y0) y-span) (- bottom top))))]
     [px py])))

(defn px->data
  "Map logical pixel coordinates `[px py]` to data coordinates `[dx dy]` within `panel`."
  ([panel [px py]] (px->data panel px py))
  ([panel px py]
   (let [{:keys [left right top bottom]} (:bbox panel)
         [x0 x1] (get-in panel [:domain :x])
         [y0 y1] (get-in panel [:domain :y])
         left (double left) right (double right)
         top (double top) bottom (double bottom)
         x0 (double x0) x1 (double x1)
         y0 (double y0) y1 (double y1)
         w (- right left)
         h (- bottom top)
         dx (if (zero? w) x0 (+ x0 (* (/ (- (double px) left) w) (- x1 x0))))
         dy (if (zero? h) y0 (+ y0 (* (/ (- bottom (double py)) h) (- y1 y0))))]
     [dx dy])))

;; ---------------------------------------------------------------------------
;; Item geometry, hit-testing & hover

(defn item-pixel-bbox
  "Return `{:left :right :top :bottom}` in logical pixels for a `:bar` item (using its
  precomputed `:bbox` or deriving it from `:xmin/:xmax/:ymin/:ymax` via `data->px`)."
  [panel item]
  (if (map? (:bbox item))
    (:bbox item)
    (let [[px0 py0] (data->px panel (:xmin item (:x item 0.0)) (:ymin item 0.0))
          [px1 py1] (data->px panel (:xmax item (:x item 0.0)) (:ymax item (:y item 0.0)))]
      {:left (min px0 px1) :right (max px0 px1)
       :top (min py0 py1) :bottom (max py0 py1)})))

(defn item-pixel-point
  "Return `[px py]` in logical pixels for a `:point` item (using precomputed `:px`/`:py`
  or deriving from `:x`/`:y` via `data->px`)."
  [panel item]
  (if (and (number? (:px item)) (number? (:py item)))
    [(double (:px item)) (double (:py item))]
    (data->px panel (:x item 0.0) (:y item 0.0))))

(defn pick-item
  "Hit-test `[px py]` against `target` (a `coordmap` or a single `panel`). Checks `:bar`
  items whose pixel `:bbox` contains `[px py]` first, then the nearest `:point` item
  within `hit-radius` (default 10.0 logical px). Returns
  `{:panel :item :x :y :x-label :y-label}` or nil."
  ([target px py] (pick-item target px py 10.0))
  ([target px py hit-radius]
   (when-some [panel (if (contains? target :panels)
                       (find-panel target px py true)
                       target)]
     (let [items (:items panel)
           x-axis (get-in panel [:axes :x])
           y-axis (get-in panel [:axes :y])
           x-dom (get-in panel [:domain :x])
           y-dom (get-in panel [:domain :y])
           r (double (or hit-radius 10.0))
           r-sq (* r r)
           bar-hit (some (fn [it]
                           (when (and (= :bar (item-kind it))
                                      (point-in-bbox? (item-pixel-bbox panel it) px py))
                             it))
                         items)
           pt-hit (when-not bar-hit
                    (:it
                     (reduce (fn [best it]
                               (if (= :point (item-kind it))
                                 (let [[ix iy] (item-pixel-point panel it)
                                       dx (- (double px) ix)
                                       dy (- (double py) iy)
                                       d2 (+ (* dx dx) (* dy dy))]
                                   (if (and (<= d2 r-sq) (or (nil? best) (< d2 (:d2 best))))
                                     {:it it :d2 d2}
                                     best))
                                 best))
                             nil
                             items)))
           hit (or bar-hit pt-hit)]
       (when hit
         {:panel (:panel panel)
          :item hit
          :x (:x hit)
          :y (:y hit)
          :x-label (format-axis-value x-axis (:x hit) x-dom)
          :y-label (format-axis-value y-axis (:y hit) y-dom)})))))

(defn hover-info
  "Compute live crosshair and optional snapped item hit at `[px py]`, or nil when `[px py]`
  is outside every panel."
  ([coordmap px py] (hover-info coordmap px py 10.0))
  ([coordmap px py hit-radius]
   (when-some [panel (find-panel coordmap px py false)]
     (let [[dx dy] (px->data panel px py)
           x-axis (get-in panel [:axes :x])
           y-axis (get-in panel [:axes :y])
           x-dom (get-in panel [:domain :x])
           y-dom (get-in panel [:domain :y])
           hit (pick-item panel px py hit-radius)]
       {:panel (:panel panel)
        :panel-bbox (:bbox panel)
        :px (double px)
        :py (double py)
        :x dx
        :y dy
        :x-label (format-axis-value x-axis dx x-dom)
        :y-label (format-axis-value y-axis dy y-dom)
        :hit hit}))))

;; ---------------------------------------------------------------------------
;; Range brushing & persisted selection reconstruction

(defn- normalize-brush-mode [mode]
  (case (or mode :x)
    (:x :y :xy :none) (or mode :x)
    :x))

(defn- item-matches-range? [mode item x-min x-max y-min y-max]
  (let [x-check? (contains? #{:x :xy} mode)
        y-check? (contains? #{:y :xy} mode)]
    (if (= :bar (item-kind item))
      (let [ix0 (double (:xmin item (:x item 0.0)))
            ix1 (double (:xmax item (:x item 0.0)))
            b-xmin (min ix0 ix1)
            b-xmax (max ix0 ix1)
            iy0 (double (:ymin item 0.0))
            iy1 (double (:ymax item (:y item 0.0)))
            b-ymin (min iy0 iy1)
            b-ymax (max iy0 iy1)]
        (and (or (not x-check?) (and (<= b-xmin x-max) (>= b-xmax x-min)))
             (or (not y-check?) (and (<= b-ymin y-max) (>= b-ymax y-min)))))
      (let [ix (double (:x item 0.0))
            iy (double (:y item 0.0))]
        (and (or (not x-check?) (<= x-min ix x-max))
             (or (not y-check?) (<= y-min iy y-max)))))))

(defn- distinct-ordered [xs]
  (persistent!
   (:out
    (reduce (fn [{:keys [seen out] :as acc} x]
              (if (or (nil? x) (contains? seen x))
                acc
                {:seen (conj seen x) :out (conj! out x)}))
            {:seen #{} :out (transient [])}
            xs))))

(defn- build-brush-result [panel mode rect [x-min x-max] [y-min y-max]]
  (let [x-axis (get-in panel [:axes :x])
        y-axis (get-in panel [:axes :y])
        x-dom (get-in panel [:domain :x])
        y-dom (get-in panel [:domain :y])
        x-discrete? (= :discrete (axis-kind x-axis))
        matched (into []
                      (filter #(item-matches-range? mode % x-min x-max y-min y-max))
                      (:items panel))
        x-labels (cond
                   (and x-discrete? (seq matched))
                   (distinct-ordered (keep :label matched))

                   x-discrete?
                   (distinct-ordered
                    (keep (fn [{:keys [pos label]}]
                            (when (and (number? pos) (<= x-min (double pos) x-max))
                              label))
                          (:ticks x-axis)))

                   (seq matched)
                   (distinct-ordered (keep :label matched))

                   :else [])
        x-min-label (if (and x-discrete? (seq x-labels) (contains? #{:x :xy} mode))
                      (str (first x-labels))
                      (format-axis-value x-axis x-min x-dom))
        x-max-label (if (and x-discrete? (seq x-labels) (contains? #{:x :xy} mode))
                      (str (last x-labels))
                      (format-axis-value x-axis x-max x-dom))
        y-min-label (format-axis-value y-axis y-min y-dom)
        y-max-label (format-axis-value y-axis y-max y-dom)
        n (count matched)
        ys (keep :y matched)
        y-sum (cond
                (empty? ys) 0
                (every? integer? ys) (reduce + 0 ys)
                :else (reduce + 0.0 (map double ys)))
        range-text (case mode
                     :x (if (= x-min-label x-max-label)
                          x-min-label
                          (str x-min-label " .. " x-max-label))
                     :y (if (= y-min-label y-max-label)
                          (str "Y: " y-min-label)
                          (str "Y: " y-min-label " .. " y-max-label))
                     :xy (str x-min-label " .. " x-max-label
                              ", Y " y-min-label " .. " y-max-label))
        summary-label (if (pos? n)
                        (let [all-bars? (every? #(= :bar (item-kind %)) matched)
                              all-pts? (every? #(= :point (item-kind %)) matched)
                              noun (cond
                                     all-bars? (if (= 1 n) "bar" "bars")
                                     all-pts? (if (= 1 n) "pt" "pts")
                                     :else (if (= 1 n) "item" "items"))]
                          (str range-text " (" n " " noun ", sum " (format-fixed y-sum 2) ")"))
                        range-text)]
    {:panel (:panel panel)
     :mode mode
     :rect rect
     :panel-bbox (:bbox panel)
     :x-range [x-min x-max]
     :y-range [y-min y-max]
     :x-min-label x-min-label
     :x-max-label x-max-label
     :y-min-label y-min-label
     :y-max-label y-max-label
     :x-labels x-labels
     :items matched
     :count n
     :y-sum y-sum
     :summary-label summary-label}))

(defn compute-brush
  "Compute a range brush from logical pixel `start-pt` `[sx sy]` to `current-pt` `[cx cy]`
  under `brush-mode` (`:x` default, `:y`, `:xy`, `:none`).
  Clamps coordinates to the active panel's `:bbox`; returns nil when `brush-mode` is
  `:none`, `coordmap` has no panels, or the drag span is `< 4.0` logical px (treated as a
  click)."
  ([coordmap start-pt current-pt]
   (compute-brush coordmap start-pt current-pt :x))
  ([coordmap [sx sy] [cx cy] brush-mode]
   (let [mode (normalize-brush-mode brush-mode)]
     (when (and (not= mode :none) (number? sx) (number? sy) (number? cx) (number? cy))
       (when-some [panel (find-panel coordmap sx sy true)]
         (let [{:keys [left right top bottom]} (:bbox panel)
               sx' (clamp sx left right)
               cx' (clamp cx left right)
               sy' (clamp sy top bottom)
               cy' (clamp cy top bottom)
               dx (abs-d (- cx' sx'))
               dy (abs-d (- cy' sy'))
               big-enough? (case mode
                             :x (>= dx 4.0)
                             :y (>= dy 4.0)
                             :xy (and (>= dx 4.0) (>= dy 4.0)))]
           (when big-enough?
             (let [rect (case mode
                          :x {:left (min sx' cx') :right (max sx' cx')
                              :top (double top) :bottom (double bottom)}
                          :y {:left (double left) :right (double right)
                              :top (min sy' cy') :bottom (max sy' cy')}
                          :xy {:left (min sx' cx') :right (max sx' cx')
                               :top (min sy' cy') :bottom (max sy' cy')})
                   [d-x0 d-y1] (px->data panel (:left rect) (:top rect))
                   [d-x1 d-y0] (px->data panel (:right rect) (:bottom rect))
                   x-range [(min d-x0 d-x1) (max d-x0 d-x1)]
                   y-range [(min d-y0 d-y1) (max d-y0 d-y1)]]
               (build-brush-result panel mode rect x-range y-range)))))))))

(defn- coerce-axis-bound [axis-spec v]
  (cond
    (number? v) (double v)
    (and (string? v) (= :date (axis-kind axis-spec)))
    (some-> (iso-date->days v) double)
    (string? v)
    (let [ticks (:ticks axis-spec)]
      (some (fn [{:keys [pos label]}]
              (when (= v (str label)) (double pos)))
            ticks))
    :else nil))

(defn- labels->x-range [panel labels]
  (let [wanted (into #{} (map str) labels)
        matched-bars (filter (fn [it]
                               (and (= :bar (item-kind it))
                                    (contains? wanted (str (:label it)))))
                             (:items panel))]
    (if (seq matched-bars)
      [(reduce min (map #(double (:xmin % (- (double (:x % 0.0)) 0.35))) matched-bars))
       (reduce max (map #(double (:xmax % (+ (double (:x % 0.0)) 0.35))) matched-bars))]
      (let [positions (keep (fn [{:keys [pos label]}]
                              (when (and (number? pos) (contains? wanted (str label)))
                                (double pos)))
                            (get-in panel [:axes :x :ticks]))]
        (when (seq positions)
          [(- (reduce min positions) 0.35)
           (+ (reduce max positions) 0.35)])))))

(defn selection->brush
  "Reconstruct a pixel brush map from a persisted `selection` map against `coordmap`
  (e.g. after a window resize or re-render). Accepts `{:x-range [x0 x1]}`,
  `{:y-range [y0 y1]}`, `{:x-range ... :y-range ...}`, `{:x-labels [\"Q2\" \"Q3\"]}`, or a
  previously emitted `compute-brush` map."
  ([coordmap selection] (selection->brush coordmap selection :x))
  ([coordmap selection brush-mode]
   (when (and (map? coordmap) (map? selection) (seq (:panels coordmap)))
     (let [panels (:panels coordmap)
           panel (or (when-some [pid (:panel selection)]
                       (some #(when (= pid (:panel %)) %) panels))
                     (first panels))
           has-xr? (and (sequential? (:x-range selection)) (= 2 (count (:x-range selection))))
           has-yr? (and (sequential? (:y-range selection)) (= 2 (count (:y-range selection))))
           has-xl? (seq (:x-labels selection))
           mode (cond
                  (contains? #{:x :y :xy} (:mode selection)) (:mode selection)
                  (and has-xr? has-yr?) :xy
                  has-yr? :y
                  (or has-xr? has-xl?) :x
                  :else (normalize-brush-mode brush-mode))]
       (when (not= mode :none)
         (let [x-axis (get-in panel [:axes :x])
               y-axis (get-in panel [:axes :y])
               [dom-x0 dom-x1] (get-in panel [:domain :x])
               [dom-y0 dom-y1] (get-in panel [:domain :y])
               raw-xr (cond
                        ;; When X is discrete and :x-labels are given without explicit :x-range,
                        ;; or when :x-labels is the primary selection key, resolve against panel bars/ticks
                        (and (not has-xr?) has-xl?)
                        (labels->x-range panel (:x-labels selection))

                        has-xr?
                        (let [[a b] (:x-range selection)
                              ca (coerce-axis-bound x-axis a)
                              cb (coerce-axis-bound x-axis b)]
                          (when (and (some? ca) (some? cb))
                            [(min ca cb) (max ca cb)]))

                        :else
                        [(min (double dom-x0) (double dom-x1))
                         (max (double dom-x0) (double dom-x1))])
               raw-yr (if has-yr?
                        (let [[a b] (:y-range selection)
                              ca (coerce-axis-bound y-axis a)
                              cb (coerce-axis-bound y-axis b)]
                          (when (and (some? ca) (some? cb))
                            [(min ca cb) (max ca cb)]))
                        [(min (double dom-y0) (double dom-y1))
                         (max (double dom-y0) (double dom-y1))])]
           (when (and raw-xr raw-yr)
             (let [{:keys [left right top bottom]} (:bbox panel)
                   [px0 py0] (data->px panel (first raw-xr) (first raw-yr))
                   [px1 py1] (data->px panel (second raw-xr) (second raw-yr))
                   r-left (if (contains? #{:x :xy} mode)
                            (clamp (min px0 px1) left right)
                            (double left))
                   r-right (if (contains? #{:x :xy} mode)
                             (clamp (max px0 px1) left right)
                             (double right))
                   r-top (if (contains? #{:y :xy} mode)
                           (clamp (min py0 py1) top bottom)
                           (double top))
                   r-bottom (if (contains? #{:y :xy} mode)
                              (clamp (max py0 py1) top bottom)
                              (double bottom))]
               (when (and (> r-right r-left) (> r-bottom r-top))
                 (let [rect {:left r-left :right r-right :top r-top :bottom r-bottom}
                       [dx0 dy1] (px->data panel r-left r-top)
                       [dx1 dy0] (px->data panel r-right r-bottom)]
                   (build-brush-result panel mode rect
                                       [(min dx0 dx1) (max dx0 dx1)]
                                       [(min dy0 dy1) (max dy0 dy1)])))))))))))
