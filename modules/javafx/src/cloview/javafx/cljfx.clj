;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.cljfx
  "Canonical tree -> cljfx description: a pure data -> data translation.

  cljfx does the diffing and the JavaFX mutations. This namespace never loads cljfx or
  JavaFX: custom cljfx types are referenced by keyword (:cloview/scroll-pane,
  :cloview/text-field, :cloview/split-pane, :cloview/tab-pane, :cloview/native,
  :cloview/let-refs) and resolved by `cloview.javafx.lifecycles/type->lifecycle`. That
  keeps every mapping snapshot-testable without a display.

  Events become cljfx map events {::event handler ::kind payload-kind ...};
  `cloview.javafx.app/map-event-handler` turns the JavaFX event into the canonical payload.

  Extension: `->desc` is a multimethod on the canonical tag; host-specific or user
  components add a method (see history/STAGE_2_1_DESIGN.md §6)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [cloview.core.color :as color]
            [cloview.core.style :as style]
            [cloview.core.theme :as core-theme]
            [cloview.core.tree :as t])
  (:import [java.util IdentityHashMap]))

(set! *warn-on-reflection* true)

(def ^:dynamic *design-spec*
  "Active design/mode context (`{:design :fluent :mode :light}` by default, plus optional
  `:stylesheets` and `:scene-fill` for off-tree modal scenes) bound by
  `cloview.javafx.app` when translating views."
  {:design :fluent :mode :light})

(def ^:private ^:dynamic *raw-prev* nil)
(def ^:private ^:dynamic *raw-next* nil)
(def ^:private ^:dynamic *keyed-prev* nil)
(def ^:private ^:dynamic *keyed-next* nil)
(def ^:private ^:dynamic *slot-prev* nil)
(def ^:private ^:dynamic *slot-next* nil)

(def max-size Double/MAX_VALUE)

;; ---------------------------------------------------------------------------
;; Events

(defn- events
  "Event props with nil handlers removed: cljfx cannot coerce nil into an EventHandler /
  ChangeListener, so absent handlers must be absent keys."
  [m]
  (into {} (remove (comp nil? val)) m))

(defn ev
  "cljfx map-event for `handler` (data vector or fn) with payload kind `kind`."
  ([handler kind] (ev handler kind nil))
  ([handler kind extra]
   (when (some? handler)
     (merge {::event handler ::kind kind} extra))))

(defn context-menu-desc
  "cljfx `:context-menu` description for a canonical `:context-menu` items vector, or nil."
  [items]
  (when (seq items)
    {:fx/type :context-menu
     :items (mapv (fn [item]
                    (if (or (:divider? item) (:separator? item))
                      {:fx/type :separator-menu-item}
                      (cond-> {:fx/type :menu-item
                               :text (str (:label item ""))
                               :disable (boolean (:disabled? item))}
                        (:test-id item) (assoc :id (str (:test-id item)))
                        (:on-press item) (assoc :on-action (ev (:on-press item) :none)))))
                  items)}))

(defn- with-control-context-menu [desc props]
  (if-some [cm (context-menu-desc (:context-menu props))]
    (assoc desc :context-menu cm)
    desc))

(defn- with-region-context-menu [desc props]
  (if (seq (:context-menu props))
    (assoc desc :on-context-menu-requested
           {::event nil
            ::kind :context-menu
            ::items (vec (:context-menu props))
            ::consume? true})
    desc))

;; ---------------------------------------------------------------------------
;; Style -> JavaFX CSS

(defn- css-decl [k v] (str k ": " v ";"))

(defn- num-css [d]
  (let [d (double d)]
    (str (if (== d (Math/rint d)) (long d) d))))

(defn- px [d] (str (num-css d) "px"))

(defn- shadow-css [{:keys [radius offset-x offset-y color]}]
  (let [r (min 127.0 (max 0.0 (double radius)))]
    (str "dropshadow(gaussian, " (color/css-rgba color) ", "
         (num-css r) ", 0, " (num-css offset-x) ", " (num-css offset-y) ")")))

(def ^:private cursor-map
  {:default :default
   :pointer :hand
   :crosshair :crosshair
   :text :text
   :wait :wait
   :ew-resize :h-resize
   :ns-resize :v-resize})

(defn- insets-css [{:keys [top right bottom left]}]
  (str/join " " (map px [top right bottom left])))

(defn font-weight-css [w]
  (case (long w) 400 "normal" 700 "bold" (str (long w))))

(defn text-css
  "JavaFX CSS for the text part of a normalized style (Labeled / Text controls)."
  [nstyle]
  (str/join " "
            (cond-> []
              (:color nstyle) (conj (css-decl "-fx-text-fill" (color/css-rgba (:color nstyle))))
              (:font-size nstyle) (conj (css-decl "-fx-font-size" (px (:font-size nstyle))))
              (:font-weight nstyle) (conj (css-decl "-fx-font-weight" (font-weight-css (:font-weight nstyle))))
              (:font-family nstyle) (conj (css-decl "-fx-font-family" (str "\"" (:font-family nstyle) "\"")))
              (:italic? nstyle) (conj (css-decl "-fx-font-style" "italic")))))

(defn box-css
  "JavaFX CSS for the box part (background, border, radius, opacity)."
  [nstyle]
  (let [radius (:radius nstyle)]
    (str/join " "
              (cond-> []
                (:background nstyle) (conj (css-decl "-fx-background-color" (color/css-rgba (:background nstyle))))
                (and radius (:background nstyle)) (conj (css-decl "-fx-background-radius" (px radius)))
                (:border-width nstyle) (conj (css-decl "-fx-border-width" (px (:border-width nstyle)))
                                             (css-decl "-fx-border-color" (color/css-rgba (:border-color nstyle))))
                (and radius (:border-width nstyle)) (conj (css-decl "-fx-border-radius" (px radius)))
                (:shadow nstyle) (conj (css-decl "-fx-effect" (shadow-css (:shadow nstyle))))
                (:opacity nstyle) (conj (css-decl "-fx-opacity" (str (:opacity nstyle))))))))

(defn- join-css [& parts]
  (let [s (str/join " " (remove str/blank? parts))]
    (when-not (str/blank? s) s)))

(defn- host-css [nstyle]
  (let [h (:host-style nstyle)] (when (string? h) h)))

(defn- size-props [nstyle]
  (cond-> {}
    (:width nstyle) (assoc :pref-width (:width nstyle) :min-width (:width nstyle) :max-width (:width nstyle))
    (:height nstyle) (assoc :pref-height (:height nstyle) :min-height (:height nstyle) :max-height (:height nstyle))
    (:min-width nstyle) (assoc :min-width (:min-width nstyle))
    (:max-width nstyle) (assoc :max-width (:max-width nstyle))
    (:min-height nstyle) (assoc :min-height (:min-height nstyle))
    (:max-height nstyle) (assoc :max-height (:max-height nstyle))))

(defn- insets-map [{:keys [top right bottom left]}]
  {:top top :right right :bottom bottom :left left})

(defn- common
  "Props shared by every node: id, disable, cursor, style (css), sizes."
  [props nstyle css]
  (cond-> (size-props nstyle)
    (:test-id props) (assoc :id (str (:test-id props)))
    (:disabled? props) (assoc :disable true)
    (:cursor nstyle) (assoc :cursor (get cursor-map (:cursor nstyle) :default))
    css (assoc :style css)))

;; ---------------------------------------------------------------------------
;; Alignment helpers

(defn- h-part [a] (case a (:start nil :stretch) "left" :center "center" :end "right" "left"))
(defn- v-part [j] (case j (:start nil :space-between) "top" :center "center" :end "bottom" "top"))

(defn- pos-kw
  "JavaFX Pos keyword from vertical/horizontal parts."
  [v h]
  (if (and (= v "center") (= h "center"))
    :center
    (keyword (str v "-" h))))

(def ^:private align9
  {:top-left :top-left :top :top-center :top-right :top-right
   :left :center-left :center :center :right :center-right
   :bottom-left :bottom-left :bottom :bottom-center :bottom-right :bottom-right})

;; ---------------------------------------------------------------------------
;; Translation

(defmulti ->desc
  "Canonical node -> cljfx description."
  :tag)

(defmethod ->desc :default [node]
  (throw (ex-info (str "No cljfx adapter for " (:tag node)
                       " — add (defmethod cloview.javafx.cljfx/->desc " (:tag node) " ...)")
                  {:tag (:tag node)})))

(defn- node->desc
  "Translate canonical `node` to a cljfx description, reusing the previous frame's
  exact `identical?` description map in O(1) when `translate-cached` is active.
  `:ui/modal` reads `:stylesheets` from `*design-spec*`, so modal roots themselves
  re-evaluate their shallow wrapper while still caching their content subtree."
  [node]
  (when (some? node)
    (if (and (some? *raw-next*) (not= :ui/modal (:tag node)))
      (let [^IdentityHashMap nxt *raw-next*]
        (if-some [hit (or (.get nxt node)
                          (when-some [^IdentityHashMap prv *raw-prev*]
                            (.get prv node)))]
          (do (.put nxt node hit) hit)
          (let [d (->desc node)]
            (.put nxt node d)
            d)))
      (->desc node))))

(defn translate
  "Hiccup/node -> cljfx description (nil for nil)."
  [view]
  (some-> (t/normalize view) node->desc))

(defn make-translation-cache
  "Create a per-renderer IdentityHashMap pointer cache for `translate-cached`."
  []
  (atom {:spec nil
         :raw (IdentityHashMap.)
         :keyed (IdentityHashMap.)
         :slot (IdentityHashMap.)}))

(defn translate-cached
  "Translate `view` (hiccup or normalized node) into a cljfx description while reusing
  exact `identical?` description maps from the previous frame in O(1) whenever canonical
  subtree pointers are `identical?` under the same design/mode."
  [cache-atom view]
  (let [spec-key (dissoc *design-spec* :stylesheets)]
    (if (nil? view)
      (do (reset! cache-atom {:spec spec-key
                              :raw (IdentityHashMap.)
                              :keyed (IdentityHashMap.)
                              :slot (IdentityHashMap.)})
          nil)
      (let [prev @cache-atom
            same-spec? (= (:spec prev) spec-key)
            raw-next (IdentityHashMap.)
            keyed-next (IdentityHashMap.)
            slot-next (IdentityHashMap.)]
        (binding [*raw-prev* (when same-spec? (:raw prev))
                  *raw-next* raw-next
                  *keyed-prev* (when same-spec? (:keyed prev))
                  *keyed-next* keyed-next
                  *slot-prev* (when same-spec? (:slot prev))
                  *slot-next* slot-next]
          (let [desc (some-> (t/normalize view) node->desc)]
            (reset! cache-atom {:spec spec-key
                                :raw raw-next
                                :keyed keyed-next
                                :slot slot-next})
            desc))))))

(defn- cached-slot-desc [node slot-ctx build-fn]
  (if-some [^IdentityHashMap snxt *slot-next*]
    (let [hit (or (when-some [e (.get snxt node)]
                    (when (= slot-ctx (first e)) e))
                  (when-some [^IdentityHashMap sprv *slot-prev*]
                    (when-some [e (.get sprv node)]
                      (when (= slot-ctx (first e)) e))))]
      (if (some? hit)
        (do (.put snxt node hit) (second hit))
        (let [d (build-fn)]
          (.put snxt node [slot-ctx d])
          d)))
    (build-fn)))

(defn- child->desc
  "Description of a node placed in a :children list. The canonical :key becomes cljfx's
  :fx/key, so keyed reordering moves JavaFX nodes instead of re-creating them — the same
  identity rule as the WPF reconciler and Flutter's ValueKey. (:fx/key is only valid
  inside collections, so single-child props such as :content use plain `node->desc`.)"
  [node]
  (if (some? (:key node))
    (if-some [^IdentityHashMap knxt *keyed-next*]
      (if-some [hit (or (.get knxt node)
                        (when-some [^IdentityHashMap kprv *keyed-prev*]
                          (.get kprv node)))]
        (do (.put knxt node hit) hit)
        (let [d (assoc (node->desc node) :fx/key (:key node))]
          (.put knxt node d)
          d))
      (assoc (node->desc node) :fx/key (:key node)))
    (node->desc node)))

(defn- stretchable? [desc]
  ;; controls whose max size defaults to their pref size and must be told to stretch
  (contains? #{:button :label :check-box :combo-box :toggle-button
               :progress-bar :cloview/slider :cloview/text-area :cloview/selectable-text}
             (:fx/type desc)))

(defn- stretchable-x? [desc]
  (or (stretchable? desc)
      (and (= :separator (:fx/type desc)) (= :horizontal (:orientation desc :horizontal)))))

(defn- stretchable-y? [desc]
  (or (stretchable? desc)
      (and (= :separator (:fx/type desc)) (= :vertical (:orientation desc)))))

(defn- flex-children
  "Children of a v-box/h-box with grow, margin and cross-axis stretch applied."
  [parent-tag props children]
  (let [vertical? (= parent-tag :ui/column)
        stretch? (= :stretch (:align props (t/default-align parent-tag)))
        slot-ctx [parent-tag stretch?]
        grow-key (if vertical? :v-box/vgrow :h-box/hgrow)
        margin-key (if vertical? :v-box/margin :h-box/margin)]
    (mapv (fn [child]
            (cached-slot-desc
             child
             slot-ctx
             (fn []
               (let [d (child->desc child)
                     g (t/effective-grow parent-tag child)
                     margin (:margin (style/normalize (get-in child [:props :style])))]
                 (cond-> d
                   (pos? g) (assoc grow-key :always)
                   margin (assoc margin-key (insets-map margin))
                   (and stretch? vertical? (stretchable-x? d) (not (:max-width d))) (assoc :max-width max-size)
                   (and stretch? (not vertical?) (stretchable-y? d) (not (:max-height d))) (assoc :max-height max-size)
                   (and (pos? g) vertical? (stretchable-y? d)) (assoc :max-height max-size)
                   (and (pos? g) (not vertical?) (stretchable-x? d)) (assoc :max-width max-size))))))
          children)))

(defn- flex [fx-type {:keys [tag props children]}]
  (let [ns (style/normalize (:style props))
        vertical? (= tag :ui/column)
        align (:align props (t/default-align tag))
        justify (:justify props :start)
        pos (if vertical?
              (pos-kw (v-part justify) (h-part align))
              (pos-kw (case align (:start :stretch) "top" :center "center" :end "bottom" "top")
                      (case justify :center "center" :end "right" "left")))]
    (-> (cond-> (merge (common props ns (join-css (box-css ns) (host-css ns)))
                       {:fx/type fx-type
                        :spacing (double (:gap props 0))
                        :alignment pos
                        :children (flex-children tag props children)})
          vertical? (assoc :fill-width (= align :stretch))
          (not vertical?) (assoc :fill-height (= align :stretch))
          (:padding ns) (assoc :padding (insets-map (:padding ns))))
        (with-region-context-menu props))))

(defmethod ->desc :ui/column [node] (flex :v-box node))
(defmethod ->desc :ui/row [node] (flex :h-box node))

(defn- fr-weight [track]
  (when (map? track)
    (let [w (:fr track)]
      (when (and (number? w) (pos? (double w)))
        (double w)))))

(defn- track->constraints [kind track]
  (let [[size-key grow-key] (if (= kind :column) [:pref-width :hgrow] [:pref-height :vgrow])
        fx-type (if (= kind :column) :column-constraints :row-constraints)]
    (cond
      (number? track) {:fx/type fx-type size-key (double track) (if (= kind :column) :min-width :min-height) (double track)}
      (and (map? track) (:fr track)) (cond-> {:fx/type fx-type grow-key :always}
                                       (= kind :column) (assoc :fill-width true))
      :else {:fx/type fx-type})))

(defn- column-constraints [cols]
  (if (and (seq cols) (every? fr-weight cols))
    (let [weights (mapv fr-weight cols)
          total-fr (double (reduce + 0.0 weights))]
      (mapv (fn [w]
              {:fx/type :column-constraints
               :percent-width (* 100.0 (/ (double w) total-fr))
               :fill-width true})
            weights))
    (mapv #(track->constraints :column %) cols)))

(defmethod ->desc :ui/grid [{:keys [props children]}]
  (let [ns (style/normalize (:style props))
        gap (double (:gap props 0))]
    (-> (cond-> (merge (common props ns (join-css (box-css ns) (host-css ns)))
                       {:fx/type :grid-pane
                        :hgap gap
                        :vgap gap
                        :children (mapv (fn [c]
                                      (cached-slot-desc
                                       c
                                       :ui/grid
                                       (fn []
                                         (let [p (:props c)
                                               d (child->desc c)]
                                           (cond-> d
                                             ;; grid children fill their cell's width, as on WPF and
                                             ;; Flutter (canonical layout rule, docs §4)
                                             (and (stretchable? d) (not (:max-width d))) (assoc :max-width max-size)
                                             true (assoc :grid-pane/row (int (:grid/row p 0))
                                                         :grid-pane/column (int (:grid/col p 0)))
                                             (:grid/row-span p) (assoc :grid-pane/row-span (int (:grid/row-span p)))
                                             (:grid/col-span p) (assoc :grid-pane/column-span (int (:grid/col-span p))))))))
                                    children)})
      (seq (:columns props)) (assoc :column-constraints (column-constraints (:columns props)))
      (seq (:rows props)) (assoc :row-constraints (mapv #(track->constraints :row %) (:rows props)))
      (:padding ns) (assoc :padding (insets-map (:padding ns))))
        (with-region-context-menu props))))

(defmethod ->desc :ui/wrap [{:keys [props children]}]
  ;; FlowPane: children flow left to right and wrap at the available width
  (let [ns (style/normalize (:style props))
        gap (double (:gap props 0))]
    (-> (cond-> (merge (common props ns (join-css (box-css ns) (host-css ns)))
                       {:fx/type :flow-pane
                        :hgap gap
                        :vgap (double (:run-gap props gap))
                        :children (mapv child->desc children)})
          (:padding ns) (assoc :padding (insets-map (:padding ns))))
        (with-region-context-menu props))))

(defmethod ->desc :ui/scroll [{:keys [props children]}]
  (let [ns (style/normalize (:style props))
        dir (:direction props :vertical)]
    (-> (merge (common props ns (join-css (box-css ns) (host-css ns)))
               {:fx/type :cloview/scroll-pane
                :fit-to-width (= dir :vertical)
                :fit-to-height (= dir :horizontal)
                :hbar-policy (if (= dir :vertical) :never :as-needed)
                :vbar-policy (if (= dir :horizontal) :never :as-needed)
                :content (node->desc (first children))})
        (with-control-context-menu props))))

(defmethod ->desc :ui/box [{:keys [props children]}]
  (let [ns (style/normalize (:style props))]
    (-> (cond-> (merge (common props ns (join-css (box-css ns) (host-css ns)))
                       {:fx/type :stack-pane
                        :alignment :top-left
                        :children (mapv child->desc children)})
          (:padding ns) (assoc :padding (insets-map (:padding ns))))
        (with-region-context-menu props))))

(defmethod ->desc :ui/align [{:keys [props children]}]
  (let [ns (style/normalize (:style props))]
    (-> (merge (common props ns (join-css (box-css ns) (host-css ns)))
               {:fx/type :stack-pane
                :alignment (get align9 (:align props :center) :center)
                :children (mapv child->desc children)})
        (with-region-context-menu props))))

(defmethod ->desc :ui/spacer [{:keys [props]}]
  (merge (common props {} nil)
         {:fx/type :region :min-width 0.0 :min-height 0.0}))

(defn- text-alignment [nstyle]
  (case (:text-align nstyle) :center :center :end :center-right :center-left))

(def ^:private selectable-text-base-css
  "-fx-background-color: transparent; -fx-background-insets: 0; -fx-border-width: 0; -fx-padding: 0;")

(defmethod ->desc :ui/text [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        txt (str (:text props ""))]
    (if (:selectable? props)
      (let [pad-css (when (:padding ns) (css-decl "-fx-padding" (insets-css (:padding ns))))
            css (join-css selectable-text-base-css (text-css ns) (box-css ns) pad-css (host-css ns))]
        (if (:wrap? props)
          (-> (merge (common props ns css)
                     {:fx/type :cloview/text-area
                      :text txt
                      :wrap-text true
                      :editable false
                      :focus-traversable false
                      :pref-row-count (int (max 1 (count (str/split-lines txt))))})
              (with-control-context-menu props))
          (-> (merge (common props ns css)
                     {:fx/type :cloview/selectable-text
                      :text txt
                      :editable false
                      :focus-traversable false
                      :alignment (text-alignment ns)
                      :cloview/auto-width? (and (nil? (:width ns)) (nil? (:min-width ns)))})
              (with-control-context-menu props))))
      (-> (cond-> (merge (common props ns (join-css (text-css ns) (box-css ns) (host-css ns)))
                         {:fx/type :label
                          :text txt
                          :alignment (text-alignment ns)})
            (:wrap? props) (assoc :wrap-text true)
            (:padding ns) (assoc :padding (insets-map (:padding ns))))
          (with-control-context-menu props)))))

(defn button-variant-style
  "Base canonical style map for `:ui/button` `:variant` (`:primary`, `:secondary`, `:subtle`,
  `:danger`), or nil when omitted."
  ([variant] (button-variant-style *design-spec* variant))
  ([design-spec variant]
   (core-theme/button-variant-style design-spec variant)))

(defmethod ->desc :ui/button [{:keys [props]}]
  (let [variant (:variant props)
        explicit-design (:design props)
        spec (if (some? explicit-design)
               (assoc *design-spec* :design explicit-design)
               *design-spec*)
        ;; Validate :variant even when Scene CSS provides the visual tokens; fall back to
        ;; inline variant styles only when :design explicitly differs from *design-spec*.
        vstyle (button-variant-style spec variant)
        cross-design? (and (some? variant)
                           (some? explicit-design)
                           (not= explicit-design (:design *design-spec*)))
        ns (style/normalize (if cross-design?
                              (merge vstyle (:style props))
                              (:style props)))
        radius-only-css (when (and (some? (:radius ns))
                                   (nil? (:background ns))
                                   (nil? (:border-width ns)))
                          (str (css-decl "-fx-background-radius" (px (:radius ns)))
                               " "
                               (css-decl "-fx-border-radius" (px (:radius ns)))))]
    (-> (cond-> (merge (common props ns (join-css (text-css ns) (box-css ns) radius-only-css (host-css ns)))
                       {:fx/type :button
                        :text (str (:label props ""))}
                       (events {:on-action (ev (:on-press props) :none)}))
          (and (nil? (:width ns)) (nil? (:min-width ns))) (assoc :min-width Double/NEGATIVE_INFINITY)
          variant (assoc :style-class ["button" (str "cloview-btn-" (name variant))]))
        (with-control-context-menu props))))

(defmethod ->desc :ui/text-input [{:keys [props]}]
  (let [ns (style/normalize (:style props))]
    (-> (cond-> (merge (common props ns (join-css (text-css ns) (box-css ns) (host-css ns)))
                       {:fx/type (if (:password? props) :password-field :cloview/text-field)
                        :prompt-text (str (:placeholder props ""))}
                       ;; :cloview/on-text-edited ignores programmatic writes (no echo);
                       ;; password fields use the stock listener.
                       (events {(if (:password? props) :on-text-changed :cloview/on-text-edited)
                                (ev (:on-change props) :string)
                                :on-action (ev (:on-submit props) :submit-text)}))
          (contains? props :value) (assoc :text (str (:value props ""))))
        (with-control-context-menu props))))

(defmethod ->desc :ui/text-area [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        rows (int (max 1 (long (:rows props 4))))
        wrap? (if (contains? props :wrap?) (boolean (:wrap? props)) true)]
    (-> (cond-> (merge (common props ns (join-css (text-css ns) (box-css ns) (host-css ns)))
                       {:fx/type :cloview/text-area
                        :prompt-text (str (:placeholder props ""))
                        :pref-row-count rows
                        :wrap-text wrap?
                        :editable (not (boolean (:read-only? props false)))}
                       (events {:cloview/on-text-edited (ev (:on-change props) :string)}))
          (contains? props :value) (assoc :text (str (:value props ""))))
        (with-control-context-menu props))))

(defmethod ->desc :ui/progress [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        indet? (boolean (:indeterminate? props))
        progress (if indet?
                   -1.0
                   (let [v (double (:value props 0.0))]
                     (max 0.0 (min 1.0 v))))]
    (-> (merge (common props ns (join-css (box-css ns) (host-css ns)))
               {:fx/type :progress-bar
                :progress progress})
        (with-control-context-menu props))))

(defmethod ->desc :ui/slider [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        lo (double (:min props 0.0))
        hi (double (:max props 100.0))
        v (double (:value props 0.0))
        step (:step props)
        step-val (when (and (number? step) (pos? (double step))) (double step))]
    (-> (cond-> (merge (common props ns (join-css (box-css ns) (host-css ns)))
                       {:fx/type :cloview/slider
                        :min lo
                        :max hi
                        :value v}
                       (events {:cloview/on-value-edited (ev (:on-change props) :value)}))
          step-val (assoc :block-increment step-val
                          :major-tick-unit step-val
                          :minor-tick-count 0
                          :snap-to-ticks true))
        (with-control-context-menu props))))

(defmethod ->desc :ui/divider [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        orient (if (= :vertical (:orientation props)) :vertical :horizontal)]
    (merge (common props ns (join-css (box-css ns) (host-css ns)))
           {:fx/type :separator
            :orientation orient})))

(defn- toggle [{:keys [props]}]
  (let [ns (style/normalize (:style props))]
    (-> (merge (common props ns (join-css (text-css ns) (host-css ns)))
               {:fx/type :check-box
                :text (str (:label props ""))
                :selected (boolean (:checked props))}
               (events {:on-selected-changed (ev (:on-toggle props) :boolean)}))
        (with-control-context-menu props))))

(defmethod ->desc :ui/checkbox [node] (toggle node))

(defmethod ->desc :ui/switch [node]
  ;; JavaFX has no core switch control: a check-box with a style class (documented).
  (assoc (toggle node) :style-class ["check-box" "cloview-switch"]))

(defmethod ->desc :ui/toggle [{:keys [props] :as node}]
  ;; filter chip: a ToggleButton (pressed = checked; JavaFX exposes the state to
  ;; accessibility as a toggle button, not by colour alone)
  (let [ns (style/normalize (:style props))]
    (cond-> (assoc (toggle node) :fx/type :toggle-button)
      (and (nil? (:width ns)) (nil? (:min-width ns)))
      (assoc :min-width Double/NEGATIVE_INFINITY))))

(defn option-label [opt] (str (:label opt (:value opt))))

(defmethod ->desc :ui/select [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        options (:options props [])
        labels (mapv option-label options)
        label->value (zipmap labels (map :value options))
        selected (some #(when (= (:value %) (:value props)) (option-label %)) options)]
    (-> (cond-> (merge (common props ns (join-css (text-css ns) (host-css ns)))
                       {:fx/type :combo-box
                        :items labels
                        :value selected}
                       (events {:on-value-changed (ev (:on-select props) :select {::options label->value})}))
          (:placeholder props) (assoc :prompt-text (str (:placeholder props))))
        (with-control-context-menu props))))

(defn image-url
  "URL string for a canonical image :src ({:url} {:file} {:asset}), or nil."
  [src]
  (cond
    (nil? src) nil
    (string? src) src
    (:url src) (str (:url src))
    (:file src) (str (.toURI (io/file (:file src))))
    (:asset src) (some-> (io/resource (str (:asset src))) str)
    :else nil))

(defmethod ->desc :ui/image [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        src (:src props)
        fit (:fit props :contain)]
    (cond-> (merge (dissoc (common props ns (join-css (box-css ns) (host-css ns)))
                           :pref-width :pref-height :min-width :min-height :max-width :max-height)
                   {:fx/type :cloview/image-view
                    :preserve-ratio (not= fit :fill)
                    :smooth true}
                   (events {:cloview/on-image-error (ev (:on-error props) :value)}))
      (contains? props :src) (assoc :cloview/image-src src)
      (:width ns) (assoc :fit-width (:width ns))
      (:height ns) (assoc :fit-height (:height ns)))))

(defmethod ->desc :ui/interactive-plot [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        cm (:coordmap props)
        w (double (or (:width props) (:width ns) (:width cm) 640.0))
        h (double (or (:height props) (:height ns) (:height cm) 400.0))
        ns-sized (assoc ns :width w :height h)
        design (or (:design props) (:design *design-spec*) :fluent)
        theme (or (:theme props) (:mode *design-spec*) :light)
        show-crosshair? (if (contains? props :show-crosshair?)
                          (boolean (:show-crosshair? props))
                          (if (contains? props :hovered?)
                            (boolean (:hovered? props))
                            true))
        show-axis-guides? (if (contains? props :show-axis-guides?)
                            (boolean (:show-axis-guides? props))
                            true)
        show-tooltip? (if (contains? props :show-tooltip?)
                        (boolean (:show-tooltip? props))
                        true)
        base (common props ns-sized (join-css (box-css ns-sized) (host-css ns-sized)))]
    (merge (cond-> base
             (and (not (:cursor ns)) (seq (:panels cm)))
             (assoc :cursor :crosshair))
           {:fx/type :cloview/interactive-plot
            :cloview/plot-spec {:width w
                                :height h
                                :fit (:fit props :fill)
                                :has-src? (contains? props :src)
                                :src (:src props)
                                :coordmap cm
                                :brush (:brush props :x)
                                :controlled-selection? (contains? props :selection)
                                :selection (:selection props)
                                :show-crosshair? show-crosshair?
                                :show-axis-guides? show-axis-guides?
                                :show-tooltip? show-tooltip?
                                :design design
                                :theme theme
                                :explicit-cursor? (some? (:cursor ns))}}
           (events {:cloview/on-plot-brush (ev (:on-brush props) :value)
                    :cloview/on-plot-click (ev (:on-click props) :value)
                    :cloview/on-plot-hover (ev (:on-hover props) :value)
                    :cloview/on-image-error (ev (:on-error props) :value)}))))

(defn- webview-bg-css [props ns]
  (let [raw (or (:background props)
                (:background ns)
                (:bg-surface (core-theme/palette (:design *design-spec*) (:mode *design-spec*))))]
    (if-some [parsed (color/parse raw)]
      (color/css-rgba parsed)
      (str (or raw "#ffffff")))))

(defmethod ->desc :ui/webview [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        ns-sized (cond-> ns
                   (some? (:width props)) (assoc :width (double (:width props)))
                   (some? (:height props)) (assoc :height (double (:height props))))]
    (merge (common props ns-sized (join-css (box-css ns-sized) (host-css ns-sized)))
           {:fx/type :cloview/webview
            :cloview/webview-spec {:has-src? (contains? props :src)
                                   :src (:src props)
                                   :background (webview-bg-css props ns-sized)
                                   :init-script (:init-script props)
                                   :has-bridge-data? (contains? props :bridge-data)
                                   :bridge-data (:bridge-data props)}}
           (events {:cloview/on-web-message (ev (:on-message props) :value)
                    :cloview/on-web-load (ev (:on-load props) :value)
                    :cloview/on-web-error (ev (:on-error props) :value)}))))

(defn- resolve-host-theme [props]
  (let [d (:design props (:design *design-spec* :fluent))
        eff-d (if (contains? core-theme/active-designs d) d :fluent)
        raw-t (or (:theme props) (:mode *design-spec*) :light)
        eff-t (core-theme/normalize-mode (if (keyword? raw-t) raw-t (:mode raw-t :light)))]
    [eff-d eff-t]))

(defmethod ->desc :ui/markdown-view [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        ns-sized (cond-> ns
                   (some? (:width props)) (assoc :width (double (:width props)))
                   (some? (:height props)) (assoc :height (double (:height props))))
        [design theme] (resolve-host-theme props)
        allow-html? (if (contains? props :allow-html?) (boolean (:allow-html? props)) true)
        math? (if (contains? props :math?) (boolean (:math? props)) true)]
    (merge (common props ns-sized (join-css (box-css ns-sized) (host-css ns-sized)))
           {:fx/type :cloview/markdown-view
            :cloview/markdown-spec {:has-markdown? (contains? props :markdown)
                                    :markdown (:markdown props)
                                    :has-src? (contains? props :src)
                                    :src (:src props)
                                    :allow-html? allow-html?
                                    :math? math?
                                    :base-dir (:base-dir props)
                                    :design design
                                    :theme theme}}
           (events {:cloview/on-md-citation-click (ev (:on-citation-click props) :value)
                    :cloview/on-md-link-click (ev (:on-link-click props) :value)
                    :cloview/on-md-copy-code (ev (:on-copy-code props) :value)
                    :cloview/on-md-load (ev (:on-load props) :value)
                    :cloview/on-md-error (ev (:on-error props) :value)}))))

(defmethod ->desc :ui/stream-view [{:keys [props]}]
  (let [ns (style/normalize (:style props))
        ns-sized (cond-> ns
                   (some? (:width props)) (assoc :width (double (:width props)))
                   (some? (:height props)) (assoc :height (double (:height props))))
        [design theme] (resolve-host-theme props)
        fmt (case (:format props :markdown) (:plain :log) (:format props) :markdown)
        follow? (if (contains? props :follow-bottom?) (boolean (:follow-bottom? props)) true)
        allow-html? (if (contains? props :allow-html?) (boolean (:allow-html? props)) true)
        math? (if (contains? props :math?) (boolean (:math? props)) true)]
    (merge (common props ns-sized (join-css (box-css ns-sized) (host-css ns-sized)))
           {:fx/type :cloview/stream-view
            :cloview/stream-spec {:stream-id (:stream-id props)
                                  :registry (:registry props)
                                  :format fmt
                                  :follow-bottom? follow?
                                  :max-lines (long (:max-lines props 2000))
                                  :wrap? (:wrap? props)
                                  :allow-html? allow-html?
                                  :math? math?
                                  :design design
                                  :theme theme}}
           (events {:cloview/on-stream-citation-click (ev (:on-citation-click props) :value)
                    :cloview/on-stream-link-click (ev (:on-link-click props) :value)
                    :cloview/on-stream-copy-code (ev (:on-copy-code props) :value)
                    :cloview/on-stream-follow-change (ev (:on-follow-change props) :boolean)
                    :cloview/on-stream-load (ev (:on-load props) :value)
                    :cloview/on-stream-error (ev (:on-error props) :value)}))))

(defmethod ->desc :ui/split-view [{:keys [props children]}]
  (let [ns (style/normalize (:style props))]
    (-> (merge (common props ns (host-css ns))
               {:fx/type :cloview/split-pane
                :orientation (if (= :vertical (:orientation props)) :vertical :horizontal)
                :divider-positions [(double (:ratio props 0.5))]
                :items (mapv node->desc children)}
               (events {:cloview/on-divider-moved (ev (:on-resize props) :ratio)}))
        (with-control-context-menu props))))

(defn- tab->desc [tab]
  (let [build (fn []
                (let [tp (:props tab)]
                  (cond-> {:fx/type :tab
                           :text (str (:label tp (:id tp)))
                           :closable false
                           :content (node->desc (first (:children tab)))}
                    (:test-id tp) (assoc :id (str (:test-id tp))))))]
    (if-some [^IdentityHashMap nxt *raw-next*]
      (if-some [hit (or (.get nxt tab)
                        (when-some [^IdentityHashMap prv *raw-prev*]
                          (.get prv tab)))]
        (do (.put nxt tab hit) hit)
        (let [d (build)]
          (.put nxt tab d)
          d))
      (build))))

(defmethod ->desc :ui/tabs [{:keys [props children]}]
  (let [ns (style/normalize (:style props))
        ids (mapv #(get-in % [:props :id]) children)
        selected (when (contains? props :selected)
                   (let [i (.indexOf ^java.util.List ids (:selected props))] (when (>= i 0) i)))]
    (-> (cond-> (merge (common props ns (host-css ns))
                       {:fx/type :cloview/tab-pane
                        :tabs (mapv tab->desc children)}
                       (events {:cloview/on-selected-index-changed
                                (ev (:on-select props) :tab-index {::options ids})}))
          selected (assoc :cloview/selected-index selected))
        (with-control-context-menu props))))

(defmethod ->desc :ui/tab [node]
  (throw (ex-info ":ui/tab is only valid as a direct child of :ui/tabs" {:node node})))

(defmethod ->desc :ui/modal [{:keys [props children]}]
  (let [ns (style/normalize (:style props))
        content (first children)
        sheets (:stylesheets *design-spec*)
        scene-fill (:scene-fill *design-spec*)
        scene (cond-> {:fx/type :scene
                       :root (merge {:fx/type :stack-pane
                                     :padding (insets-map (or (:padding ns) (style/insets 16)))
                                     :children (if content [(node->desc content)] [])}
                                    (when (:test-id props) {:id (str (:test-id props))}))}
                (seq sheets) (assoc :stylesheets sheets)
                (some? scene-fill) (assoc :fill scene-fill))]
    {:fx/type :cloview/let-refs
     :refs {::modal {:fx/type :stage
                     :showing (boolean (:open? props))
                     :title (str (:title props ""))
                     :modality :application-modal
                     ;; without :on-dismiss the close button simply closes the stage
                     :on-close-request (ev (or (:on-dismiss props) (fn [] nil)) :none {::consume? (some? (:on-dismiss props))})
                     :scene scene}}
     :desc {:fx/type :region :managed false :visible false}}))

(defmethod ->desc :ui/native [{:keys [props]}]
  (let [{:keys [create update dispose]} (:host props)]
    (when-not (fn? create)
      (throw (ex-info ":ui/native on the JVM needs :host {:create (fn [] javafx-node) ...}"
                      {:props (dissoc props :host)})))
    (cond-> {:fx/type :cloview/native
             :props (:props props)
             :create create
             :update update
             :dispose dispose}
      (:test-id props) (assoc :cloview/test-id (str (:test-id props))))))
