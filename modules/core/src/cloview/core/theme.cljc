;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.theme
  "Portable multi-design-system tokens and canonical style helpers.

  Supports three active universal desktop design systems (`:fluent`, `:gnome`, `:modern`)
  plus `:apple` reserved as `:planned` for future macOS / iOS work:
    - `:fluent` — Microsoft Fluent 2 aesthetic (default on ClojureCLR/WPF; opt-in on JavaFX, which defaults to native Modena)
    - `:gnome`  — GNOME Human Interface Guidelines / Libadwaita aesthetic (default on future Panama GTK 4 host; opt-in on JavaFX and WPF)
    - `:modern` — High-density Web / GitHub Primer aesthetic, modeled on AtlantaFX (opt-in across JavaFX, WPF and future GTK 4)
    - `:apple`  — Reserved (`{:status :planned :targets [:macos :ios]}`)

  Pure .cljc (no reader conditionals, no host interop): runs identically on Clojure/JVM,
  ClojureCLR and ClojureDart, producing canonical `:style` maps consumed by
  `cloview.core.style/normalize`.")

(def design-system-catalog
  "Registry of universal and planned Cloview design systems."
  {:fluent {:id :fluent
            :label "Microsoft Fluent"
            :status :active
            :default-for [:wpf]
            :targets [:wpf :javafx :gtk]
            :summary "Windows 11 Fluent 2 surfaces, 6px control radii, #0F6CBD brand accent"}
   :gnome  {:id :gnome
            :label "GNOME HIG"
            :status :active
            :default-for [:gtk]
            :targets [:gtk :javafx :wpf]
            :summary "Adwaita warm surfaces, 12px card radii, #3584E4 accent, pill/header controls"}
   :modern {:id :modern
            :label "Modern (Web / GitHub Primer)"
            :status :active
            :default-for []
            :targets [:javafx :gtk :wpf]
            :summary "GitHub Primer high-density surfaces, crisp 1px borders, #0969DA / #1F883D accents"}
   :apple  {:id :apple
            :label "Apple HIG"
            :status :planned
            :default-for []
            :targets [:macos :ios]
            :summary "Reserved future macOS and iOS Human Interface Guidelines design system"}})

(defn design-systems
  "Metadata map of all registered design systems (`:fluent`, `:gnome`, `:modern`, `:apple`),
  or the entry for `design-id` when passed one keyword."
  ([] design-system-catalog)
  ([design-id] (get design-system-catalog design-id)))

(def active-designs
  "Design systems implemented across active desktop hosts today."
  #{:fluent :gnome :modern})

(def spacing
  "Default 8pt base spacing scale (Fluent & Modern), in logical pixels."
  {:xxs 2
   :xs  4
   :sm  8
   :md  12
   :lg  16
   :xl  24
   :xxl 32})

(def gnome-spacing
  "Generous touch-friendly spacing scale for GNOME HIG (`:gnome`), in logical pixels."
  {:xxs 3
   :xs  6
   :sm  10
   :md  14
   :lg  18
   :xl  28
   :xxl 36})

(def radii
  "Default corner radius tokens (Fluent), in logical pixels."
  {:none 0
   :sm   6
   :md   10
   :lg   14})

(def design-radii
  {:fluent radii
   :gnome  {:none 0 :sm 8 :md 12 :lg 16}
   :modern {:none 0 :sm 6 :md 6  :lg 12}})

(def typography
  "Default semantic typography scale (Fluent), in logical pixels."
  {:display    {:font-size 28 :font-weight :bold     :color-key :text-primary}
   :title      {:font-size 22 :font-weight :bold     :color-key :text-primary}
   :heading    {:font-size 17 :font-weight :semibold :color-key :text-primary}
   :subheading {:font-size 14 :font-weight :semibold :color-key :text-primary}
   :body       {:font-size 13 :font-weight :normal   :color-key :text-primary}
   :label      {:font-size 12 :font-weight :semibold :color-key :text-secondary}
   :caption    {:font-size 11 :font-weight :normal   :color-key :text-muted}})

(def design-typography
  {:fluent typography
   :gnome  {:display    {:font-size 30 :font-weight :bold     :color-key :text-primary}
            :title      {:font-size 22 :font-weight :bold     :color-key :text-primary}
            :heading    {:font-size 18 :font-weight :bold     :color-key :text-primary}
            :subheading {:font-size 15 :font-weight :bold     :color-key :text-primary}
            :body       {:font-size 14 :font-weight :normal   :color-key :text-primary}
            :label      {:font-size 12 :font-weight :semibold :color-key :text-secondary}
            :caption    {:font-size 11 :font-weight :normal   :color-key :text-muted}}
   :modern {:display    {:font-size 26 :font-weight :semibold :color-key :text-primary}
            :title      {:font-size 20 :font-weight :semibold :color-key :text-primary}
            :heading    {:font-size 16 :font-weight :semibold :color-key :text-primary}
            :subheading {:font-size 14 :font-weight :semibold :color-key :text-primary}
            :body       {:font-size 13 :font-weight :normal   :color-key :text-primary}
            :label      {:font-size 12 :font-weight :semibold :color-key :text-secondary}
            :caption    {:font-size 11 :font-weight :normal   :color-key :text-muted}}})

(def design-palettes
  "Semantic palettes indexed by `[design][mode]` (`:fluent` / `:gnome` / `:modern` x
  `:light` / `:dark`)."
  {:fluent
   {:light {:design         :fluent
            :mode           :light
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
            :primary-action        "#0F6CBD"
            :primary-action-border "#0D5CA3"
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
            :radii          (:fluent design-radii)
            :typography     (:fluent design-typography)}
    :dark  {:design         :fluent
            :mode           :dark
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
            :primary-action        "#0F6CBD"
            :primary-action-border "#479EF5"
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
            :radii          (:fluent design-radii)
            :typography     (:fluent design-typography)}}

   :gnome
   {:light {:design         :gnome
            :mode           :light
            :bg-canvas      "#FAFAFA"
            :bg-surface     "#FFFFFF"
            :bg-subtle      "#F0F0F2"
            :bg-elevated    "#FFFFFF"
            :border-subtle  "#E1E1E6"
            :border-strong  "#CDCED4"
            :text-primary   "#1E1E20"
            :text-secondary "#5E5C64"
            :text-muted     "#77767B"
            :text-on-accent "#FFFFFF"
            :primary-action        "#3584E4"
            :primary-action-border "#1C71D8"
            :neutral        "#5E5C64"
            :neutral-bg     "#EBEBED"
            :neutral-border "#D3D3D8"
            :accent         "#3584E4"
            :accent-bg      "#E8F1FD"
            :accent-border  "#99C1F1"
            :success        "#26A269"
            :success-bg     "#E7F6EE"
            :success-border "#8FF0A4"
            :warning        "#AE7B03"
            :warning-bg     "#FDF6E3"
            :warning-border "#F8E45C"
            :danger         "#E01B24"
            :danger-bg      "#FCEBEC"
            :danger-border  "#F66151"
            :spacing        gnome-spacing
            :radii          (:gnome design-radii)
            :typography     (:gnome design-typography)}
    :dark  {:design         :gnome
            :mode           :dark
            :bg-canvas      "#242424"
            :bg-surface     "#303030"
            :bg-subtle      "#383838"
            :bg-elevated    "#3A3A3A"
            :border-subtle  "#454545"
            :border-strong  "#5A5A5A"
            :text-primary   "#FFFFFF"
            :text-secondary "#C0BFBC"
            :text-muted     "#9A9996"
            :text-on-accent "#FFFFFF"
            :primary-action        "#3584E4"
            :primary-action-border "#62A0EA"
            :neutral        "#C0BFBC"
            :neutral-bg     "#3D3D3D"
            :neutral-border "#555555"
            :accent         "#78AEED"
            :accent-bg      "#1E344E"
            :accent-border  "#3584E4"
            :success        "#57E389"
            :success-bg     "#1A3626"
            :success-border "#2EC27E"
            :warning        "#F8E45C"
            :warning-bg     "#3B3216"
            :warning-border "#E5A50A"
            :danger         "#FF7B63"
            :danger-bg      "#421F21"
            :danger-border  "#E01B24"
            :spacing        gnome-spacing
            :radii          (:gnome design-radii)
            :typography     (:gnome design-typography)}}

   :modern
   {:light {:design         :modern
            :mode           :light
            :bg-canvas      "#F6F8FA"
            :bg-surface     "#FFFFFF"
            :bg-subtle      "#EAEEF2"
            :bg-elevated    "#FFFFFF"
            :border-subtle  "#D0D7DE"
            :border-strong  "#AFB8C1"
            :text-primary   "#1F2328"
            :text-secondary "#656D76"
            :text-muted     "#6E7781"
            :text-on-accent "#FFFFFF"
            :primary-action        "#1F883D"
            :primary-action-border "#1A7F37"
            :neutral        "#57606A"
            :neutral-bg     "#EFF2F5"
            :neutral-border "#D0D7DE"
            :accent         "#0969DA"
            :accent-bg      "#DDF4FF"
            :accent-border  "#54AEFF"
            :success        "#1A7F37"
            :success-bg     "#DAFBE1"
            :success-border "#4AC26B"
            :warning        "#9A6700"
            :warning-bg     "#FFF8C5"
            :warning-border "#D4A72C"
            :danger         "#CF222E"
            :danger-bg      "#FFEBE9"
            :danger-border  "#FF8182"
            :spacing        spacing
            :radii          (:modern design-radii)
            :typography     (:modern design-typography)}
    :dark  {:design         :modern
            :mode           :dark
            :bg-canvas      "#0D1117"
            :bg-surface     "#161B22"
            :bg-subtle      "#21262D"
            :bg-elevated    "#1C2128"
            :border-subtle  "#30363D"
            :border-strong  "#484F58"
            :text-primary   "#E6EDF3"
            :text-secondary "#8B949E"
            :text-muted     "#7D8590"
            :text-on-accent "#FFFFFF"
            :primary-action        "#238636"
            :primary-action-border "#2EA043"
            :neutral        "#8B949E"
            :neutral-bg     "#21262D"
            :neutral-border "#30363D"
            :accent         "#2F81F7"
            :accent-bg      "#12263E"
            :accent-border  "#1F6FEB"
            :success        "#3FB950"
            :success-bg     "#122A1B"
            :success-border "#238636"
            :warning        "#D29922"
            :warning-bg     "#2E230E"
            :warning-border "#9E6A03"
            :danger         "#F85149"
            :danger-bg      "#351618"
            :danger-border  "#DA3633"
            :spacing        spacing
            :radii          (:modern design-radii)
            :typography     (:modern design-typography)}}})

(def palettes
  "Backwards-compatible `:fluent` `:light` and `:dark` palettes."
  (:fluent design-palettes))

(defn normalize-design
  "Validate a design-system keyword (`:fluent` default, `:gnome`, `:modern`). Throws a
  descriptive error for `:apple` (`:planned`) or unknown keywords."
  [d]
  (let [d (or d :fluent)]
    (cond
      (contains? active-designs d) d
      (= d :apple) (throw (ex-info "Design system :apple is planned/reserved (active: :fluent :gnome :modern)"
                                   {:design d :status :planned}))
      :else (throw (ex-info "Unknown design system (use :fluent :gnome :modern)" {:design d})))))

(defn normalize-mode
  "Validate a colour mode (`:light` default, `:dark`; `:system` resolves to `:light` in
  pure portable code)."
  [m]
  (case (or m :light)
    (:light :system) :light
    :dark :dark
    (throw (ex-info "Unknown theme mode (use :light or :dark)" {:mode m}))))

(defn palette
  "Semantic token map for a theme/design specification:
    (palette)                          -> :fluent :light
    (palette :dark)                    -> :fluent :dark
    (palette :gnome)                   -> :gnome  :light
    (palette {:design :gnome :mode :dark}) -> :gnome :dark
    (palette :modern :dark)            -> :modern :dark
    (palette resolved-palette-map)     -> resolved-palette-map"
  ([] (get-in design-palettes [:fluent :light]))
  ([spec]
   (cond
     (nil? spec) (get-in design-palettes [:fluent :light])
     (and (map? spec) (contains? spec :bg-canvas)) spec
     (map? spec) (palette (:design spec :fluent) (or (:mode spec) (:theme spec) :light))
     (contains? #{:light :dark :system} spec) (palette :fluent spec)
     (keyword? spec) (palette spec :light)
     :else (throw (ex-info "Invalid theme specification" {:spec spec}))))
  ([design mode]
   (let [d (normalize-design design)
         m (normalize-mode mode)]
     (get-in design-palettes [d m]))))

(defn resolve-spec
  "Combine optional `design` and `theme` arguments (from component/style opts) into a
  resolved palette."
  [design theme]
  (cond
    (and (map? theme) (contains? theme :bg-canvas))
    (if (and design (not= design (:design theme)))
      (palette design (:mode theme))
      theme)

    (map? theme)
    (palette (or design (:design theme) :fluent)
             (or (:mode theme) (:theme theme) :light))

    (some? design)
    (palette design (or theme :light))

    :else
    (palette theme)))

(defn resolve-radius
  "Resolve a radius token (:none :sm :md :lg) or pixel number against `rmap` (default `radii`)."
  ([r] (resolve-radius radii r))
  ([rmap r]
   (let [rmap (or rmap radii)]
     (cond
       (nil? r) nil
       (number? r) r
       (contains? rmap r) (get rmap r)
       :else (throw (ex-info "Unknown radius token (use :none :sm :md :lg or a number)" {:radius r}))))))

(defn tone-tokens
  "Return `{:fg :bg :border}` hex strings for `tone` (:neutral :accent :success :warning :danger)."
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
  "Canonical `:style` map for typography `role` (:display :title :heading :subheading :body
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
  "Canonical `:style` map for surface `level` (:canvas :subtle :surface :elevated)."
  ([level] (surface-style :light level))
  ([theme level]
   (let [p (palette theme)
         rmap (:radii p radii)]
     (case (or level :surface)
       :canvas   {:background (:bg-canvas p)}
       :subtle   {:background (:bg-subtle p)
                  :radius (:sm rmap)}
       :surface  {:background (:bg-surface p)
                  :border {:width 1 :color (:border-subtle p)}
                  :radius (:md rmap)}
       :elevated {:background (:bg-elevated p)
                  :border {:width 1 :color (:border-subtle p)}
                  :radius (:md rmap)
                  :shadow (if (= :modern (:design p)) :sm :md)}
       (throw (ex-info "Unknown surface level (use :canvas :subtle :surface :elevated)"
                       {:level level}))))))

(defn card-style
  "Canonical `:style` map for a card container.
  opts: `{:design :theme :padding :radius :shadow :border? :elevated?}`"
  ([] (card-style {}))
  ([{:keys [design theme padding radius shadow border? elevated?]
     :or {radius :md border? true}}]
   (let [p (resolve-spec design theme)
         d (:design p :fluent)
         pad (if (some? padding) padding (if (= d :gnome) 18 16))
         sh (if (some? shadow) shadow (if (= d :modern) :none :sm))
         r (resolve-radius (:radii p radii) radius)]
     (cond-> {:background (if elevated? (:bg-elevated p) (:bg-surface p))}
       (some? pad) (assoc :padding pad)
       (some? r) (assoc :radius r)
       border? (assoc :border {:width 1 :color (:border-subtle p)})
       (and (some? sh) (not= :none sh)) (assoc :shadow sh)))))

(defn badge-style
  "Canonical `:style` map for a status pill/badge (:neutral :accent :success :warning :danger)."
  ([] (badge-style :light :neutral))
  ([tone] (badge-style :light tone))
  ([theme tone]
   (let [p (palette theme)
         {:keys [fg bg border]} (tone-tokens p tone)
         pill-r (if (= :gnome (:design p)) 12 (:sm (:radii p radii)))]
     {:background bg
      :color fg
      :border {:width 1 :color border}
      :radius pill-r
      :padding (if (= :gnome (:design p)) [3 10] [2 8])
      :font-size 11
      :font-weight :semibold})))

(defn input-style
  "Canonical `:style` map for form inputs.
  opts: `{:design :theme :width :invalid? :read-only?}`"
  ([] (input-style {}))
  ([{:keys [design theme width invalid? read-only?]}]
   (let [p (resolve-spec design theme)
         d (:design p :fluent)]
     (cond-> {:background (if read-only? (:bg-subtle p) (:bg-surface p))
              :color (:text-primary p)
              :border {:width 1 :color (if invalid? (:danger p) (:border-strong p))}
              :radius (:sm (:radii p radii))
              :padding (case d :gnome [8 12] :modern [5 10] [6 10])
              :font-size (if (= d :gnome) 14 13)}
       (some? width) (assoc :width width)))))

(defn button-variant-style
  "Base canonical `:style` map for `:ui/button` `:variant` (`:primary`, `:secondary`,
  `:subtle`, `:danger`) under `theme-spec` (defaults to `:fluent` `:light`), or nil when
  `variant` is nil."
  ([variant] (button-variant-style :fluent variant))
  ([theme-spec variant]
   (when (some? variant)
     (let [p (palette theme-spec)
           d (:design p :fluent)
           dark? (= :dark (:mode p))
           r (case d :gnome 10 :modern 6 6)
           extra (case d :gnome {:padding [8 16]} :modern {:padding [5 12]} nil)]
       (merge
        extra
        (case variant
          :primary
          {:background (:primary-action p)
           :color "#FFFFFF"
           :border {:width 1 :color (:primary-action-border p)}
           :radius r
           :font-weight :semibold}

          :secondary
          {:background (case d
                         :modern (if dark? "#21262D" "#F6F8FA")
                         :gnome (:bg-subtle p)
                         (:bg-surface p))
           :color (:text-primary p)
           :border {:width 1 :color (if (= d :modern) (:border-subtle p) (:border-strong p))}
           :radius r}

          :subtle
          {:background "transparent"
           :color (:accent p)
           :border {:width 1 :color "transparent"}
           :radius r}

          :danger
          {:background (if (and (= d :fluent) (not dark?)) "#C42B1C"
                           (if (= d :modern) (if dark? "#DA3633" "#CF222E")
                               (if (= d :gnome) "#E01B24" "#C42B1C")))
           :color "#FFFFFF"
           :border {:width 1 :color (case d
                                      :modern (if dark? "#F85149" "#A40E26")
                                      :gnome "#C01C28"
                                      "#A42417")}
           :radius r
           :font-weight :semibold}

          (throw (ex-info "Invalid :ui/button :variant (use :primary :secondary :subtle :danger)"
                          {:variant variant}))))))))
