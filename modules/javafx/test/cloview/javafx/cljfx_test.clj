;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.cljfx-test
  "cljfx description snapshots — pure data, no JavaFX toolkit required."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [cloview.core.memo :as memo]
            [cloview.core.tree :as t]
            [cloview.javafx.cljfx :as cv]
            [cloview.javafx.theme :as jfx-theme]))

(defn greeter [{:keys [name greeting]}]
  [:ui/column {:gap 8 :style {:padding 16} :test-id "root"}
   [:ui/text {:test-id "title" :text "Greeter"
              :style {:font-size 20 :font-weight :bold :color "#3366CC"}}]
   [:ui/text-input {:test-id "name" :value name :placeholder "Your name"
                    :on-change [:app/set-name]}]
   [:ui/button {:test-id "greet" :label "Greet" :on-press [:app/greet]}]
   (when greeting [:ui/text {:key :greeting :test-id "greeting" :text greeting}])])

(deftest greeter-snapshot
  (is (= {:fx/type :v-box
          :id "root"
          :spacing 8.0
          :alignment :top-left
          :fill-width true
          :padding {:top 16.0 :right 16.0 :bottom 16.0 :left 16.0}
          :children [{:fx/type :label
                      :id "title"
                      :text "Greeter"
                      :alignment :center-left
                      :style "-fx-text-fill: #3366cc; -fx-font-size: 20px; -fx-font-weight: bold;"
                      :max-width Double/MAX_VALUE}
                     {:fx/type :cloview/text-field
                      :id "name"
                      :text "Ada"
                      :prompt-text "Your name"
                      :cloview/on-text-edited {::cv/event [:app/set-name] ::cv/kind :string}}
                     {:fx/type :button
                      :id "greet"
                      :text "Greet"
                      :on-action {::cv/event [:app/greet] ::cv/kind :none}
                      :min-width Double/NEGATIVE_INFINITY
                      :max-width Double/MAX_VALUE}
                     {:fx/type :label
                      :fx/key :greeting
                      :id "greeting"
                      :text "Hello, Ada!"
                      :alignment :center-left
                      :max-width Double/MAX_VALUE}]}
         (cv/translate (greeter {:name "Ada" :greeting "Hello, Ada!"})))))

(deftest keyed-children-carry-fx-key
  (let [d (cv/translate [:ui/column
                         [:ui/text {:key :a :text "a"}]
                         [:ui/text {:text "b"}]
                         [:ui/grid [:ui/text {:key "cell" :text "c"}]]])]
    (is (= [:a nil] (mapv :fx/key (take 2 (:children d)))))
    (is (not (contains? (second (:children d)) :fx/key)) "unkeyed children stay positional")
    (is (= "cell" (:fx/key (first (:children (nth (:children d) 2)))))))
  (testing ":fx/key never appears in single-child props and :ui/scroll uses :cloview/scroll-pane"
    (let [v-sp (cv/translate [:ui/scroll {:test-id "sp-v"} [:ui/text {:key :x :text "x"}]])
          h-sp (cv/translate [:ui/scroll {:direction :horizontal :test-id "sp-h"} [:ui/text "h"]])]
      (is (not (contains? (:content v-sp) :fx/key)))
      (is (= :cloview/scroll-pane (:fx/type v-sp)))
      (is (= [true false :never :as-needed]
             [(:fit-to-width v-sp) (:fit-to-height v-sp) (:hbar-policy v-sp) (:vbar-policy v-sp)]))
      (is (= :cloview/scroll-pane (:fx/type h-sp)))
      (is (= [false true :as-needed :never]
             [(:fit-to-width h-sp) (:fit-to-height h-sp) (:hbar-policy h-sp) (:vbar-policy h-sp)])))))

(deftest every-v1-tag-has-an-adapter
  (doseq [tag (keys t/v1-tags)
          :when (not= tag :ui/tab)]
    (is (contains? (methods cv/->desc) tag) (str "missing cljfx adapter for " tag))))

(deftest every-desktop-tag-has-an-adapter
  (doseq [tag (keys t/all-tags)
          :when (not= tag :ui/tab)]
    (is (contains? (methods cv/->desc) tag) (str "missing cljfx adapter for " tag))))

(deftest grid-children-fill-their-cell-width
  (let [d (cv/translate [:ui/grid {:columns [{:fr 1} {:fr 1}]}
                         [:ui/button {:grid/row 0 :grid/col 0 :label "a"}]
                         [:ui/button {:grid/row 0 :grid/col 1 :label "b" :style {:width 40}}]])]
    (is (= cv/max-size (:max-width (first (:children d)))))
    (is (= 40.0 (double (:max-width (second (:children d))))) "an explicit width is kept")))

(deftest toggle-and-wrap
  (let [d (cv/translate [:ui/wrap {:gap 6 :run-gap 4 :test-id "chips"}
                         [:ui/toggle {:key "a" :label "Biceps" :checked true :on-toggle [:t "a"]}]
                         [:ui/toggle {:key "b" :label "Triceps"}]])
        [a b] (:children d)]
    (is (= :flow-pane (:fx/type d)))
    (is (= [6.0 4.0] [(:hgap d) (:vgap d)]))
    (is (= "chips" (:id d)))
    (is (= [:toggle-button :toggle-button] [(:fx/type a) (:fx/type b)]))
    (is (= ["a" "b"] [(:fx/key a) (:fx/key b)]) "chips keep their identity in the flow")
    (is (= [true false] [(:selected a) (:selected b)]))
    (is (= [Double/NEGATIVE_INFINITY Double/NEGATIVE_INFINITY] [(:min-width a) (:min-width b)])
        "toggle chips default to USE_PREF_SIZE so labels never crush into ellipsis")
    (is (= "Biceps" (:text a)))
    (is (= [:t "a"] (get-in a [:on-selected-changed ::cv/event])))
    (is (= :boolean (get-in a [:on-selected-changed ::cv/kind])))
    (is (not (contains? b :on-selected-changed)) "no handler, no listener"))
  (testing "a wrap grows inside a row (it needs a bounded width to break its runs)"
    (is (= :always (:h-box/hgrow (first (:children (cv/translate [:ui/row [:ui/wrap]])))))))
  (testing "toggle buttons stretch in a stretching column, like buttons"
    (is (= Double/MAX_VALUE (:max-width (first (:children (cv/translate [:ui/column [:ui/toggle {:label "x"}]]))))))))

(deftest row-layout-grow-and-margins
  (let [d (cv/translate [:ui/row {:gap 4 :align :center}
                         [:ui/text "Name"]
                         [:ui/text-input {:value ""}]
                         [:ui/spacer]
                         [:ui/button {:label "Go" :style {:margin [0 0 0 8]}}]])]
    (is (= :h-box (:fx/type d)))
    (is (= :center-left (:alignment d)))
    (is (= [nil :always :always nil] (mapv :h-box/hgrow (:children d)))
        "inputs and spacers grow inside rows")
    (is (= {:top 0.0 :right 0.0 :bottom 0.0 :left 8.0} (:h-box/margin (nth (:children d) 3))))))

(deftest column-justify-and-align
  (let [d (cv/translate [:ui/column {:align :center :justify :end} [:ui/text "x"]])]
    (is (= :bottom-center (:alignment d)))
    (is (false? (:fill-width d)))
    (is (nil? (:max-width (first (:children d)))) "no stretch unless :align :stretch")))

(deftest grid-tracks-and-cells
  (let [d (cv/translate [:ui/grid {:columns [120 {:fr 1}] :gap 6}
                         [:ui/text {:grid/row 0 :grid/col 0 :text "a"}]
                         [:ui/text-input {:grid/row 0 :grid/col 1 :grid/col-span 2 :value ""}]])
        prop-grid (cv/translate [:ui/grid {:columns [{:fr 1} {:fr 1} {:fr 2}] :gap 10}
                                 [:ui/text {:grid/row 0 :grid/col 0 :text "k1"}]])]
    (is (= :grid-pane (:fx/type d)))
    (is (= [{:fx/type :column-constraints :pref-width 120.0 :min-width 120.0}
            {:fx/type :column-constraints :hgrow :always :fill-width true}]
           (:column-constraints d)))
    (is (= [{:fx/type :column-constraints :percent-width 25.0 :fill-width true}
            {:fx/type :column-constraints :percent-width 25.0 :fill-width true}
            {:fx/type :column-constraints :percent-width 50.0 :fill-width true}]
           (:column-constraints prop-grid))
        "pure {:fr N} columns emit proportional :percent-width matching WPF Star tracks")
    (is (= [0 1 2] ((juxt :grid-pane/row :grid-pane/column :grid-pane/column-span) (second (:children d)))))))

(deftest box-style-css
  (let [d (cv/translate [:ui/box {:style {:background "#eef" :border {:width 1 :color "#99a"}
                                          :radius 6 :padding 4 :opacity 0.5}}
                         [:ui/text "x"]])]
    (is (= :stack-pane (:fx/type d)))
    (is (= (str "-fx-background-color: #eeeeff; -fx-background-radius: 6px; "
                "-fx-border-width: 1px; -fx-border-color: #9999aa; -fx-border-radius: 6px; "
                "-fx-opacity: 0.5;")
           (:style d)))
    (is (= {:top 4.0 :right 4.0 :bottom 4.0 :left 4.0} (:padding d)))))

(deftest controls
  (testing "checkbox and switch"
    (let [c (cv/translate [:ui/checkbox {:label "ok" :checked true :on-toggle [:a]}])]
      (is (= {:fx/type :check-box :text "ok" :selected true
              :on-selected-changed {::cv/event [:a] ::cv/kind :boolean}}
             c)))
    (is (= ["check-box" "cloview-switch"]
           (:style-class (cv/translate [:ui/switch {:checked false}])))))
  (testing "select maps labels back to option values"
    (let [s (cv/translate [:ui/select {:options [{:value :kg :label "Kilograms"} {:value :lb :label "Pounds"}]
                                       :value :lb :on-select [:units/set]}])]
      (is (= ["Kilograms" "Pounds"] (:items s)))
      (is (= "Pounds" (:value s)))
      (is (= {"Kilograms" :kg "Pounds" :lb} (get-in s [:on-value-changed ::cv/options])))))
  (testing "password inputs use the stock password-field"
    (is (= :password-field (:fx/type (cv/translate [:ui/text-input {:value "" :password? true}])))))
  (testing "image sources and :on-error"
    (is (= "https://example.com/a.png" (cv/image-url {:url "https://example.com/a.png"})))
    (is (re-find #"^file:" (cv/image-url {:file "clip.gif"})))
    (is (nil? (cv/image-url nil)))
    (let [img (cv/translate [:ui/image {:src {:file "missing.png"}
                                        :on-error [:img/failed]
                                        :style {:width 48 :height 32}}])]
      (is (= :cloview/image-view (:fx/type img)))
      (is (= {:file "missing.png"} (:cloview/image-src img)))
      (is (= {::cv/event [:img/failed] ::cv/kind :value} (:cloview/on-image-error img)))
      (is (= [48.0 32.0] [(:fit-width img) (:fit-height img)])))))

(deftest desktop-controls-variants-effects-and-fluent-theme
  (testing ":ui/progress, :ui/slider, :ui/divider, :ui/text-area"
    (is (= {:fx/type :progress-bar :progress 0.75}
           (cv/translate [:ui/progress {:value 0.75}])))
    (is (= -1.0 (:progress (cv/translate [:ui/progress {:value 0.5 :indeterminate? true}]))))
    (is (= 1.0 (:progress (cv/translate [:ui/progress {:value 2.0}]))))
    (let [sl (cv/translate [:ui/slider {:value 30 :min 10 :max 90 :step 5 :on-change [:sl/set]}])]
      (is (= :cloview/slider (:fx/type sl)))
      (is (= [10.0 90.0 30.0 5.0 true]
             [(:min sl) (:max sl) (:value sl) (:major-tick-unit sl) (:snap-to-ticks sl)]))
      (is (= {::cv/event [:sl/set] ::cv/kind :value} (:cloview/on-value-edited sl))))
    (is (= {:fx/type :separator :orientation :horizontal} (cv/translate [:ui/divider])))
    (is (= {:fx/type :separator :orientation :vertical} (cv/translate [:ui/divider {:orientation :vertical}])))
    (let [ta (cv/translate [:ui/text-area {:value "line1\nline2" :placeholder "Notes"
                                           :rows 6 :wrap? false :read-only? true
                                           :on-change [:notes/set]}])]
      (is (= :cloview/text-area (:fx/type ta)))
      (is (= "line1\nline2" (:text ta)))
      (is (= "Notes" (:prompt-text ta)))
      (is (= 6 (:pref-row-count ta)))
      (is (false? (:wrap-text ta)))
      (is (false? (:editable ta)))
      (is (= {::cv/event [:notes/set] ::cv/kind :string} (:cloview/on-text-edited ta))))
    (let [col (cv/translate [:ui/column
                             [:ui/progress {:value 0.2}]
                             [:ui/slider {:value 10}]
                             [:ui/divider]
                             [:ui/text-area {:value ""}]])
          row (cv/translate [:ui/row
                             [:ui/progress {:value 0.2}]
                             [:ui/slider {:value 10}]
                             [:ui/divider {:orientation :vertical}]
                             [:ui/text-area {:value ""}]])]
      (is (every? #(= Double/MAX_VALUE (:max-width %)) (:children col))
          "desktop controls stretch across columns")
      (is (= [:always :always nil :always] (mapv :h-box/hgrow (:children row)))
          "progress, slider and text-area grow in rows; vertical divider stays intrinsic")))
  (testing ":ui/interactive-plot pure cljfx description and optional event listeners"
    (let [cm {:width 640 :height 360 :panels [{:panel 1 :bbox {:left 40 :right 600 :top 20 :bottom 320}
                                               :domain {:x [0 4] :y [0 200]}}]}
          d (cv/translate [:ui/interactive-plot {:test-id "r-plot-bars"
                                                 :src {:file "/tmp/bars.png"}
                                                 :coordmap cm
                                                 :brush :x
                                                 :selection {:x-labels ["Q2" "Q3"]}
                                                 :on-brush [:plot/brushed]
                                                 :on-click [:plot/clicked]
                                                 :on-error [:plot/err]}])]
      (is (= :cloview/interactive-plot (:fx/type d)))
      (is (= "r-plot-bars" (:id d)))
      (is (= :crosshair (:cursor d)))
      (is (= [640.0 360.0] [(:pref-width d) (:pref-height d)]))
      (is (= {:file "/tmp/bars.png"} (get-in d [:cloview/plot-spec :src])))
      (is (= :x (get-in d [:cloview/plot-spec :brush])))
      (is (true? (get-in d [:cloview/plot-spec :controlled-selection?])))
      (is (= {:x-labels ["Q2" "Q3"]} (get-in d [:cloview/plot-spec :selection])))
      (is (= {::cv/event [:plot/brushed] ::cv/kind :value} (:cloview/on-plot-brush d)))
      (is (= {::cv/event [:plot/clicked] ::cv/kind :value} (:cloview/on-plot-click d)))
      (is (= {::cv/event [:plot/err] ::cv/kind :value} (:cloview/on-image-error d)))
      (is (not (contains? d :cloview/on-plot-hover))
          "omitting :on-hover attaches no listener so hover stays local to the Canvas")))
  (testing ":ui/webview pure cljfx description, flexible vs explicit sizing and optional listeners"
    (let [sized (cv/translate [:ui/webview {:test-id "r-widget-bars"
                                            :src {:file "/tmp/widget-bars.html"}
                                            :width 640
                                            :height 400
                                            :init-script "window.__ready = true;"
                                            :bridge-data {:clear_selection true}
                                            :on-message [:widget/msg]
                                            :on-load [:widget/loaded]
                                            :on-error [:widget/err]}])
          unsized-row (cv/translate [:ui/row [:ui/webview {:src {:html "<p>hi</p>"}}]])
          unsized-col (cv/translate [:ui/column [:ui/webview {:src {:url "https://example.com"}}]])]
      (is (= :cloview/webview (:fx/type sized)))
      (is (= "r-widget-bars" (:id sized)))
      (is (= [640.0 400.0 640.0 400.0]
             [(:pref-width sized) (:pref-height sized) (:max-width sized) (:max-height sized)]))
      (is (= {:has-src? true
              :src {:file "/tmp/widget-bars.html"}
              :background "#ffffff"
              :init-script "window.__ready = true;"
              :has-bridge-data? true
              :bridge-data {:clear_selection true}}
             (:cloview/webview-spec sized)))
      (is (= "#161b22"
             (get-in (binding [cv/*design-spec* {:design :modern :mode :dark}]
                       (cv/translate [:ui/webview {}]))
                     [:cloview/webview-spec :background]))
          "idle webview inherits active dark surface background")
      (is (= {::cv/event [:widget/msg] ::cv/kind :value} (:cloview/on-web-message sized)))
      (is (= {::cv/event [:widget/loaded] ::cv/kind :value} (:cloview/on-web-load sized)))
      (is (= {::cv/event [:widget/err] ::cv/kind :value} (:cloview/on-web-error sized)))
      (is (= :always (:h-box/hgrow (first (:children unsized-row))))
          "unsized webview grows horizontally in a row")
      (is (= :always (:v-box/vgrow (first (:children unsized-col))))
          "unsized webview grows vertically in a column")
      (is (not (contains? (first (:children unsized-row)) :cloview/on-web-message))
          "absent webview event handlers emit no listener keys")))
  (testing ":ui/markdown-view and :ui/stream-view pure cljfx descriptions and theme propagation"
    (let [md-d (binding [cv/*design-spec* {:design :modern :mode :dark}]
                 (cv/translate [:ui/markdown-view {:test-id "md-doc"
                                                   :markdown "# Title\n\nSee [doc:p1]."
                                                   :height 260
                                                   :on-citation-click [:doc/cite]
                                                   :on-link-click [:doc/link]
                                                   :on-copy-code [:doc/copy]
                                                   :on-load [:doc/loaded]
                                                   :on-error [:doc/err]}]))
          st-log (cv/translate [:ui/stream-view {:test-id "st-log"
                                                 :stream-id :job/stdout
                                                 :format :log
                                                 :max-lines 500
                                                 :follow-bottom? true
                                                 :on-follow-change [:job/follow]}])
          st-col (cv/translate [:ui/column [:ui/stream-view {:stream-id :llm/s1}]])]
      (is (= :cloview/markdown-view (:fx/type md-d)))
      (is (= "md-doc" (:id md-d)))
      (is (= 260.0 (:pref-height md-d)))
      (is (= [:modern :dark true true "# Title\n\nSee [doc:p1]."]
             ((juxt :design :theme :allow-html? :math? :markdown) (:cloview/markdown-spec md-d))))
      (is (= {::cv/event [:doc/cite] ::cv/kind :value} (:cloview/on-md-citation-click md-d)))
      (is (= {::cv/event [:doc/link] ::cv/kind :value} (:cloview/on-md-link-click md-d)))
      (is (= {::cv/event [:doc/copy] ::cv/kind :value} (:cloview/on-md-copy-code md-d)))
      (is (= :cloview/stream-view (:fx/type st-log)))
      (is (= [:job/stdout :log 500 true]
             ((juxt :stream-id :format :max-lines :follow-bottom?) (:cloview/stream-spec st-log))))
      (is (= {::cv/event [:job/follow] ::cv/kind :boolean}
             (:cloview/on-stream-follow-change st-log)))
      (is (= :always (:v-box/vgrow (first (:children st-col))))
          "unsized stream-view grows vertically inside a column")))
  (testing "button :variant across designs and explicit :style override"
    (let [p (cv/translate [:ui/button {:label "Save" :variant :primary}])
          cross (cv/translate [:ui/button {:label "Open" :variant :primary :design :gnome}])
          m (binding [cv/*design-spec* {:design :modern :mode :light}]
              (cv/translate [:ui/button {:label "Commit" :variant :primary}]))
          d (cv/translate [:ui/button {:label "Delete" :variant :danger :style {:radius 12}}])
          w (cv/translate [:ui/button {:label "Fixed" :style {:min-width 96}}])]
      (is (= ["button" "cloview-btn-primary"] (:style-class p)))
      (is (nil? (:style p)) "same-design variant uses pure Scene CSS so :hover/:pressed work in 0ms")
      (is (= Double/NEGATIVE_INFINITY (:min-width p)) "buttons default to USE_PREF_SIZE to prevent ellipsis")
      (is (= 96.0 (:min-width w)) "explicit :min-width overrides default USE_PREF_SIZE")
      (is (str/includes? (:style cross) "-fx-background-color: #3584e4;") "cross-design override emits inline Adwaita tokens")
      (is (nil? (:style m)) "Modern primary uses Scene CSS when *design-spec* matches")
      (is (= ["button" "cloview-btn-danger"] (:style-class d)))
      (is (= "-fx-background-radius: 12px; -fx-border-radius: 12px;" (:style d))
          "radius-only override emits radius CSS without clobbering hover background")))
  (testing ":shadow and :cursor style translation"
    (let [b (cv/translate [:ui/box {:style {:background "#fff" :shadow :md :cursor :hand}}
                           [:ui/text "card"]])]
      (is (= :hand (:cursor b)))
      (is (str/includes? (:style b) "-fx-effect: dropshadow(gaussian,"))))
  (testing "JavaFX Modena default, opt-in universal design systems and custom :stylesheets"
    (is (= [] (jfx-theme/stylesheets {})) "JavaFX defaults to native Modena (no custom stylesheet)")
    (is (= [(jfx-theme/modena-variant-uri)] (jfx-theme/effective-stylesheets {}))
        "runtime Modena scene attaches lightweight button-variant classes")
    (is (= [(jfx-theme/stylesheet-uri :fluent :light)] (jfx-theme/effective-stylesheets {:design :fluent})))
    (is (nil? (jfx-theme/resolve-design {})))
    (is (= [(jfx-theme/stylesheet-uri :fluent :light)]
           (jfx-theme/stylesheets {:design :fluent})))
    (is (= [(jfx-theme/stylesheet-uri :fluent :light)]
           (jfx-theme/stylesheets {:fluent? true})))
    (is (= [(jfx-theme/stylesheet-uri :gnome :dark)]
           (jfx-theme/stylesheets {:design :gnome :theme :dark})))
    (is (= [(jfx-theme/stylesheet-uri :modern :light) "file:///custom.css"]
           (jfx-theme/stylesheets {:design :modern :stylesheets ["file:///custom.css"]})))
    (is (= ["file:///custom.css"]
           (jfx-theme/stylesheets {:stylesheets ["file:///custom.css"]})))
    (is (str/includes? (jfx-theme/css :fluent :light) "#0F6CBD"))
    (is (str/includes? (jfx-theme/css :gnome :light) "#3584E4"))
    (is (str/includes? (jfx-theme/css :gnome :light) "999px"))
    (is (str/includes? (jfx-theme/css :modern :light) "#1F883D"))
    (is (str/includes? (jfx-theme/css :modern :dark) "#0D1117"))
    (let [dark-css (jfx-theme/css :fluent :dark)]
      (is (str/includes? dark-css "-fx-background-color: #18191C;"))
      (is (str/includes? dark-css ".split-pane {"))
      (is (str/includes? dark-css ".split-pane > .split-pane-divider {"))
      (is (str/includes? dark-css ".tab-pane > .tab-content-area {"))
      (is (str/includes? dark-css ".tab-pane > .tab-header-area > .headers-region > .tab:selected > .tab-container > .tab-label {"))
      (is (str/includes? dark-css ".scroll-pane > .corner {")))))

(deftest composites
  (testing "split view"
    (let [d (cv/translate [:ui/split-view {:ratio 0.3 :on-resize [:split/set]}
                           [:ui/text "left"] [:ui/text "right"]])]
      (is (= :cloview/split-pane (:fx/type d)))
      (is (= [0.3] (:divider-positions d)))
      (is (= {::cv/event [:split/set] ::cv/kind :ratio} (:cloview/on-divider-moved d)))
      (is (= 2 (count (:items d))))))
  (testing "tabs: selected id -> index, index -> id on change"
    (let [d (cv/translate [:ui/tabs {:selected :two :on-select [:tab/set]}
                           [:ui/tab {:id :one :label "One"} [:ui/text "1"]]
                           [:ui/tab {:id :two :label "Two"} [:ui/text "2"]]])]
      (is (= :cloview/tab-pane (:fx/type d)))
      (is (= 1 (:cloview/selected-index d)))
      (is (= ["One" "Two"] (mapv :text (:tabs d))))
      (is (= [:one :two] (get-in d [:cloview/on-selected-index-changed ::cv/options])))))
  (testing "modal lives off-tree in let-refs"
    (let [d (cv/translate [:ui/modal {:open? true :title "Confirm" :on-dismiss [:modal/close]}
                           [:ui/text "Sure?"]])
          stage (get-in d [:refs ::cv/modal])]
      (is (= :cloview/let-refs (:fx/type d)))
      (is (= {:fx/type :region :managed false :visible false} (:desc d)))
      (is (= [:stage true :application-modal "Confirm"]
             ((juxt :fx/type :showing :modality :title) stage)))
      (is (true? (get-in stage [:on-close-request ::cv/consume?])))))
  (testing "native escape hatch"
    (let [create (fn [] :node)
          d (cv/translate [:ui/native {:props {:n 1} :host {:create create}}])]
      (is (= {:fx/type :cloview/native :props {:n 1} :create create :update nil :dispose nil} d)))))

(deftest unknown-tags-fail-loudly
  (is (thrown-with-msg? Exception #"No cljfx adapter for :app/unknown"
                        (cv/translate [:app/unknown {}]))))

(deftest translate-cached-reuses-identical-subtrees-and-invalidates-on-theme-change
  (let [tcache (cv/make-translation-cache)
        left* (memo/memo-view (fn [label] [:ui/column {:key :left} [:ui/text {:text label}]]))
        right* (memo/memo-view (fn [n] [:ui/column {:key :right} [:ui/text {:text (str n)}]]))
        view (fn [label n] [:ui/row (left* label) (right* n)])
        d1 (cv/translate-cached tcache (view "Desk" 1))
        d2 (cv/translate-cached tcache (view "Desk" 2))]
    (is (identical? (first (:children d1)) (first (:children d2)))
        "unchanged memo-view subtree yields pointer-identical cljfx description map")
    (is (not (identical? (second (:children d1)) (second (:children d2)))))
    (let [d3 (binding [cv/*design-spec* {:design :fluent :mode :dark}]
               (cv/translate-cached tcache (view "Desk" 2)))]
      (is (not (identical? (first (:children d2)) (first (:children d3))))
          "changing *design-spec* invalidates cached descriptions"))))

(deftest selectable-text-and-context-menus
  (testing ":ui/text defaults to :label, and emits :cloview/selectable-text or read-only :cloview/text-area when :selectable? is true"
    (let [plain (cv/translate [:ui/text {:test-id "t0" :text "acm.org"}])
          sel (cv/translate [:ui/text {:test-id "t1"
                                       :text "research.acm.org"
                                       :selectable? true
                                       :style {:font-size 14 :font-weight :semibold :color "#0f6cbd"}}])
          fixed (cv/translate [:ui/text {:test-id "t2"
                                         :text "fixed.org"
                                         :selectable? true
                                         :style {:width 180}}])
          wrapped (cv/translate [:ui/text {:test-id "t3"
                                           :text "line 1\nline 2"
                                           :selectable? true
                                           :wrap? true}])]
      (is (= :label (:fx/type plain)))
      (is (= :cloview/selectable-text (:fx/type sel)))
      (is (= "research.acm.org" (:text sel)))
      (is (false? (:editable sel)))
      (is (false? (:focus-traversable sel)))
      (is (true? (:cloview/auto-width? sel)))
      (is (str/includes? (:style sel) "-fx-background-color: transparent;"))
      (is (str/includes? (:style sel) "-fx-border-width: 0;"))
      (is (str/includes? (:style sel) "-fx-text-fill: #0f6cbd;"))
      (is (false? (:cloview/auto-width? fixed))
          "explicit :width disables auto-width measurement so user width wins")
      (is (= 180.0 (:pref-width fixed)))
      (is (= :cloview/text-area (:fx/type wrapped)))
      (is (false? (:editable wrapped)))
      (is (true? (:wrap-text wrapped)))
      (is (= 2 (:pref-row-count wrapped)))))

  (testing ":context-menu on Control-backed tags vs Region layout containers"
    (let [menu [{:key :copy :label "Copy Domain" :on-press [:dom/copy "acm.org"]}
                {:divider? true}
                {:key :del :label "Delete" :disabled? true :on-press [:dom/del "acm.org"]}]
          txt-d (cv/translate [:ui/text {:text "acm.org" :selectable? true :context-menu menu}])
          lbl-d (cv/translate [:ui/text {:text "acm.org" :context-menu menu}])
          col-d (cv/translate [:ui/column {:context-menu menu} [:ui/text "inside"]])]
      (is (= {:fx/type :context-menu
              :items [{:fx/type :menu-item
                       :text "Copy Domain"
                       :disable false
                       :on-action {::cv/event [:dom/copy "acm.org"] ::cv/kind :none}}
                      {:fx/type :separator-menu-item}
                      {:fx/type :menu-item
                       :text "Delete"
                       :disable true
                       :on-action {::cv/event [:dom/del "acm.org"] ::cv/kind :none}}]}
             (:context-menu txt-d)))
      (is (= (:context-menu txt-d) (:context-menu lbl-d)))
      (is (= {::cv/event nil
              ::cv/kind :context-menu
              ::cv/items menu
              ::cv/consume? true}
             (:on-context-menu-requested col-d))))))
