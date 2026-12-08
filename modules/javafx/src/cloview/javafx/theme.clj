;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.theme
  "JavaFX stylesheet support: native Modena by default, plus dependency-free universal
  design-system presets (`:fluent`, `:gnome`, `:modern`, each in `:light` and `:dark`)
  and custom user `:stylesheets`.

  Pure JVM data/CSS generation (no JavaFX toolkit classes imported), so stylesheet URIs
  and CSS text can be inspected in headless unit tests without initializing JavaFX.

  Default behaviour in `cloview.javafx.app`:
    - When `:design` is omitted/nil (and `:fluent?` is not explicitly `true`), JavaFX uses
      its native `Modena` user-agent stylesheet (`stylesheets` returns `[]` unless custom
      `:stylesheets` are supplied).
    - Pass `:design :fluent | :gnome | :modern` (and optional `:theme :light | :dark`),
      `:fluent? true` (shorthand for `:design :fluent`), or custom `:stylesheets` URIs to
      opt into a universal design system or custom theme."
  (:require [clojure.string :as str]
            [cloview.core.theme :as core-theme])
  (:import [java.nio.charset StandardCharsets]
           [java.util Base64]))

(set! *warn-on-reflection* true)

(defn normalize-mode
  "Normalize a theme mode option (`:light`, `:dark`, `:system`) to `:light` or `:dark`."
  [theme]
  (case (or theme :light)
    :dark :dark
    (:light :system) :light
    (throw (ex-info "Unknown JavaFX theme mode (use :light, :dark or :system)" {:theme theme}))))

(defn normalize-design
  "Normalize an opt-in JavaFX design preset (`nil` / `:modena` / `:none` -> `nil` for
  stock Modena; else `:fluent`, `:gnome` or `:modern`)."
  [design]
  (case design
    (nil :modena :none) nil
    (:fluent :gnome :modern) design
    :apple (throw (ex-info "Design system :apple is planned/reserved (active: :fluent :gnome :modern, or nil/:modena)"
                           {:design design :status :planned}))
    (throw (ex-info "Unknown JavaFX :design (use :fluent, :gnome, :modern, or nil/:modena for stock Modena)"
                    {:design design}))))

(defn css
  "Generated JavaFX CSS text for a design system and colour mode:
    (css)                  -> :fluent :light
    (css :dark)            -> :fluent :dark
    (css :gnome)           -> :gnome  :light
    (css {:design :modern :theme :dark}) -> :modern :dark
    (css :modern :dark)    -> :modern :dark"
  ([] (css :fluent :light))
  ([spec]
   (cond
     (map? spec) (css (or (:design spec) :fluent) (or (:mode spec) (:theme spec) :light))
     (contains? #{:light :dark :system} spec) (css :fluent spec)
     :else (css spec :light)))
  ([design theme]
   (let [d (or (normalize-design design) :fluent)
         mode (normalize-mode theme)
         dark? (= mode :dark)
         p (core-theme/palette d mode)
         canvas (:bg-canvas p)
         surface (:bg-surface p)
         subtle (:bg-subtle p)
         elevated (:bg-elevated p)
         border-subtle (:border-subtle p)
         border-strong (:border-strong p)
         text-primary (:text-primary p)
         text-secondary (:text-secondary p)
         text-muted (:text-muted p)
         accent (:accent p)
         primary-action (:primary-action p)
         ctrl-radius (case d :gnome "8px" :modern "6px" "6px")
         toggle-radius (case d :gnome "999px" :modern "6px" "6px")
         btn-padding (case d :gnome "8px 16px 8px 16px" :modern "5px 12px 5px 12px" "6px 14px 6px 14px")
         input-padding (case d :gnome "8px 12px 8px 12px" :modern "5px 10px 5px 10px" "6px 10px 6px 10px")
         btn-bg (case d
                  :modern (if dark? "#21262D" "#F6F8FA")
                  :gnome subtle
                  surface)
         btn-border (if (= d :modern) border-subtle border-strong)
         btn-hover (case d
                     :modern (if dark? "#30363D" "#F3F4F6")
                     :gnome (if dark? "#444444" "#E6E6EA")
                     (if dark? "#2E323A" "#F5F7FA"))
         btn-pressed (case d
                       :modern (if dark? "#282E36" "#E7ECF0")
                       :gnome (if dark? "#4E4E4E" "#DADAE0")
                       (if dark? "#363B44" "#E9ECF2"))
         primary-hover (case d
                         :modern (if dark? "#2EA043" "#1A7F37")
                         :gnome (if dark? "#62A0EA" "#1C71D8")
                         (if dark? "#62AEF7" "#115EA3"))
         primary-pressed (case d
                           :modern (if dark? "#238636" "#116329")
                           :gnome (if dark? "#3584E4" "#1A5FB4")
                           (if dark? "#3289E0" "#0C4B82"))
         accent-faint (case d
                        :modern (if dark? "rgba(47,129,247,0.25)" "rgba(9,105,218,0.20)")
                        :gnome (if dark? "rgba(120,174,237,0.26)" "rgba(53,132,228,0.22)")
                        (if dark? "rgba(71,158,245,0.24)" "rgba(15,108,189,0.20)"))
         danger (:danger p)
         danger-hover (case d
                        :modern (if dark? "#F85149" "#A40E26")
                        :gnome (if dark? "#FF9380" "#C01C28")
                        (if dark? "#F7877F" "#A82417"))
         scroll-thumb (if dark? "rgba(255,255,255,0.24)" "rgba(26,29,35,0.24)")
         scroll-thumb-hover (if dark? "rgba(255,255,255,0.40)" "rgba(26,29,35,0.40)")]
     (str
      "/* Cloview JavaFX design-system stylesheet (" (name d) " / " (name mode) ") */\n"
      ".root {\n"
      "  -fx-base: " surface ";\n"
      "  -fx-background: " canvas ";\n"
      "  -fx-background-color: " canvas ";\n"
      "  -fx-control-inner-background: " surface ";\n"
      "  -fx-control-inner-background-alt: " subtle ";\n"
      "  -fx-accent: " accent ";\n"
      "  -fx-default-button: " primary-action ";\n"
      "  -fx-focus-color: " accent ";\n"
      "  -fx-faint-focus-color: " accent-faint ";\n"
      "  -fx-text-background-color: " text-primary ";\n"
      "  -fx-text-base-color: " text-primary ";\n"
      "  -fx-mid-text-color: " text-secondary ";\n"
      "  -fx-light-text-color: #FFFFFF;\n"
      "  -fx-dark-text-color: " text-primary ";\n"
      "}\n"
      ".button {\n"
      "  -fx-background-color: " btn-bg ";\n"
      "  -fx-text-fill: " text-primary ";\n"
      "  -fx-border-color: " btn-border ";\n"
      "  -fx-border-width: 1px;\n"
      "  -fx-background-radius: " ctrl-radius ";\n"
      "  -fx-border-radius: " ctrl-radius ";\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-padding: " btn-padding ";\n"
      "}\n"
      ".toggle-button {\n"
      "  -fx-background-color: " btn-bg ";\n"
      "  -fx-text-fill: " text-primary ";\n"
      "  -fx-border-color: " btn-border ";\n"
      "  -fx-border-width: 1px;\n"
      "  -fx-background-radius: " toggle-radius ";\n"
      "  -fx-border-radius: " toggle-radius ";\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-padding: " btn-padding ";\n"
      "}\n"
      ".button:hover, .toggle-button:hover {\n"
      "  -fx-background-color: " btn-hover ";\n"
      "}\n"
      ".button:pressed, .toggle-button:pressed {\n"
      "  -fx-background-color: " btn-pressed ";\n"
      "}\n"
      ".button:focused, .toggle-button:focused {\n"
      "  -fx-border-color: " accent ";\n"
      "}\n"
      ".toggle-button:selected {\n"
      "  -fx-background-color: " (:accent-bg p) ";\n"
      "  -fx-text-fill: " accent ";\n"
      "  -fx-border-color: " accent ";\n"
      "}\n"
      ".button.cloview-btn-primary {\n"
      "  -fx-background-color: " primary-action ";\n"
      "  -fx-text-fill: #FFFFFF;\n"
      "  -fx-border-color: " (:primary-action-border p) ";\n"
      "}\n"
      ".button.cloview-btn-primary:hover {\n"
      "  -fx-background-color: " primary-hover ";\n"
      "}\n"
      ".button.cloview-btn-primary:pressed {\n"
      "  -fx-background-color: " primary-pressed ";\n"
      "}\n"
      ".button.cloview-btn-subtle:hover {\n"
      "  -fx-background-color: " subtle ";\n"
      "}\n"
      ".button.cloview-btn-danger:hover {\n"
      "  -fx-background-color: " danger-hover ";\n"
      "}\n"
      ".button.cloview-btn-danger {\n"
      "  -fx-border-color: " danger ";\n"
      "}\n"
      ".text-field, .text-area {\n"
      "  -fx-background-color: " surface ";\n"
      "  -fx-text-fill: " text-primary ";\n"
      "  -fx-prompt-text-fill: " text-muted ";\n"
      "  -fx-border-color: " border-strong ";\n"
      "  -fx-border-width: 1px;\n"
      "  -fx-background-radius: " ctrl-radius ";\n"
      "  -fx-border-radius: " ctrl-radius ";\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-highlight-fill: " accent ";\n"
      "  -fx-highlight-text-fill: #FFFFFF;\n"
      "}\n"
      ".text-field {\n"
      "  -fx-padding: " input-padding ";\n"
      "}\n"
      ".text-area .content {\n"
      "  -fx-background-color: " surface ";\n"
      "  -fx-background-radius: 5px;\n"
      "  -fx-padding: 6px 8px 6px 8px;\n"
      "}\n"
      ".text-field:focused, .text-area:focused {\n"
      "  -fx-border-color: " accent ";\n"
      "  -fx-border-width: 1.5px;\n"
      "}\n"
      ".combo-box-base {\n"
      "  -fx-background-color: " btn-bg ";\n"
      "  -fx-border-color: " btn-border ";\n"
      "  -fx-border-width: 1px;\n"
      "  -fx-background-radius: " ctrl-radius ";\n"
      "  -fx-border-radius: " ctrl-radius ";\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-padding: 2px 4px 2px 4px;\n"
      "}\n"
      ".combo-box-base:hover {\n"
      "  -fx-background-color: " btn-hover ";\n"
      "}\n"
      ".combo-box-base:focused {\n"
      "  -fx-border-color: " accent ";\n"
      "}\n"
      ".combo-box-popup .list-view {\n"
      "  -fx-background-color: " elevated ";\n"
      "  -fx-border-color: " border-subtle ";\n"
      "  -fx-background-radius: " ctrl-radius ";\n"
      "  -fx-border-radius: " ctrl-radius ";\n"
      "}\n"
      ".check-box .box {\n"
      "  -fx-background-color: " surface ";\n"
      "  -fx-border-color: " border-strong ";\n"
      "  -fx-border-width: 1px;\n"
      "  -fx-background-radius: " (if (= d :gnome) "5px" "4px") ";\n"
      "  -fx-border-radius: " (if (= d :gnome) "5px" "4px") ";\n"
      "  -fx-background-insets: 0;\n"
      "}\n"
      ".check-box:selected .box {\n"
      "  -fx-background-color: " accent ";\n"
      "  -fx-border-color: " accent ";\n"
      "}\n"
      ".check-box:selected .mark {\n"
      "  -fx-background-color: #FFFFFF;\n"
      "}\n"
      ".split-pane {\n"
      "  -fx-background-color: " canvas ";\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-padding: 0;\n"
      "}\n"
      ".split-pane > .split-pane-divider {\n"
      "  -fx-background-color: " border-subtle ";\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-padding: 0 1px 0 0;\n"
      "}\n"
      ".tab-pane {\n"
      "  -fx-background-color: " canvas ";\n"
      "}\n"
      ".tab-pane > .tab-content-area {\n"
      "  -fx-background-color: " canvas ";\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-padding: 0;\n"
      "}\n"
      ".tab-pane > .tab-header-area > .tab-header-background {\n"
      "  -fx-background-color: " subtle ";\n"
      "  -fx-border-color: transparent transparent " border-subtle " transparent;\n"
      "  -fx-border-width: 0 0 1px 0;\n"
      "}\n"
      ".tab-pane > .tab-header-area > .headers-region > .tab {\n"
      "  -fx-background-color: transparent;\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-background-radius: " (if (= d :gnome) "8px" "6px 6px 0 0") ";\n"
      "  -fx-padding: " (if (= d :gnome) "7px 16px 7px 16px" "6px 14px 6px 14px") ";\n"
      "}\n"
      ".tab-pane > .tab-header-area > .headers-region > .tab:selected {\n"
      "  -fx-background-color: " surface ";\n"
      "  -fx-border-color: transparent transparent " accent " transparent;\n"
      "  -fx-border-width: 0 0 2px 0;\n"
      "}\n"
      ".tab-pane > .tab-header-area > .headers-region > .tab > .tab-container > .tab-label {\n"
      "  -fx-text-fill: " text-secondary ";\n"
      "}\n"
      ".tab-pane > .tab-header-area > .headers-region > .tab:selected > .tab-container > .tab-label {\n"
      "  -fx-text-fill: " text-primary ";\n"
      "  -fx-font-weight: bold;\n"
      "}\n"
      ".tab-pane:focused > .tab-header-area > .headers-region > .tab:selected .focus-indicator {\n"
      "  -fx-border-color: transparent;\n"
      "}\n"
      ".progress-bar > .track {\n"
      "  -fx-background-color: " subtle ";\n"
      "  -fx-background-radius: " (if (= d :gnome) "6px" "4px") ";\n"
      "  -fx-background-insets: 0;\n"
      "}\n"
      ".progress-bar > .bar {\n"
      "  -fx-background-color: " accent ";\n"
      "  -fx-background-radius: " (if (= d :gnome) "6px" "4px") ";\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-padding: 4px;\n"
      "}\n"
      ".slider .track {\n"
      "  -fx-background-color: " border-strong ";\n"
      "  -fx-background-radius: 3px;\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-pref-height: 4px;\n"
      "}\n"
      ".slider .thumb {\n"
      "  -fx-background-color: " accent ";\n"
      "  -fx-border-color: " surface ";\n"
      "  -fx-border-width: 2px;\n"
      "  -fx-background-radius: 10px;\n"
      "  -fx-border-radius: 10px;\n"
      "  -fx-pref-width: " (if (= d :gnome) "18px" "16px") ";\n"
      "  -fx-pref-height: " (if (= d :gnome) "18px" "16px") ";\n"
      "}\n"
      ".scroll-pane {\n"
      "  -fx-background-color: transparent;\n"
      "  -fx-background-insets: 0;\n"
      "}\n"
      ".scroll-pane > .viewport {\n"
      "  -fx-background-color: transparent;\n"
      "}\n"
      ".scroll-pane > .corner {\n"
      "  -fx-background-color: transparent;\n"
      "}\n"
      ".scroll-bar:horizontal, .scroll-bar:vertical {\n"
      "  -fx-background-color: transparent;\n"
      "}\n"
      ".scroll-bar .track {\n"
      "  -fx-background-color: transparent;\n"
      "}\n"
      ".scroll-bar .thumb {\n"
      "  -fx-background-color: " scroll-thumb ";\n"
      "  -fx-background-radius: 4px;\n"
      "  -fx-background-insets: 2px;\n"
      "}\n"
      ".scroll-bar .thumb:hover {\n"
      "  -fx-background-color: " scroll-thumb-hover ";\n"
      "}\n"
      ".separator .line {\n"
      "  -fx-border-color: " border-subtle ";\n"
      "  -fx-border-width: 1px 0 0 0;\n"
      "}\n"
      ".separator:vertical .line {\n"
      "  -fx-border-color: " border-subtle ";\n"
      "  -fx-border-width: 0 0 0 1px;\n"
      "}\n"))))

(defn- encode-data-uri [^String css-text]
  (let [b64 (.encodeToString (Base64/getEncoder) (.getBytes css-text StandardCharsets/UTF_8))]
    (str "data:text/css;base64," b64)))

(def ^:private cached-uris
  (delay
    (into {}
          (for [d [:fluent :gnome :modern]
                m [:light :dark]]
            [[d m] (encode-data-uri (css d m))]))))

(defn stylesheet-uri
  "`data:text/css;base64,...` stylesheet URI for a design system and colour mode:
    (stylesheet-uri)               -> :fluent :light
    (stylesheet-uri :dark)         -> :fluent :dark
    (stylesheet-uri :gnome)        -> :gnome  :light
    (stylesheet-uri :modern :dark) -> :modern :dark"
  ([] (stylesheet-uri :fluent :light))
  ([spec]
   (cond
     (map? spec) (stylesheet-uri (or (:design spec) :fluent)
                                 (or (:mode spec) (:theme spec) :light))
     (contains? #{:light :dark :system} spec) (stylesheet-uri :fluent spec)
     :else (stylesheet-uri spec :light)))
  ([design theme]
   (let [d (or (normalize-design design) :fluent)
         m (normalize-mode theme)]
     (get @cached-uris [d m]))))

(defn env-design-default
  "Optional opt-in design system from `CLOVIEW_DESIGN` (`fluent`, `gnome`, `modern`) or
  `CLOVIEW_JAVAFX_FLUENT=1`; returns `nil` (stock JavaFX Modena) when unset."
  []
  (let [d (some-> (System/getenv "CLOVIEW_DESIGN") str/trim str/lower-case)
        f (some-> (System/getenv "CLOVIEW_JAVAFX_FLUENT") str/trim str/lower-case)]
    (cond
      (contains? #{"fluent" "gnome" "modern"} d) (keyword d)
      (contains? #{"modena" "none" ""} d) nil
      (contains? #{"1" "true"} f) :fluent
      :else nil)))

(defn resolve-design
  "Effective opt-in design keyword (`:fluent`, `:gnome`, `:modern`), or `nil` when using
  JavaFX's default native Modena stylesheet."
  [opts]
  (cond
    (false? (:fluent? opts)) nil
    (contains? opts :design) (normalize-design (:design opts))
    (true? (:fluent? opts)) :fluent
    :else (env-design-default)))

(defn stylesheets
  "Scene `:stylesheets` vector for `opts` (`{:design :theme :fluent? :stylesheets}`).
  Defaults to `[]` (JavaFX native `Modena`) when `:design` is omitted and `:fluent?` is
  not `true`. Opts into `:fluent`, `:gnome` or `:modern` when specified, and appends any
  custom user `:stylesheets` URIs."
  ([] (stylesheets {}))
  ([opts]
   (let [design (resolve-design opts)
         mode (normalize-mode (:theme opts :light))
         preset (when design [(stylesheet-uri design mode)])
         custom (when-some [xs (seq (:stylesheets opts))] (mapv str xs))]
     (vec (concat preset custom)))))
