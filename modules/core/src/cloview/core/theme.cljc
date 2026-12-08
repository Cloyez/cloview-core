;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.theme
  "Portable Fluent-aligned design tokens and canonical style helpers.

  Pure .cljc (no reader conditionals, no host interop): runs identically on Clojure/JVM,
  ClojureCLR and ClojureDart, producing canonical `:style` maps consumed by
  `cloview.core.style/normalize`.")

(def spacing
  "8pt base spacing scale (with 2px and 4px micro steps), in logical pixels."
  {:xxs 2
   :xs  4
   :sm  8
   :md  12
   :lg  16
   :xl  24
   :xxl 32})

(def radii
  "Corner radius tokens, in logical pixels."
  {:none 0
   :sm   6
   :md   10
   :lg   14})

(def typography
  "Semantic typography scale: font-size, font-weight and palette text-color key."
  {:display    {:font-size 28 :font-weight :bold     :color-key :text-primary}
   :title      {:font-size 22 :font-weight :bold     :color-key :text-primary}
   :heading    {:font-size 17 :font-weight :semibold :color-key :text-primary}
   :subheading {:font-size 14 :font-weight :semibold :color-key :text-primary}
   :body       {:font-size 13 :font-weight :normal   :color-key :text-primary}
   :label      {:font-size 12 :font-weight :semibold :color-key :text-secondary}
   :caption    {:font-size 11 :font-weight :normal   :color-key :text-muted}})

(def palettes
  "Cohesive :light and :dark Fluent-aligned semantic token maps."
  {:light {:mode           :light
           :bg-canvas      "#F5F6F8"
           :bg-surface     "#FFFFFF"
           :bg-subtle      "#EEF0F4"
           :bg-elevated    "#FFFFFF"
           :border-subtle  "#E2E5EC"
           :border-strong  "#C7CDD8"
           :text-primary   "#1A1D23"
           :text-secondary "#525866"
           :text-muted     "#7A8291"
           :text-on-accent "#FFFFFF"
           :neutral        "#525866"
           :neutral-bg     "#EEF0F4"
           :neutral-border "#D5DAE3"
           :accent         "#0F6CBD"
           :accent-bg      "#EBF3FC"
           :accent-border  "#B4D6FA"
           :success        "#0E700E"
           :success-bg     "#EBF6EB"
           :success-border "#A7DCA7"
           :warning        "#8A5100"
           :warning-bg     "#FFF6E5"
           :warning-border "#F5D08A"
           :danger         "#C42B1C"
           :danger-bg      "#FDF0EE"
           :danger-border  "#F2B8B2"
           :spacing        spacing
           :radii          radii
           :typography     typography}
   :dark  {:mode           :dark
           :bg-canvas      "#18191C"
           :bg-surface     "#202226"
           :bg-subtle      "#2A2D32"
           :bg-elevated    "#282B30"
           :border-subtle  "#343840"
           :border-strong  "#4A505C"
           :text-primary   "#F3F4F6"
           :text-secondary "#B0B7C3"
           :text-muted     "#858D9B"
           :text-on-accent "#FFFFFF"
           :neutral        "#C2C8D4"
           :neutral-bg     "#2E3239"
           :neutral-border "#434954"
           :accent         "#479EF5"
           :accent-bg      "#162C46"
           :accent-border  "#234B78"
           :success        "#54B054"
           :success-bg     "#162E18"
           :success-border "#265229"
           :warning        "#F5B747"
           :warning-bg     "#332611"
           :warning-border "#61471B"
           :danger         "#F47067"
           :danger-bg      "#381A18"
           :danger-border  "#6B2B26"
           :spacing        spacing
           :radii          radii
           :typography     typography}})

(defn palette
  "Semantic token map for `theme` (:light default, :dark, or an already-resolved palette
  map)."
  ([] (:light palettes))
  ([theme]
   (cond
     (nil? theme) (:light palettes)
     (map? theme) theme
     (contains? palettes theme) (get palettes theme)
     :else (throw (ex-info "Unknown theme (use :light or :dark)" {:theme theme})))))

(defn resolve-radius
  "Resolve a radius token (:none :sm :md :lg) or pixel number."
  [r]
  (cond
    (nil? r) nil
    (number? r) r
    (contains? radii r) (get radii r)
    :else (throw (ex-info "Unknown radius token (use :none :sm :md :lg or a number)" {:radius r}))))

(defn tone-tokens
  "Return {:fg :bg :border} hex strings for `tone` (:neutral :accent :success :warning :danger)."
  ([tone] (tone-tokens :light tone))
  ([theme tone]
   (let [p (palette theme)
         t (or tone :neutral)]
     (case t
       :neutral {:fg (:neutral p) :bg (:neutral-bg p) :border (:neutral-border p)}
       :accent  {:fg (:accent p)  :bg (:accent-bg p)  :border (:accent-border p)}
       :success {:fg (:success p) :bg (:success-bg p) :border (:success-border p)}
       :warning {:fg (:warning p) :bg (:warning-bg p) :border (:warning-border p)}
       :danger  {:fg (:danger p)  :bg (:danger-bg p)  :border (:danger-border p)}
       (throw (ex-info "Unknown tone (use :neutral :accent :success :warning :danger)"
                       {:tone tone}))))))

(defn text-style
  "Canonical :style map for typography `role` (:display :title :heading :subheading :body
  :label :caption)."
  ([role] (text-style :light role))
  ([theme role]
   (let [p (palette theme)
         spec (or (get (:typography p typography) role)
                  (throw (ex-info "Unknown typography role" {:role role})))]
     {:font-size (:font-size spec)
      :font-weight (:font-weight spec)
      :color (get p (:color-key spec))})))

(defn surface-style
  "Canonical :style map for surface `level` (:canvas :subtle :surface :elevated)."
  ([level] (surface-style :light level))
  ([theme level]
   (let [p (palette theme)]
     (case (or level :surface)
       :canvas   {:background (:bg-canvas p)}
       :subtle   {:background (:bg-subtle p)
                  :radius (:sm radii)}
       :surface  {:background (:bg-surface p)
                  :border {:width 1 :color (:border-subtle p)}
                  :radius (:md radii)}
       :elevated {:background (:bg-elevated p)
                  :border {:width 1 :color (:border-subtle p)}
                  :radius (:md radii)
                  :shadow :md}
       (throw (ex-info "Unknown surface level (use :canvas :subtle :surface :elevated)"
                       {:level level}))))))

(defn card-style
  "Canonical :style map for a card container.
  opts: {:theme :padding :radius :shadow :border? :elevated?}"
  ([] (card-style {}))
  ([{:keys [theme padding radius shadow border? elevated?]
     :or {padding 16 radius :md shadow :sm border? true}}]
   (let [p (palette theme)
         r (resolve-radius radius)]
     (cond-> {:background (if elevated? (:bg-elevated p) (:bg-surface p))}
       (some? padding) (assoc :padding padding)
       (some? r) (assoc :radius r)
       border? (assoc :border {:width 1 :color (:border-subtle p)})
       (and (some? shadow) (not= :none shadow)) (assoc :shadow shadow)))))

(defn badge-style
  "Canonical :style map for a status pill/badge (:neutral :accent :success :warning :danger)."
  ([] (badge-style :light :neutral))
  ([tone] (badge-style :light tone))
  ([theme tone]
   (let [{:keys [fg bg border]} (tone-tokens theme tone)]
     {:background bg
      :color fg
      :border {:width 1 :color border}
      :radius (:sm radii)
      :padding [2 8]
      :font-size 11
      :font-weight :semibold})))

(defn input-style
  "Canonical :style map for form inputs.
  opts: {:theme :width :invalid? :read-only?}"
  ([] (input-style {}))
  ([{:keys [theme width invalid? read-only?]}]
   (let [p (palette theme)]
     (cond-> {:background (if read-only? (:bg-subtle p) (:bg-surface p))
              :color (:text-primary p)
              :border {:width 1 :color (if invalid? (:danger p) (:border-strong p))}
              :radius (:sm radii)
              :padding [6 10]
              :font-size 13}
       (some? width) (assoc :width width)))))
