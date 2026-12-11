;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.lifecycles
  "cljfx lifecycles for the :cloview/* types emitted by cloview.javafx.cljfx.

    :cloview/scroll-pane ScrollPane with pixel-accurate desktop mouse-wheel scrolling
                         (normalized by scrollable overflow rather than total content height)
    :cloview/text-field  TextField whose :text writes preserve the caret (clamped) and never
                         echo through :cloview/on-text-edited
    :cloview/text-area   TextArea with identical caret preservation and echo suppression
    :cloview/slider      Slider whose programmatic :value writes never echo through
                         :cloview/on-value-edited, with :min/:max applied before :value
    :cloview/image-view  ImageView loading :cloview/image-src safely and dispatching
                         :cloview/on-image-error {:src :error} once per failed :src
    :cloview/interactive-plot StackPane > ImageView + Canvas overlay for :ui/interactive-plot
    :cloview/webview     StackPane > WebView island with unified window.cloview JS bridge
    :cloview/split-pane  SplitPane + :cloview/on-divider-moved (first divider position)
    :cloview/tab-pane    TabPane + :cloview/selected-index / :cloview/on-selected-index-changed
    :cloview/native      escape hatch: user-created JavaFX node with :create/:update/:dispose
    :cloview/let-refs    alias of cljfx's ext-let-refs (used for off-tree modal stages)

  Requiring this namespace loads cljfx.api, i.e. starts the JavaFX toolkit (unless the
  cljfx.skip-javafx-initialization system property is true)."
  (:require [cljfx.api :as fx]
            [cljfx.component :as component]
            [cljfx.composite :as composite]
            [cljfx.fx.image-view :as fx.image-view]
            [cljfx.fx.scroll-pane :as fx.scroll-pane]
            [cljfx.fx.slider :as fx.slider]
            [cljfx.fx.split-pane :as fx.split-pane]
            [cljfx.fx.tab-pane :as fx.tab-pane]
            [cljfx.fx.text-area :as fx.text-area]
            [cljfx.fx.text-field :as fx.text-field]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [clojure.java.io :as io]
            [cloview.core.reconcile :as reconcile]
            [cloview.javafx.plot-canvas :as plot-canvas]
            [cloview.javafx.stream-view :as stream-view]
            [cloview.javafx.webview :as webview])
  (:import [java.util.concurrent ConcurrentHashMap]
           [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.event EventHandler]
           [javafx.geometry Bounds Insets]
           [javafx.scene Node]
           [javafx.scene.control ScrollPane ScrollPane$ScrollBarPolicy Slider SplitPane
            SplitPane$Divider TabPane TextArea TextField TextInputControl]
           [javafx.scene.image Image ImageView]
           [javafx.scene.input ScrollEvent]
           [javafx.scene.text Text]
           [javafx.scene.web WebView]))

(set! *warn-on-reflection* true)

;; ---------------------------------------------------------------------------
;; Native-speed pixel-accurate ScrollPane (:cloview/scroll-pane)

(def ^:private ^:const wheel-px-multiplier
  "Logical pixels per JavaFX ScrollEvent delta unit: 1 standard Windows wheel notch
  (|deltaY| = 40.0) moves 104.0 logical px (~3 UI rows, matching Windows 11 / WPF
  ScrollViewer) regardless of total content height."
  2.6)

(defn- can-scroll-pane-scroll?
  "True when `sp` has scrollable overflow (> 0.5 px) and remaining travel in the direction
  of `[dx dy]`."
  [^ScrollPane sp ^double dx ^double dy]
  (let [v-allowed? (not= (.getVbarPolicy sp) ScrollPane$ScrollBarPolicy/NEVER)
        h-allowed? (not= (.getHbarPolicy sp) ScrollPane$ScrollBarPolicy/NEVER)
        ^Node content (.getContent sp)
        ^Bounds cb (when content (.getBoundsInLocal content))
        ^Bounds vp (.getViewportBounds sp)
        content-h (if cb (.getHeight cb) 0.0)
        vp-h (if vp (.getHeight vp) 0.0)
        overflow-y (- content-h vp-h)
        can-v? (and v-allowed?
                    (not (== 0.0 dy))
                    (> overflow-y 0.5)
                    (if (< dy 0.0)
                      (< (.getVvalue sp) (.getVmax sp))
                      (> (.getVvalue sp) (.getVmin sp))))
        eff-dx (if (not (== 0.0 dx))
                 dx
                 (if (and h-allowed? (not v-allowed?)) dy 0.0))
        content-w (if cb (.getWidth cb) 0.0)
        vp-w (if vp (.getWidth vp) 0.0)
        overflow-x (- content-w vp-w)
        can-h? (and h-allowed?
                    (not (== 0.0 eff-dx))
                    (> overflow-x 0.5)
                    (if (< eff-dx 0.0)
                      (< (.getHvalue sp) (.getHmax sp))
                      (> (.getHvalue sp) (.getHmin sp))))]
    (or can-v? can-h?)))

(defn- inner-scrollable-handles?
  "True when an ancestor between `(.getTarget event)` and `outer-sp` (exclusive) should
  handle `event` first (a WebView, an enabled TextArea, or a nested ScrollPane that still
  has scroll travel in the event's direction)."
  [^ScrollPane outer-sp ^ScrollEvent event ^double dx ^double dy]
  (let [target (.getTarget event)]
    (loop [^Node cur (when (instance? Node target) target)]
      (cond
        (or (nil? cur) (identical? cur outer-sp))
        false

        (instance? WebView cur)
        true

        (and (instance? TextArea cur) (not (.isDisabled ^TextArea cur)))
        true

        (and (instance? ScrollPane cur) (can-scroll-pane-scroll? cur dx dy))
        true

        :else
        (recur (.getParent cur))))))

(defn- install-scroll-wheel-filter! [^ScrollPane sp]
  (let [props (.getProperties sp)]
    (when-not (.get props ::wheel-filter-installed)
      (.put props ::wheel-filter-installed true)
      (.addEventFilter
       sp
       ScrollEvent/SCROLL
       (reify EventHandler
         (handle [_ e]
           (let [^ScrollEvent event e]
             (when-not (or (.isConsumed event) (.isControlDown event))
               (let [dx (.getDeltaX event)
                     dy (.getDeltaY event)]
                 (when (and (or (not (== 0.0 dx)) (not (== 0.0 dy)))
                            (not (inner-scrollable-handles? sp event dx dy)))
                   (let [v-allowed? (not= (.getVbarPolicy sp) ScrollPane$ScrollBarPolicy/NEVER)
                         h-allowed? (not= (.getHbarPolicy sp) ScrollPane$ScrollBarPolicy/NEVER)
                         ^Node content (.getContent sp)
                         ^Bounds cb (when content (.getBoundsInLocal content))
                         ^Bounds vp (.getViewportBounds sp)
                         moved-v?
                         (if (and v-allowed? (not (== 0.0 dy)))
                           (let [overflow-y (- (if cb (.getHeight cb) 0.0)
                                               (if vp (.getHeight vp) 0.0))]
                             (if (> overflow-y 0.5)
                               (let [px-step (* (- dy) wheel-px-multiplier)
                                     vmin (.getVmin sp)
                                     vmax (.getVmax sp)
                                     vrange (- vmax vmin)
                                     old-v (.getVvalue sp)
                                     new-v (max vmin (min vmax (+ old-v (* (/ px-step overflow-y) vrange))))]
                                 (if (not (== old-v new-v))
                                   (do (.setVvalue sp new-v) true)
                                   false))
                               false))
                           false)
                         eff-dx (if (not (== 0.0 dx))
                                  dx
                                  (if (and h-allowed? (not v-allowed?)) dy 0.0))
                         moved-h?
                         (if (and h-allowed? (not (== 0.0 eff-dx)))
                           (let [overflow-x (- (if cb (.getWidth cb) 0.0)
                                               (if vp (.getWidth vp) 0.0))]
                             (if (> overflow-x 0.5)
                               (let [px-step (* (- eff-dx) wheel-px-multiplier)
                                     hmin (.getHmin sp)
                                     hmax (.getHmax sp)
                                     hrange (- hmax hmin)
                                     old-h (.getHvalue sp)
                                     new-h (max hmin (min hmax (+ old-h (* (/ px-step overflow-x) hrange))))]
                                 (if (not (== old-h new-h))
                                   (do (.setHvalue sp new-h) true)
                                   false))
                               false))
                           false)]
                     (when (or moved-v? moved-h?)
                       (.consume event)))))))))))))

(def ^:private base-scroll-pane-lifecycle
  (composite/describe ScrollPane
    :ctor []
    :props fx.scroll-pane/props))

(def scroll-pane
  (lifecycle/annotate
   (with-meta
     [::scroll-pane base-scroll-pane-lifecycle]
     {`lifecycle/create
      (fn [[_ base] desc opts]
        (let [comp (lifecycle/create base desc opts)]
          (when-some [inst (component/instance comp)]
            (when (instance? ScrollPane inst)
              (install-scroll-wheel-filter! inst)))
          comp))
      `lifecycle/advance
      (fn [[_ base] comp desc opts]
        (lifecycle/advance base comp desc opts))
      `lifecycle/delete
      (fn [[_ base] comp opts]
        (lifecycle/delete base comp opts))})
   :cloview/scroll-pane))

;; ---------------------------------------------------------------------------
;; Controlled text inputs (TextField + TextArea)

(defn- set-text-preserving-caret!
  "Controlled :text write: skipped when the control already shows `text` (user typing),
  otherwise written with the caret clamped to the new length. While writing, the
  ::writing flag makes the guarded listeners below swallow the programmatic change, so
  an external value never echoes back as an :on-change event (same contract as the
  WPF reconciler's re-entrancy guard)."
  [^TextInputControl tic text]
  (let [text (str text)]
    (when-not (= text (.getText tic))
      (let [caret (.getCaretPosition tic)
            props (.getProperties tic)]
        (.put props ::writing true)
        (try
          (.setText tic text)
          (.positionCaret tic (int (reconcile/preserve-caret caret text)))
          (finally (.remove props ::writing)))))))

(def ^:private guarded-text-listener
  "Mutator for :cloview/on-text-edited: a text ChangeListener that ignores changes made
  by `set-text-preserving-caret!`."
  (mutator/adder-remover
   (fn [^TextInputControl tic ^ChangeListener l]
     (let [props (.getProperties tic)
           wrapped (reify ChangeListener
                     (changed [_ obs old new]
                       (when-not (.get props ::writing)
                         (.changed l obs old new))))]
       (.put props [::listener l] wrapped)
       (.addListener (.textProperty tic) wrapped)))
   (fn [^TextInputControl tic ^ChangeListener l]
     (when-some [wrapped (.remove (.getProperties tic) [::listener l])]
       (.removeListener (.textProperty tic) ^ChangeListener wrapped)))))

(def text-field
  (lifecycle/annotate
   (composite/describe TextField
     :ctor []
     :props (merge fx.text-field/props
                   {:text (prop/make (mutator/setter set-text-preserving-caret!) lifecycle/scalar
                                     :default "")
                    :cloview/on-text-edited (prop/make guarded-text-listener
                                                       lifecycle/change-listener)}))
   :cloview/text-field))

(def text-area
  (lifecycle/annotate
   (composite/describe TextArea
     :ctor []
     :props (merge fx.text-area/props
                   {:text (prop/make (mutator/setter set-text-preserving-caret!) lifecycle/scalar
                                     :default "")
                    :cloview/on-text-edited (prop/make guarded-text-listener
                                                       lifecycle/change-listener)}))
   :cloview/text-area))

;; ---------------------------------------------------------------------------
;; Selectable read-only single-line text (:cloview/selectable-text)

(defn- sync-selectable-width! [^TextField tf]
  (let [props (.getProperties tf)]
    (when-not (false? (.get props ::auto-width?))
      (let [^Text helper (or (.get props ::measure-helper)
                             (let [t (Text.)]
                               (.put props ::measure-helper t)
                               t))
            txt (or (.getText tf) "")
            font (.getFont tf)]
        (.setText helper txt)
        (when font (.setFont helper font))
        (let [^Insets ins (.getInsets tf)
              pad-x (if ins (+ (.getLeft ins) (.getRight ins)) 0.0)
              ^Bounds b (.getLayoutBounds helper)
              w (Math/ceil (+ (if b (.getWidth b) 0.0) pad-x 8.0))]
          (.setPrefWidth tf w)
          (.setMinWidth tf w))))))

(defn- set-selectable-auto-width! [^TextField tf v]
  (let [auto? (boolean v)]
    (.put (.getProperties tf) ::auto-width? auto?)
    (when auto?
      (sync-selectable-width! tf))))

(defn- install-selectable-text! [^TextField tf]
  (let [props (.getProperties tf)]
    (when-not (.get props ::selectable-installed)
      (.put props ::selectable-installed true)
      (.setEditable tf false)
      (.setFocusTraversable tf false)
      (let [on-change (reify ChangeListener
                        (changed [_ _ _ _]
                          (sync-selectable-width! tf)))]
        (.addListener (.textProperty tf) on-change)
        (.addListener (.fontProperty tf) on-change)
        (.addListener (.sceneProperty tf) on-change)
        (.addListener (.insetsProperty tf) on-change))
      (sync-selectable-width! tf))))

(def ^:private base-selectable-text-lifecycle
  (composite/describe TextField
    :ctor []
    :prop-order {:cloview/auto-width? 0 :text 1}
    :props (merge fx.text-field/props
                  {:text (prop/make (mutator/setter
                                     (fn [^TextField tf text]
                                       (set-text-preserving-caret! tf text)
                                       (sync-selectable-width! tf)))
                                    lifecycle/scalar
                                    :default "")
                   :cloview/auto-width? (prop/make (mutator/setter set-selectable-auto-width!)
                                                   lifecycle/scalar
                                                   :default true)})))

(def selectable-text
  (lifecycle/annotate
   (with-meta
     [::selectable-text base-selectable-text-lifecycle]
     {`lifecycle/create
      (fn [[_ base] desc opts]
        (let [comp (lifecycle/create base desc opts)]
          (when-some [inst (component/instance comp)]
            (when (instance? TextField inst)
              (install-selectable-text! inst)))
          comp))
      `lifecycle/advance
      (fn [[_ base] comp desc opts]
        (let [c (lifecycle/advance base comp desc opts)]
          (when-some [inst (component/instance c)]
            (when (instance? TextField inst)
              (sync-selectable-width! inst)))
          c))
      `lifecycle/delete
      (fn [[_ base] comp opts]
        (lifecycle/delete base comp opts))})
   :cloview/selectable-text))

;; ---------------------------------------------------------------------------
;; Controlled Slider

(defn- set-slider-value! [^Slider s v]
  (let [v (double (or v 0.0))]
    (when-not (== v (.getValue s))
      (let [props (.getProperties s)]
        (.put props ::writing true)
        (try
          (.setValue s v)
          (finally (.remove props ::writing)))))))

(def ^:private guarded-slider-listener
  (mutator/adder-remover
   (fn [^Slider s ^ChangeListener l]
     (let [props (.getProperties s)
           wrapped (reify ChangeListener
                     (changed [_ obs old new]
                       (when-not (.get props ::writing)
                         (.changed l obs old (double new)))))]
       (.put props [::slider-listener l] wrapped)
       (.addListener (.valueProperty s) wrapped)))
   (fn [^Slider s ^ChangeListener l]
     (when-some [wrapped (.remove (.getProperties s) [::slider-listener l])]
       (.removeListener (.valueProperty s) ^ChangeListener wrapped)))))

(def slider
  (lifecycle/annotate
   (composite/describe Slider
     :ctor []
     :prop-order {:min 0
                  :max 1
                  :block-increment 2
                  :major-tick-unit 2
                  :minor-tick-count 2
                  :snap-to-ticks 2
                  :value 3
                  :cloview/on-value-edited 4}
     :props (merge fx.slider/props
                   {:value (prop/make (mutator/setter set-slider-value!) lifecycle/scalar
                                      :default 0.0)
                    :cloview/on-value-edited (prop/make guarded-slider-listener
                                                        lifecycle/change-listener)}))
   :cloview/slider))

;; ---------------------------------------------------------------------------
;; ImageView with resilient :src loading and :on-error reporting

(defn- resolve-image-src
  "Return [url-string nil] or [nil error-message] for a non-nil canonical :src."
  [src]
  (cond
    (string? src)
    (if (seq src) [src nil] [nil "Empty image URL"])

    (map? src)
    (cond
      (:file src)
      (let [f (io/file (str (:file src)))]
        (if (.isFile f)
          [(str (.toURI f)) nil]
          [nil (str "Image file not found: " (:file src))]))

      (:asset src)
      (if-some [res (io/resource (str (:asset src)))]
        [(str res) nil]
        [nil (str "Image asset not found: " (:asset src))])

      (:url src)
      (let [u (str (:url src))]
        (if (seq u) [u nil] [nil "Empty image :url"]))

      :else
      [nil (str "Unsupported image :src " (pr-str src))])

    :else
    [nil (str "Unsupported image :src " (pr-str src))]))

(defn- post-image-error! [^ImageView iv token src msg]
  (let [props (.getProperties iv)]
    (when (and (= token (.get props ::image-token))
               (not= token (.get props ::image-err-token)))
      (.put props ::image-err-token token)
      (.setImage iv nil)
      (Platform/runLater
       (fn []
         (when (= token (.get props ::image-token))
           (when-some [^ChangeListener l (.get props ::image-error-listener)]
             (.changed l nil nil {:src src :error (str msg)}))))))))

(defn- set-image-src! [^ImageView iv src]
  (let [props (.getProperties iv)
        token (long (inc (long (or (.get props ::image-token) 0))))]
    (.put props ::image-token token)
    (.setImage iv nil)
    (when (some? src)
      (let [[url err] (resolve-image-src src)]
        (if err
          (post-image-error! iv token src err)
          (try
            (let [img (Image. ^String url true)
                  err-msg (fn [^Image im]
                            (or (some-> (.getException im) .getMessage)
                                (some-> (.getException im) str)
                                (str "Failed to load image: " url)))]
              (.addListener (.errorProperty img)
                            (reify ChangeListener
                              (changed [_ _ _ is-err]
                                (when (true? is-err)
                                  (post-image-error! iv token src (err-msg img))))))
              (.addListener (.progressProperty img)
                            (reify ChangeListener
                              (changed [_ _ _ prog]
                                (when (and (= token (.get props ::image-token))
                                           (>= (double prog) 1.0))
                                  (if (and (not (.isError img)) (pos? (.getWidth img)))
                                    (.setImage iv img)
                                    (post-image-error! iv token src (err-msg img)))))))
              (cond
                (.isError img)
                (post-image-error! iv token src (err-msg img))

                (>= (.getProgress img) 1.0)
                (if (pos? (.getWidth img))
                  (.setImage iv img)
                  (post-image-error! iv token src (err-msg img)))))
            (catch Throwable e
              (post-image-error! iv token src (or (.getMessage e) (str e))))))))))

(def ^:private image-error-listener-mutator
  (mutator/adder-remover
   (fn [^ImageView iv ^ChangeListener l]
     (.put (.getProperties iv) ::image-error-listener l))
   (fn [^ImageView iv ^ChangeListener l]
     (let [props (.getProperties iv)]
       (when (identical? l (.get props ::image-error-listener))
         (.remove props ::image-error-listener))))))

(def image-view
  (lifecycle/annotate
   (composite/describe ImageView
     :ctor []
     :prop-order {:cloview/on-image-error 0 :cloview/image-src 1}
     :props (merge fx.image-view/props
                   {:cloview/on-image-error (prop/make image-error-listener-mutator
                                                       lifecycle/change-listener)
                    :cloview/image-src (prop/make (mutator/setter set-image-src!)
                                                  lifecycle/scalar
                                                  :default nil)}))
   :cloview/image-view))

;; ---------------------------------------------------------------------------
;; SplitPane, TabPane, Native

(defn- first-divider-position [^SplitPane sp]
  (let [^SplitPane$Divider d (first (.getDividers sp))]
    (.positionProperty d)))

(def split-pane
  (lifecycle/annotate
   (composite/describe SplitPane
     :ctor []
     :prop-order {:items 0 :divider-positions 1 :cloview/on-divider-moved 2}
     :props (merge fx.split-pane/props
                   {:cloview/on-divider-moved
                    (prop/make (mutator/property-change-listener first-divider-position)
                               lifecycle/change-listener)}))
   :cloview/split-pane))

(defn- select-index! [^TabPane tp i]
  (when (some? i)
    (let [sm (.getSelectionModel tp)]
      (when-not (= (int i) (.getSelectedIndex sm))
        (.select sm (int i))))))

(def tab-pane
  (lifecycle/annotate
   (composite/describe TabPane
     :ctor []
     :prop-order {:tabs 0 :cloview/selected-index 1 :cloview/on-selected-index-changed 2}
     :props (merge fx.tab-pane/props
                   {:cloview/selected-index
                    (prop/make (mutator/setter select-index!) lifecycle/scalar)
                    :cloview/on-selected-index-changed
                    (prop/make (mutator/property-change-listener
                                #(.selectedIndexProperty (.getSelectionModel ^TabPane %)))
                               lifecycle/change-listener)}))
   :cloview/tab-pane))

(def native
  "Escape hatch. Desc keys: :create (fn [] node), :update (fn [node props]) called after
  create and whenever :props changes (fresh closures alone never trigger it),
  :dispose (fn [node]) on removal, :props (data)."
  (with-meta
    [::native]
    {`lifecycle/create
     (fn [_ {:keys [create update dispose props] :as desc} _opts]
       (let [node (create)]
         (when-let [id (:cloview/test-id desc)]
           (when (instance? Node node) (.setId ^Node node ^String id)))
         (when update (update node props))
         (with-meta {:node node :props props :update update :dispose dispose}
           {`component/instance :node})))
     `lifecycle/advance
     (fn [_ component {:keys [update dispose props]} _opts]
       (when (and update (not= props (:props component)))
         (update (:node component) props))
       (assoc component :props props :update update :dispose dispose))
     `lifecycle/delete
     (fn [_ component _opts]
       (when-let [dispose (:dispose component)]
         (dispose (:node component))))}))

(def cloview-types
  {:cloview/scroll-pane scroll-pane
   :cloview/text-field text-field
   :cloview/text-area text-area
   :cloview/selectable-text selectable-text
   :cloview/slider slider
   :cloview/image-view image-view
   :cloview/interactive-plot plot-canvas/interactive-plot
   :cloview/webview webview/webview
   :cloview/markdown-view stream-view/markdown-view
   :cloview/stream-view stream-view/stream-view
   :cloview/split-pane split-pane
   :cloview/tab-pane tab-pane
   :cloview/native native
   :cloview/let-refs fx/ext-let-refs})

(deftype IdenticalDescComponent [desc opts child]
  component/Component
  (instance [_] (component/instance child)))

(defn- wrap-identical-desc
  "Short-circuit `lifecycle/advance` in O(1) whenever `desc` and `opts` are pointer-identical
  to the previous frame (produced by `cloview.javafx.cljfx/translate-cached` for memoized
  subtrees)."
  [inner]
  (reify lifecycle/Lifecycle
    (create [_ desc opts]
      (->IdenticalDescComponent desc opts (lifecycle/create inner desc opts)))
    (advance [_ comp desc opts]
      (let [^IdenticalDescComponent c comp]
        (if (and (identical? desc (.-desc c))
                 (identical? opts (.-opts c)))
          c
          (->IdenticalDescComponent desc opts (lifecycle/advance inner (.-child c) desc opts)))))
    (delete [_ comp opts]
      (lifecycle/delete inner (.-child ^IdenticalDescComponent comp) opts))))

(def ^:private ^ConcurrentHashMap lifecycle-cache
  (ConcurrentHashMap.))

(defn type->lifecycle
  "Value for the renderer's :fx.opt/type->lifecycle option."
  [fx-type]
  (if (keyword? fx-type)
    (or (.get lifecycle-cache fx-type)
        (when-some [lc (or (get cloview-types fx-type)
                           (fx/keyword->lifecycle fx-type))]
          (let [wrapped (wrap-identical-desc lc)
                prev (.putIfAbsent lifecycle-cache fx-type wrapped)]
            (or prev wrapped))))
    (fx/fn->lifecycle fx-type)))
