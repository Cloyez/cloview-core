;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.theme
  "Dependency-free Fluent-aligned base stylesheet for JavaFX (Modena override).

  Pure JVM data/CSS generation (no JavaFX toolkit classes imported), so stylesheet URIs
  and CSS text can be inspected in headless unit tests without initializing JavaFX.
  Applied to Scene `:stylesheets` by default in `cloview.javafx.app` when `:fluent?` is
  true (`:fluent? false` or `CLOVIEW_JAVAFX_FLUENT=0` opts out to stock Modena)."
  (:require [clojure.string :as str]
            [cloview.core.theme :as core-theme])
  (:import [java.nio.charset StandardCharsets]
           [java.util Base64]))

(set! *warn-on-reflection* true)

(defn normalize-mode
  "Normalize a theme option (:light, :dark, :system) to :light or :dark."
  [theme]
  (case (or theme :light)
    :dark :dark
    (:light :system) :light
    (throw (ex-info "Unknown JavaFX theme (use :light, :dark or :system)" {:theme theme}))))

(defn css
  "Fluent-aligned JavaFX CSS text for `theme` (:light default, :dark, or :system)."
  ([] (css :light))
  ([theme]
   (let [mode (normalize-mode theme)
         dark? (= mode :dark)
         p (core-theme/palette mode)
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
         accent-hover (if dark? "#62AEF7" "#115EA3")
         accent-pressed (if dark? "#3289E0" "#0C4B82")
         accent-faint (if dark? "rgba(71,158,245,0.24)" "rgba(15,108,189,0.20)")
         btn-hover (if dark? "#2E323A" "#F5F7FA")
         btn-pressed (if dark? "#363B44" "#E9ECF2")
         danger (:danger p)
         danger-hover (if dark? "#F7877F" "#A82417")
         scroll-thumb (if dark? "rgba(255,255,255,0.24)" "rgba(26,29,35,0.24)")
         scroll-thumb-hover (if dark? "rgba(255,255,255,0.40)" "rgba(26,29,35,0.40)")]
     (str
      "/* Cloview Fluent-aligned base stylesheet (" (name mode) ") */\n"
      ".root {\n"
      "  -fx-base: " surface ";\n"
      "  -fx-background: " canvas ";\n"
      "  -fx-control-inner-background: " surface ";\n"
      "  -fx-control-inner-background-alt: " subtle ";\n"
      "  -fx-accent: " accent ";\n"
      "  -fx-default-button: " accent ";\n"
      "  -fx-focus-color: " accent ";\n"
      "  -fx-faint-focus-color: " accent-faint ";\n"
      "  -fx-text-background-color: " text-primary ";\n"
      "  -fx-text-base-color: " text-primary ";\n"
      "  -fx-mid-text-color: " text-secondary ";\n"
      "  -fx-light-text-color: #FFFFFF;\n"
      "  -fx-dark-text-color: " text-primary ";\n"
      "}\n"
      ".button, .toggle-button {\n"
      "  -fx-background-color: " surface ";\n"
      "  -fx-text-fill: " text-primary ";\n"
      "  -fx-border-color: " border-strong ";\n"
      "  -fx-border-width: 1px;\n"
      "  -fx-background-radius: 6px;\n"
      "  -fx-border-radius: 6px;\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-padding: 6px 14px 6px 14px;\n"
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
      ".button.cloview-btn-primary:hover {\n"
      "  -fx-background-color: " accent-hover ";\n"
      "}\n"
      ".button.cloview-btn-primary:pressed {\n"
      "  -fx-background-color: " accent-pressed ";\n"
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
      "  -fx-background-radius: 6px;\n"
      "  -fx-border-radius: 6px;\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-highlight-fill: " accent ";\n"
      "  -fx-highlight-text-fill: #FFFFFF;\n"
      "}\n"
      ".text-field {\n"
      "  -fx-padding: 6px 10px 6px 10px;\n"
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
      "  -fx-background-color: " surface ";\n"
      "  -fx-border-color: " border-strong ";\n"
      "  -fx-border-width: 1px;\n"
      "  -fx-background-radius: 6px;\n"
      "  -fx-border-radius: 6px;\n"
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
      "  -fx-background-radius: 6px;\n"
      "  -fx-border-radius: 6px;\n"
      "}\n"
      ".check-box .box {\n"
      "  -fx-background-color: " surface ";\n"
      "  -fx-border-color: " border-strong ";\n"
      "  -fx-border-width: 1px;\n"
      "  -fx-background-radius: 4px;\n"
      "  -fx-border-radius: 4px;\n"
      "  -fx-background-insets: 0;\n"
      "}\n"
      ".check-box:selected .box {\n"
      "  -fx-background-color: " accent ";\n"
      "  -fx-border-color: " accent ";\n"
      "}\n"
      ".check-box:selected .mark {\n"
      "  -fx-background-color: #FFFFFF;\n"
      "}\n"
      ".tab-pane > .tab-header-area > .tab-header-background {\n"
      "  -fx-background-color: " subtle ";\n"
      "  -fx-border-color: transparent transparent " border-subtle " transparent;\n"
      "  -fx-border-width: 0 0 1px 0;\n"
      "}\n"
      ".tab-pane > .tab-header-area > .headers-region > .tab {\n"
      "  -fx-background-color: transparent;\n"
      "  -fx-background-insets: 0;\n"
      "  -fx-background-radius: 6px 6px 0 0;\n"
      "  -fx-padding: 6px 14px 6px 14px;\n"
      "}\n"
      ".tab-pane > .tab-header-area > .headers-region > .tab:selected {\n"
      "  -fx-background-color: " surface ";\n"
      "  -fx-border-color: transparent transparent " accent " transparent;\n"
      "  -fx-border-width: 0 0 2px 0;\n"
      "}\n"
      ".tab-pane:focused > .tab-header-area > .headers-region > .tab:selected .focus-indicator {\n"
      "  -fx-border-color: transparent;\n"
      "}\n"
      ".progress-bar > .track {\n"
      "  -fx-background-color: " subtle ";\n"
      "  -fx-background-radius: 4px;\n"
      "  -fx-background-insets: 0;\n"
      "}\n"
      ".progress-bar > .bar {\n"
      "  -fx-background-color: " accent ";\n"
      "  -fx-background-radius: 4px;\n"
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
      "  -fx-pref-width: 16px;\n"
      "  -fx-pref-height: 16px;\n"
      "}\n"
      ".scroll-pane {\n"
      "  -fx-background-color: transparent;\n"
      "  -fx-background-insets: 0;\n"
      "}\n"
      ".scroll-pane > .viewport {\n"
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
  (delay {:light (encode-data-uri (css :light))
          :dark  (encode-data-uri (css :dark))}))

(defn stylesheet-uri
  "`data:text/css;base64,...` stylesheet URI for `theme` (:light default, :dark, :system)."
  ([] (stylesheet-uri :light))
  ([theme]
   (get @cached-uris (normalize-mode theme))))

(defn env-fluent-default
  "Default Fluent flag from `CLOVIEW_JAVAFX_FLUENT` (true unless \"0\" or \"false\")."
  []
  (let [v (some-> (System/getenv "CLOVIEW_JAVAFX_FLUENT") str/trim str/lower-case)]
    (not (or (= v "0") (= v "false")))))

(defn stylesheets
  "Scene `:stylesheets` vector for `opts` ({:fluent? :theme}).
  Fluent is enabled by default (`:fluent? true`, `:theme :light`); `:fluent? false`
  returns `[]` (classic Modena opt-out; non-Fluent visual styles are not maintained)."
  ([] (stylesheets {}))
  ([opts]
   (let [fluent? (if (contains? opts :fluent?)
                   (boolean (:fluent? opts))
                   (env-fluent-default))]
     (if fluent?
       [(stylesheet-uri (:theme opts :light))]
       []))))
