;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.plot-canvas
  "Native 60-120 fps JavaFX overlay canvas for :ui/interactive-plot (:cloview/interactive-plot).

  Layers a crisp hardware-accelerated javafx.scene.canvas.Canvas over an ImageView inside
  a StackPane. Mouse hover repaints crosshairs, axis readout pills, item highlights and
  snapped tooltips locally on the Canvas without store round-trips; drag-brushing draws
  live range selection overlays with dynamic axis badges and dispatches :on-brush on
  release."
  (:require [cljfx.composite :as composite]
            [cljfx.fx.stack-pane :as fx.stack-pane]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [clojure.java.io :as io]
            [cloview.core.color :as color]
            [cloview.core.plot :as plot]
            [cloview.core.theme :as core-theme])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.event EventHandler]
           [javafx.geometry Pos VPos]
           [javafx.scene Cursor]
           [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.image Image ImageView]
           [javafx.scene.input KeyCode KeyEvent MouseButton MouseEvent]
           [javafx.scene.layout StackPane]
           [javafx.scene.paint Color]
           [javafx.scene.text Font FontWeight Text TextAlignment]))

(set! *warn-on-reflection* true)

;; ---------------------------------------------------------------------------
;; Color & text measurement helpers

(defn- fx-color
  (^Color [c]
   (let [{:keys [r g b a]} (color/parse! c)]
     (Color/rgb (int r) (int g) (int b) (/ (double a) 255.0))))
  (^Color [c alpha-override]
   (let [{:keys [r g b]} (color/parse! c)]
     (Color/rgb (int r) (int g) (int b) (double (plot/clamp alpha-override 0.0 1.0))))))

(def ^:private ^Font badge-font (Font/font "System" FontWeight/SEMI_BOLD 11.0))
(def ^:private ^Font tooltip-font (Font/font "System" FontWeight/SEMI_BOLD 11.5))

(defn- measure-text-width ^double [^Font font ^String s]
  (if (empty? s)
    0.0
    (let [t (Text. s)]
      (.setFont t font)
      (.getWidth (.getLayoutBounds t)))))

(defn- draw-pill!
  "Draw a rounded pill badge with `text` centered or left-aligned, clamped inside
  `[min-x .. max-x]` and `[min-y .. max-y]`."
  [^GraphicsContext gc ^Font font ^String text anchor-x top-y
   align ^Color bg ^Color border ^Color fg canvas-w canvas-h]
  (let [anchor-x (double anchor-x)
        top-y (double top-y)
        canvas-w (double canvas-w)
        canvas-h (double canvas-h)
        tw (measure-text-width font text)
        pad-x 7.0
        pw (+ tw (* 2.0 pad-x))
        ph 18.0
        raw-x (case align
                :center (- anchor-x (* 0.5 pw))
                :right (- anchor-x pw)
                anchor-x)
        x (plot/clamp raw-x 2.0 (max 2.0 (- canvas-w pw 2.0)))
        y (plot/clamp top-y 2.0 (max 2.0 (- canvas-h ph 2.0)))]
    (.setFill gc bg)
    (.fillRoundRect gc x y pw ph 8.0 8.0)
    (when border
      (.setStroke gc border)
      (.setLineWidth gc 1.0)
      (.strokeRoundRect gc x y pw ph 8.0 8.0))
    (.setFill gc fg)
    (.setFont gc font)
    (.setTextAlign gc TextAlignment/LEFT)
    (.setTextBaseline gc VPos/CENTER)
    (.fillText gc text (+ x pad-x) (+ y (* 0.5 ph)))
    {:x x :y y :width pw :height ph :text text}))

;; ---------------------------------------------------------------------------
;; Resilient image loading (once-per-:src :on-error contract)

(defn- resolve-image-src [src]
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

(defn- post-image-error! [state-atom ^ImageView iv token src msg]
  (let [st @state-atom]
    (when (and (= token (:image-token st))
               (not= token (:image-err-token st)))
      (swap! state-atom assoc :image-err-token token)
      (.setImage iv nil)
      (Platform/runLater
       (fn []
         (let [st' @state-atom]
           (when (= token (:image-token st'))
             (when-some [^ChangeListener l (:on-error st')]
               (.changed l nil nil {:src src :error (str msg)})))))))))

(defn- load-image-src! [state-atom ^ImageView iv src]
  (let [token (long (inc (long (:image-token @state-atom 0))))]
    (swap! state-atom assoc :image-token token)
    (.setImage iv nil)
    (when (some? src)
      (let [[url err] (resolve-image-src src)]
        (if err
          (post-image-error! state-atom iv token src err)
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
                                  (post-image-error! state-atom iv token src (err-msg img))))))
              (.addListener (.progressProperty img)
                            (reify ChangeListener
                              (changed [_ _ _ prog]
                                (when (and (= token (:image-token @state-atom))
                                           (>= (double prog) 1.0))
                                  (if (and (not (.isError img)) (pos? (.getWidth img)))
                                    (.setImage iv img)
                                    (post-image-error! state-atom iv token src (err-msg img)))))))
              (cond
                (.isError img)
                (post-image-error! state-atom iv token src (err-msg img))

                (>= (.getProgress img) 1.0)
                (if (pos? (.getWidth img))
                  (.setImage iv img)
                  (post-image-error! state-atom iv token src (err-msg img)))))
            (catch Throwable e
              (post-image-error! state-atom iv token src (or (.getMessage e) (str e))))))))))

;; ---------------------------------------------------------------------------
;; Canvas overlay rendering

(defn- effective-brush [st]
  (let [{:keys [drag-brush controlled-selection? selection local-brush coordmap brush]} st]
    (or drag-brush
        (when (some? selection)
          (plot/selection->brush coordmap selection brush))
        (when-not controlled-selection?
          local-brush))))

(defn- find-panel-by-id [coordmap panel-id]
  (or (some #(when (= panel-id (:panel %)) %) (:panels coordmap))
      (first (:panels coordmap))))

(defn- tooltip-text [hit]
  (when hit
    (let [lbl (str (:label (:item hit) ""))
          xl (str (:x-label hit ""))
          yl (str (:y-label hit ""))]
      (if (and (seq lbl) (not= lbl xl))
        (str lbl " (" xl ", " yl ")")
        (str xl ": " yl)))))

(defn- paint-overlay! [^Canvas canvas state-atom]
  (let [st @state-atom
        w (double (:width st 640.0))
        h (double (:height st 400.0))
        ^GraphicsContext gc (.getGraphicsContext2D canvas)
        p (core-theme/resolve-spec (:design st :fluent) (:theme st :light))
        accent-hex (:accent p "#0F6CBD")
        accent (fx-color accent-hex)
        accent-fill (fx-color accent-hex 0.14)
        accent-item-fill (fx-color accent-hex 0.22)
        accent-fg (fx-color (:text-on-accent p "#FFFFFF"))
        surface-bg (fx-color (:bg-elevated p "#FFFFFF") 0.96)
        surface-border (fx-color (:accent-border p accent-hex))
        surface-fg (fx-color (:text-primary p "#1A1D23"))
        crosshair-stroke (fx-color (:text-secondary p "#525866") 0.60)
        axis-pill-bg (fx-color (if (= :dark (:mode p)) "#E6EDF3" "#1F2328") 0.92)
        axis-pill-fg (fx-color (if (= :dark (:mode p)) "#0D1117" "#FFFFFF"))
        brush-map (effective-brush st)
        hover (when-not (:dragging? st) (:hover st))
        show-guides? (boolean (:show-axis-guides? st true))
        show-crosshair? (boolean (:show-crosshair? st true))
        show-tooltip? (boolean (:show-tooltip? st true))
        badges (volatile! [])
        summary-pill (volatile! nil)
        tip-out (volatile! nil)]
    (.clearRect gc 0.0 0.0 w h)
    (.setLineDashes gc (double-array 0))

    ;; 1. Active or persisted brush range, item highlights, axis badges & summary pill
    (when-some [{:keys [rect panel-bbox mode x-min-label x-max-label y-min-label y-max-label
                        items summary-label panel]} brush-map]
      (let [rl (double (:left rect))
            rr (double (:right rect))
            rt (double (:top rect))
            rb (double (:bottom rect))
            rw (max 1.0 (- rr rl))
            rh (max 1.0 (- rb rt))
            p-obj (find-panel-by-id (:coordmap st) panel)]
        ;; Range fill
        (.setFill gc accent-fill)
        (.fillRect gc rl rt rw rh)
        ;; Crisp edge border lines
        (.setStroke gc accent)
        (.setLineWidth gc 1.5)
        (case mode
          :x (do (.strokeLine gc rl rt rl rb)
                 (.strokeLine gc rr rt rr rb)
                 (.setLineWidth gc 1.0)
                 (.strokeLine gc rl rt rr rt)
                 (.strokeLine gc rl rb rr rb))
          :y (do (.strokeLine gc rl rt rr rt)
                 (.strokeLine gc rl rb rr rb)
                 (.setLineWidth gc 1.0)
                 (.strokeLine gc rl rt rl rb)
                 (.strokeLine gc rr rt rr rb))
          (.strokeRect gc rl rt rw rh))

        ;; Highlight matched bars and points
        (when p-obj
          (doseq [it items]
            (if (= :bar (plot/item-kind it))
              (let [bb (plot/item-pixel-bbox p-obj it)
                    bl (double (:left bb))
                    br (double (:right bb))
                    bt (double (:top bb))
                    bbot (double (:bottom bb))
                    bw (max 1.0 (- br bl))
                    bh (max 1.0 (- bbot bt))]
                (.setFill gc accent-item-fill)
                (.fillRect gc bl bt bw bh)
                (.setStroke gc accent)
                (.setLineWidth gc 1.75)
                (.strokeRect gc bl bt bw bh))
              (let [[ix iy] (plot/item-pixel-point p-obj it)
                    ix (double ix)
                    iy (double iy)]
                (.setFill gc surface-bg)
                (.fillOval gc (- ix 4.5) (- iy 4.5) 9.0 9.0)
                (.setStroke gc accent)
                (.setLineWidth gc 2.0)
                (.strokeOval gc (- ix 4.5) (- iy 4.5) 9.0 9.0)))))

        ;; Dynamic X/Y axis readout badges
        (when (and show-guides? (map? panel-bbox))
          (let [pb-left (double (:left panel-bbox))
                pb-bottom (double (:bottom panel-bbox))]
            (when (contains? #{:x :xy} mode)
              (let [y-pos (+ pb-bottom 3.0)
                    w1 (+ (measure-text-width badge-font (str x-min-label)) 14.0)
                    w2 (+ (measure-text-width badge-font (str x-max-label)) 14.0)
                    merge? (or (= x-min-label x-max-label)
                               (< (- rr rl) (+ (* 0.5 w1) (* 0.5 w2) 8.0)))]
                (if merge?
                  (let [txt (if (= x-min-label x-max-label)
                              (str x-min-label)
                              (str x-min-label " \u2014 " x-max-label))]
                    (draw-pill! gc badge-font txt (* 0.5 (+ rl rr)) y-pos :center
                                accent nil accent-fg w h)
                    (vswap! badges conj txt))
                  (do
                    (draw-pill! gc badge-font (str x-min-label) rl y-pos :center
                                accent nil accent-fg w h)
                    (draw-pill! gc badge-font (str x-max-label) rr y-pos :center
                                accent nil accent-fg w h)
                    (vswap! badges into [(str x-min-label) (str x-max-label)])))))
            (when (contains? #{:y :xy} mode)
              (let [x-pos (- pb-left 4.0)
                    merge-y? (or (= y-min-label y-max-label) (< (- rb rt) 22.0))]
                (if merge-y?
                  (let [txt (if (= y-min-label y-max-label)
                              (str y-min-label)
                              (str y-min-label " \u2014 " y-max-label))]
                    (draw-pill! gc badge-font txt x-pos (- (* 0.5 (+ rt rb)) 9.0) :right
                                accent nil accent-fg w h)
                    (vswap! badges conj txt))
                  (do
                    (draw-pill! gc badge-font (str y-max-label) x-pos (- rt 9.0) :right
                                accent nil accent-fg w h)
                    (draw-pill! gc badge-font (str y-min-label) x-pos (- rb 9.0) :right
                                accent nil accent-fg w h)
                    (vswap! badges into [(str y-min-label) (str y-max-label)])))))))

        ;; Floating Range Summary Pill
        (when (and show-guides? (seq summary-label))
          (draw-pill! gc badge-font (str summary-label) (* 0.5 (+ rl rr)) (+ rt 6.0) :center
                      surface-bg surface-border surface-fg w h)
          (vreset! summary-pill (str summary-label)))))

    ;; 2. Hover crosshair, live axis pills & snapped item tooltip
    (when-some [{:keys [px py panel-bbox x-label y-label hit panel]} hover]
      (let [p-obj (find-panel-by-id (:coordmap st) panel)
            [hx hy] (if (and hit p-obj (= :point (plot/item-kind (:item hit))))
                      (plot/item-pixel-point p-obj (:item hit))
                      [px py])
            hx (double hx)
            hy (double hy)
            pl (double (:left panel-bbox))
            pr (double (:right panel-bbox))
            pt (double (:top panel-bbox))
            pb (double (:bottom panel-bbox))]
        (when show-crosshair?
          (.setStroke gc crosshair-stroke)
          (.setLineWidth gc 1.0)
          (.setLineDashes gc (double-array [4.0 3.0]))
          (.strokeLine gc hx pt hx pb)
          (.strokeLine gc pl hy pr hy)
          (.setLineDashes gc (double-array 0))
          (when (and show-guides? (nil? brush-map))
            (let [snapped-pt? (and hit p-obj (= :point (plot/item-kind (:item hit))))
                  xl (if hit (:x-label hit) x-label)
                  yl (if snapped-pt? (:y-label hit) y-label)]
              (draw-pill! gc badge-font (str xl) hx (+ pb 3.0) :center
                          axis-pill-bg nil axis-pill-fg w h)
              (draw-pill! gc badge-font (str yl) (- pl 4.0) (- hy 9.0) :right
                          axis-pill-bg nil axis-pill-fg w h)
              (vswap! badges into [(str xl) (str yl)]))))

        ;; Highlight hovered bar or point
        (when (and hit p-obj)
          (let [it (:item hit)]
            (if (= :bar (plot/item-kind it))
              (let [bb (plot/item-pixel-bbox p-obj it)
                    bl (double (:left bb))
                    br (double (:right bb))
                    bt (double (:top bb))
                    bbot (double (:bottom bb))]
                (.setStroke gc accent)
                (.setLineWidth gc 2.0)
                (.strokeRect gc bl bt (max 1.0 (- br bl)) (max 1.0 (- bbot bt))))
              (let [[ix iy] (plot/item-pixel-point p-obj it)
                    ix (double ix)
                    iy (double iy)]
                (.setFill gc (fx-color accent-hex 0.22))
                (.fillOval gc (- ix 7.5) (- iy 7.5) 15.0 15.0)
                (.setFill gc accent)
                (.fillOval gc (- ix 3.5) (- iy 3.5) 7.0 7.0)
                (.setStroke gc surface-bg)
                (.setLineWidth gc 1.5)
                (.strokeOval gc (- ix 3.5) (- iy 3.5) 7.0 7.0)))))

        ;; Floating tooltip card
        (when (and show-tooltip? hit)
          (when-some [tip (tooltip-text hit)]
            (let [tw (+ (measure-text-width tooltip-font tip) 14.0)
                  tx (if (> (+ hx 12.0 tw) (- w 4.0))
                       (- hx tw 10.0)
                       (+ hx 12.0))
                  ty (if (< (- hy 26.0) 4.0)
                       (+ hy 10.0)
                       (- hy 26.0))]
              (draw-pill! gc tooltip-font tip tx ty :left
                          axis-pill-bg accent axis-pill-fg w h)
              (vreset! tip-out tip))))))

    (swap! state-atom assoc
           :rendered {:active-brush brush-map
                      :highlighted-count (count (:items brush-map))
                      :axis-badges @badges
                      :summary-pill @summary-pill
                      :hover hover
                      :tooltip @tip-out})))

;; ---------------------------------------------------------------------------
;; Gesture handling (shared by real mouse/key events & headless driver)

(defn- fire-listener! [state-atom k payload]
  (when-some [^ChangeListener l (get @state-atom k)]
    (.changed l nil nil payload)))

(defn- handle-hover! [^Canvas canvas state-atom ^double px ^double py]
  (let [st @state-atom
        h (plot/hover-info (:coordmap st) px py)]
    (when (not= h (:hover st))
      (swap! state-atom assoc :hover h)
      (paint-overlay! canvas state-atom)
      (fire-listener! state-atom :on-hover h))
    h))

(defn- handle-leave! [^Canvas canvas state-atom]
  (when (some? (:hover @state-atom))
    (swap! state-atom assoc :hover nil)
    (paint-overlay! canvas state-atom)
    (fire-listener! state-atom :on-hover nil)))

(defn- handle-clear! [^Canvas canvas state-atom]
  (let [st @state-atom
        had-brush? (some? (effective-brush st))]
    (swap! state-atom assoc :drag-start nil :dragging? false :drag-brush nil :local-brush nil)
    (paint-overlay! canvas state-atom)
    (when (or had-brush? (some? (:on-brush st)))
      (fire-listener! state-atom :on-brush nil))))

(defn- click-payload [coordmap ^double px ^double py]
  (when-some [panel (or (plot/find-panel coordmap px py false)
                        (plot/find-panel coordmap px py true))]
    (let [hit (plot/pick-item panel px py)
          [dx dy] (plot/px->data panel px py)
          x-axis (get-in panel [:axes :x])
          y-axis (get-in panel [:axes :y])
          x-dom (get-in panel [:domain :x])
          y-dom (get-in panel [:domain :y])]
      {:panel (:panel panel)
       :x (if hit (:x hit) dx)
       :y (if hit (:y hit) dy)
       :x-label (if hit (:x-label hit) (plot/format-axis-value x-axis dx x-dom))
       :y-label (if hit (:y-label hit) (plot/format-axis-value y-axis dy y-dom))
       :item (:item hit)
       :px px
       :py py})))

(defn- handle-click! [^Canvas canvas state-atom ^double px ^double py]
  (let [st @state-atom
        cm (:coordmap st)
        payload (click-payload cm px py)
        had-brush? (some? (effective-brush st))]
    (when payload
      (fire-listener! state-atom :on-click payload))
    (when (and had-brush? (nil? (:item payload)))
      (swap! state-atom assoc :local-brush nil :drag-brush nil)
      (paint-overlay! canvas state-atom)
      (fire-listener! state-atom :on-brush nil))
    payload))

(defn- handle-brush-gesture! [^Canvas canvas state-atom [sx sy] [ex ey]]
  (let [sx (double sx) sy (double sy)
        ex (double ex) ey (double ey)
        st @state-atom
        b (plot/compute-brush (:coordmap st) [sx sy] [ex ey] (:brush st :x))]
    (if (some? b)
      (do
        (swap! state-atom (fn [s]
                            (cond-> (assoc s :drag-start nil :dragging? false :drag-brush nil :hover nil)
                              (not (:controlled-selection? s)) (assoc :local-brush b))))
        (paint-overlay! canvas state-atom)
        (fire-listener! state-atom :on-brush b)
        b)
      (do
        (swap! state-atom assoc :drag-start nil :dragging? false :drag-brush nil)
        (paint-overlay! canvas state-atom)
        (handle-click! canvas state-atom ex ey)))))

;; ---------------------------------------------------------------------------
;; StackPane initialization & cljfx lifecycle

(defn- snapshot-state [^ImageView iv state-atom]
  (let [st @state-atom
        rend (:rendered st)]
    (merge {:width (:width st)
            :height (:height st)
            :image-loaded? (some? (.getImage iv))
            :has-coordmap? (boolean (seq (get-in st [:coordmap :panels])))
            :brush-mode (:brush st :x)}
           rend)))

(defn- ensure-plot-node! [^StackPane sp]
  (let [props (.getProperties sp)]
    (or (.get props ::bundle)
        (let [iv (doto (ImageView.)
                   (.setSmooth true)
                   (.setPreserveRatio false)
                   (.setMouseTransparent true))
              canvas (Canvas. 640.0 400.0)
              state-atom (atom {:width 640.0
                                :height 400.0
                                :brush :x
                                :show-crosshair? true
                                :show-axis-guides? true
                                :show-tooltip? true
                                :design :fluent
                                :theme :light
                                :src ::uninitialized})
              driver {:hover! (fn [px py]
                                (handle-hover! canvas state-atom (double px) (double py))
                                (snapshot-state iv state-atom))
                      :leave! (fn []
                                (handle-leave! canvas state-atom)
                                (snapshot-state iv state-atom))
                      :click! (fn [px py]
                                (handle-click! canvas state-atom (double px) (double py)))
                      :brush! (fn [start-pt end-pt]
                                (handle-brush-gesture! canvas state-atom start-pt end-pt))
                      :clear! (fn []
                                (handle-clear! canvas state-atom)
                                (snapshot-state iv state-atom))
                      :state (fn [] (snapshot-state iv state-atom))}
              bundle {:iv iv :canvas canvas :state state-atom :driver driver}]
          (.setAlignment sp Pos/TOP_LEFT)
          (.setFocusTraversable sp true)
          (let [^java.util.List ch (.getChildren sp)]
            (.clear ch)
            (.add ch iv)
            (.add ch canvas))
          (.setOnMouseMoved canvas
                            (reify EventHandler
                              (handle [_ e]
                                (let [^MouseEvent me e]
                                  (handle-hover! canvas state-atom (.getX me) (.getY me))))))
          (.setOnMouseExited canvas
                             (reify EventHandler
                               (handle [_ _]
                                 (handle-leave! canvas state-atom))))
          (.setOnMousePressed canvas
                              (reify EventHandler
                                (handle [_ e]
                                  (let [^MouseEvent me e
                                        btn (.getButton me)]
                                    (.requestFocus sp)
                                    (cond
                                      (= btn MouseButton/SECONDARY)
                                      (handle-clear! canvas state-atom)

                                      (and (= btn MouseButton/PRIMARY) (>= (.getClickCount me) 2))
                                      (handle-clear! canvas state-atom)

                                      (= btn MouseButton/PRIMARY)
                                      (swap! state-atom assoc
                                             :drag-start [(.getX me) (.getY me)]
                                             :dragging? false
                                             :drag-brush nil))))))
          (.setOnMouseDragged canvas
                              (reify EventHandler
                                (handle [_ e]
                                  (let [^MouseEvent me e
                                        st @state-atom]
                                    (when-some [start (:drag-start st)]
                                      (let [b (plot/compute-brush (:coordmap st)
                                                                  start
                                                                  [(.getX me) (.getY me)]
                                                                  (:brush st :x))]
                                        (swap! state-atom assoc
                                               :dragging? (or (:dragging? st) (some? b))
                                               :drag-brush b
                                               :hover nil)
                                        (paint-overlay! canvas state-atom)))))))
          (.setOnMouseReleased canvas
                               (reify EventHandler
                                 (handle [_ e]
                                   (let [^MouseEvent me e
                                         st @state-atom]
                                     (when-some [start (:drag-start st)]
                                       (handle-brush-gesture! canvas state-atom
                                                              start [(.getX me) (.getY me)]))))))
          (.setOnKeyPressed sp
                            (reify EventHandler
                              (handle [_ e]
                                (let [^KeyEvent ke e]
                                  (when (= KeyCode/ESCAPE (.getCode ke))
                                    (handle-clear! canvas state-atom))))))
          (.put props ::bundle bundle)
          (.put props ::driver driver)
          (.put props :cloview/plot-driver driver)
          bundle))))

(defn driver
  "Return the programmatic gesture/inspection driver map
  `{:hover! :leave! :click! :brush! :clear! :state}` for a mounted interactive-plot node."
  [^StackPane sp]
  (:driver (ensure-plot-node! sp)))

(defn- listener-mutator [k]
  (mutator/adder-remover
   (fn [^StackPane sp ^ChangeListener l]
     (let [{:keys [state]} (ensure-plot-node! sp)]
       (swap! state assoc k l)))
   (fn [^StackPane sp ^ChangeListener l]
     (let [{:keys [state]} (ensure-plot-node! sp)]
       (swap! state (fn [s] (if (identical? l (get s k)) (dissoc s k) s)))))))

(defn- apply-plot-spec! [^StackPane sp spec]
  (let [{:keys [^ImageView iv ^Canvas canvas state]} (ensure-plot-node! sp)
        old @state
        w (double (:width spec 640.0))
        h (double (:height spec 400.0))
        fit (:fit spec :fill)
        src (:src spec)
        has-src? (:has-src? spec)
        cm (:coordmap spec)
        controlled-sel? (boolean (:controlled-selection? spec))
        sel (:selection spec)
        src-changed? (or (not= has-src? (:has-src? old))
                         (not= src (:src old)))
        sel-changed? (not= sel (:selection old))]
    (.setFitWidth iv w)
    (.setFitHeight iv h)
    (.setPreserveRatio iv (not= fit :fill))
    (.setWidth canvas w)
    (.setHeight canvas h)
    (when-not (:explicit-cursor? spec)
      (.setCursor canvas (if (seq (:panels cm)) Cursor/CROSSHAIR Cursor/DEFAULT)))
    (swap! state
           (fn [s]
             (cond-> (assoc s
                            :width w
                            :height h
                            :fit fit
                            :has-src? has-src?
                            :src src
                            :coordmap cm
                            :brush (:brush spec :x)
                            :controlled-selection? controlled-sel?
                            :selection sel
                            :show-crosshair? (boolean (:show-crosshair? spec true))
                            :show-axis-guides? (boolean (:show-axis-guides? spec true))
                            :show-tooltip? (boolean (:show-tooltip? spec true))
                            :design (:design spec :fluent)
                            :theme (:theme spec :light))
               (or controlled-sel? sel-changed?) (assoc :local-brush nil))))
    (when src-changed?
      (load-image-src! state iv (when has-src? src)))
    (paint-overlay! canvas state)))

(def interactive-plot
  (lifecycle/annotate
   (composite/describe StackPane
     :ctor []
     :prop-order {:cloview/on-plot-brush 0
                  :cloview/on-plot-click 0
                  :cloview/on-plot-hover 0
                  :cloview/on-image-error 0
                  :cloview/plot-spec 1}
     :props (merge fx.stack-pane/props
                   {:cloview/on-plot-brush (prop/make (listener-mutator :on-brush)
                                                      lifecycle/change-listener)
                    :cloview/on-plot-click (prop/make (listener-mutator :on-click)
                                                      lifecycle/change-listener)
                    :cloview/on-plot-hover (prop/make (listener-mutator :on-hover)
                                                      lifecycle/change-listener)
                    :cloview/on-image-error (prop/make (listener-mutator :on-error)
                                                       lifecycle/change-listener)
                    :cloview/plot-spec (prop/make (mutator/setter apply-plot-spec!)
                                                  lifecycle/scalar)}))
   :cloview/interactive-plot))
