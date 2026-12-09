;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.bridge.plot-test
  "Portable language-agnostic unit tests for `cloview.bridge.plot` (JVM, ClojureCLR,
  ClojureDart): `:plot/render` and `:widget/render` effects, single-in-flight request
  coalescing, per-spec `:backend` routing, error recovery, and `plot-view`,
  `interactive-plot-view`, and `widget-view`."
  (:require [clojure.test :refer [deftest is testing]]
            [cloview.bridge :as bridge]
            [cloview.bridge.loopback :as loopback]
            [cloview.bridge.plot :as plot]
            [cloview.bridge.protocol :as p]
            [cloview.core.store :as st]
            [cloview.core.tree :as t]))

(def ^:private loopback-manifest
  {:manifest_version 1
   :id "plot"
   :protocol p/protocol-version
   :command {:default ["worker" "serve"]}
   :start "on-launch"})

(def ^:private fake-bars-coordmap
  {:width 640
   :height 360
   :panels [{:panel 1
             :bbox {:left 40.0 :right 600.0 :top 20.0 :bottom 320.0}
             :domain {:x [0.5 4.5] :y [0.0 250.0]}
             :axes {:x {:kind "discrete"
                        :ticks [{:pos 1 :label "Q1"} {:pos 2 :label "Q2"}
                                {:pos 3 :label "Q3"} {:pos 4 :label "Q4"}]}
                    :y {:kind "continuous"
                        :ticks [{:pos 0 :label "0"} {:pos 200 :label "200"}]}}
             :items [{:index 1 :kind "bar" :x 1 :y 120
                      :xmin 0.65 :xmax 1.35 :ymin 0 :ymax 120
                      :bbox {:left 61.0 :right 159.0 :top 176.0 :bottom 320.0}
                      :label "Q1"}]}]})

(defn- fake-viz-worker
  "Language-neutral in-process stand-in answering `plot/render` and `widget/render`; while
  `hold?` is true, responses wait in `held`."
  [held hold? seen]
  (fn [{:keys [method params]} {:keys [respond! fail!]}]
    (cond
      (= "plot/render" method)
      (do
        (swap! seen conj (assoc params :_method method))
        (let [answer (fn []
                       (if (= "broken" (:plot params))
                         (fail! -32050 "column 'kg' missing" {:plot "broken"})
                         (respond! (cond-> {:path (str "/tmp/cloview-viz/" (:tag params) "." (:format params))
                                            :width_px (* (:width params) (:scale params))
                                            :height_px (* (:height params) (:scale params))
                                            :format (:format params)
                                            :ms 9}
                                     (= "category_bars" (:plot params))
                                     (assoc :coordmap (assoc fake-bars-coordmap
                                                             :width (:width params)
                                                             :height (:height params)))))))]
          (if @hold? (swap! held conj {:method method :params params :answer answer}) (answer))))

      (= "widget/render" method)
      (do
        (swap! seen conj (assoc params :_method method))
        (let [answer (fn []
                       (if (= "broken_widget" (:widget params))
                         (fail! -32050 "widget function did not return a widget" {:widget "broken_widget"})
                         (respond! {:path (str "/tmp/cloview-viz/widget-" (:tag params) ".html")
                                    :widget (:widget params)
                                    :format "html"
                                    :width (:width params)
                                    :height (:height params)
                                    :ms 15})))]
          (if @hold? (swap! held conj {:method method :params params :answer answer}) (answer)))))))

(defn- make-store []
  (let [store (st/create-store {:db {}})]
    (st/register-handlers!
     {:events-fx {:app/chart (fn [_ [_ w]]
                               {:plot/render {:id :trend
                                              :plot "weight_trend"
                                              :data {:date ["2026-10-01" "2026-10-08"] :kg [71.2 70.8]}
                                              :width w
                                              :height 300}})
                  :app/bars (fn [_ [_ w]]
                              {:plot/render {:id :bars
                                             :plot "category_bars"
                                             :data {:cat ["Q1" "Q2" "Q3" "Q4"]
                                                    :val [120 210 220 180]}
                                             :width w
                                             :height 360}})
                  :app/broken-plot (fn [_ _]
                                     {:plot/render {:id :charts/bad :plot "broken" :format "svg"}})
                  :app/widget (fn [_ [_ w]]
                                {:widget/render {:id :sales/plotly
                                                 :widget "plotly_bars"
                                                 :data {:cat ["Q1" "Q2"] :val [120 210]}
                                                 :width w
                                                 :height 380
                                                 :background "#ffffff"}})
                  :app/broken-widget (fn [_ _]
                                       {:widget/render {:id :widgets/bad :widget "broken_widget"}})}})
    store))

(deftest plots-and-interactive-views-through-store
  (let [held (atom []) hold? (atom false) seen (atom [])
        store (make-store)
        pstate #(plot/plot-state (st/db store) %)
        pview (fn [id] (t/normalize (plot/plot-view (st/db store) id {})))]
    (bridge/install! {:manifests [loopback-manifest]
                      :transport-fn (loopback/transport-fn (fake-viz-worker held hold? seen))
                      :dispatch! (fn [ev] (st/dispatch! store ev))})
    (plot/install!)
    (is (= "No plot yet" (get-in (pview :trend) [:props :text])))
    (testing "static plot/render lifecycle and default test-id"
      (st/dispatch! store [:app/chart 600])
      (is (= :ready (:status (pstate :trend))))
      (is (= {:path "/tmp/cloview-viz/trend-1.png"
              :width 600 :height 300 :width-px 1200 :height-px 600
              :format "png" :ms 9}
             (:image (pstate :trend))))
      (let [tree (pview :trend)
            img (t/find-by-test-id tree "plot-trend")]
        (is (empty? (t/problems tree)))
        (is (= {:file "/tmp/cloview-viz/trend-1.png"} (get-in img [:props :src])))
        (is (= {:width 600 :height 300} (get-in img [:props :style])))
        (is (nil? (t/find-by-test-id tree "plot-trend-note")))))
    (testing "single-in-flight coalescing on [:cloview/plots id]"
      (reset! hold? true)
      (st/dispatch! store [:app/chart 700])
      (st/dispatch! store [:app/chart 800])
      (st/dispatch! store [:app/chart 900])
      (is (= 1 (count @held)))
      (is (= 700 (get-in (first @held) [:params :width])))
      (is (= 900 (get-in (pstate :trend) [:pending :width])))
      (is (= "Updating the plot..."
             (get-in (t/find-by-test-id (pview :trend) "plot-trend-note") [:props :text])))
      ((:answer (first @held)))
      (is (= 2 (count @held)))
      (is (= 900 (get-in (second @held) [:params :width])))
      ((:answer (second @held)))
      (is (= :ready (:status (pstate :trend))))
      (is (= 900 (get-in (pstate :trend) [:image :width])))
      (is (nil? (:pending (pstate :trend)))))
    (testing "plot error handling and validation"
      (reset! hold? false)
      (st/dispatch! store [:app/broken-plot])
      (is (= :failed (:status (pstate :charts/bad))))
      (is (= "The plot could not be drawn: column 'kg' missing"
             (get-in (pview :charts/bad) [:props :text])))
      (is (thrown? #?(:cljd dynamic :default clojure.lang.ExceptionInfo)
                   (plot/request-fx {} {:plot "x"})))
      (is (thrown? #?(:cljd dynamic :default clojure.lang.ExceptionInfo)
                   (plot/request-fx {} {:id :x :plot "x" :format "gif"}))))
    (testing "Tier 1 interactive-plot-view and coordmap alignment during updates"
      (let [iview (fn [opts] (t/normalize (plot/interactive-plot-view (st/db store) :bars opts)))]
        (is (= "No plot yet" (get-in (iview {}) [:props :text])))
        (st/dispatch! store [:app/bars 640])
        (is (= :ready (:status (pstate :bars))))
        (let [tree (iview {:brush :x
                           :selection {:x-labels ["Q1"]}
                           :design :modern
                           :on-brush [:bars/brushed]
                           :on-click [:bars/clicked]})
              pnode (t/find-by-test-id tree "plot-bars")]
          (is (empty? (t/problems tree)))
          #?(:cljd (is (= :ui/image (:tag pnode)))
             :default (do
                        (is (= :ui/interactive-plot (:tag pnode)))
                        (is (= {:file "/tmp/cloview-viz/bars-1.png"} (get-in pnode [:props :src])))
                        (is (= 640 (get-in pnode [:props :coordmap :width])))
                        (is (= [:bars/brushed] (get-in pnode [:props :on-brush])))
                        (is (= [:bars/clicked] (get-in pnode [:props :on-click]))))))))
    (bridge/stop! :plot)))

(deftest widgets-and-webview-bridge-views-through-store
  (let [held (atom []) hold? (atom false) seen (atom [])
        store (make-store)
        wstate #(plot/widget-state (st/db store) %)
        wview (fn [id opts] (t/normalize (plot/widget-view (st/db store) id opts)))]
    (bridge/install! {:manifests [loopback-manifest]
                      :transport-fn (loopback/transport-fn (fake-viz-worker held hold? seen))
                      :dispatch! (fn [ev] (st/dispatch! store ev))})
    (plot/install!)
    (is (= "No widget yet" (get-in (wview :sales/plotly {}) [:props :text])))
    (testing "widget/render lifecycle, :on-select alias, :on-message and :bridge-data wiring"
      (st/dispatch! store [:app/widget 640])
      (is (= :ready (:status (wstate :sales/plotly))))
      (is (= {:path "/tmp/cloview-viz/widget-sales_plotly-1.html"
              :widget "plotly_bars"
              :width 640
              :height 380
              :format "html"
              :ms 15}
             (:widget (wstate :sales/plotly))))
      (let [tree-sel (wview :sales/plotly {:on-select [:sales/selected]
                                           :bridge-data {:clear_selection true}
                                           :init-script "window.__init = 1;"
                                           :on-load [:sales/loaded]
                                           :on-error [:sales/err]})
            wnode-sel (t/find-by-test-id tree-sel "widget-sales-plotly")
            tree-msg (wview :sales/plotly {:on-message [:sales/msg]
                                           :on-select [:sales/ignored-alias]})
            wnode-msg (t/find-by-test-id tree-msg "widget-sales-plotly")]
        (is (empty? (t/problems tree-sel)))
        (is (empty? (t/problems tree-msg)))
        #?(:cljd
           (is (= :ui/text (:tag wnode-sel)))
           :default
           (do
             (is (= :ui/webview (:tag wnode-sel)))
             (is (= {:file "/tmp/cloview-viz/widget-sales_plotly-1.html"}
                    (get-in wnode-sel [:props :src])))
             (is (= [640 380]
                    [(get-in wnode-sel [:props :width])
                     (get-in wnode-sel [:props :height])]))
             (is (= {:clear_selection true} (get-in wnode-sel [:props :bridge-data])))
             (is (= "window.__init = 1;" (get-in wnode-sel [:props :init-script])))
             (is (= [:sales/selected] (get-in wnode-sel [:props :on-message]))
                 ":on-select aliases to :on-message when :on-message is omitted")
             (is (= [:sales/msg] (get-in wnode-msg [:props :on-message]))
                 "explicit :on-message takes precedence over :on-select")
             (is (= [:sales/loaded] (get-in wnode-sel [:props :on-load])))
             (is (= [:sales/err] (get-in wnode-sel [:props :on-error])))))
      (let [tree-fill (wview :sales/plotly {:fill-width? true
                                            :style {:height 560 :background "#161b22"}})
            wnode-fill (t/find-by-test-id tree-fill "widget-sales-plotly")
            tree-fill-w (wview :sales/plotly {:fill-width? true
                                              :style {:width 900}})]
        (is (empty? (t/problems tree-fill)))
        (is (empty? (t/problems tree-fill-w)))
        #?(:cljd
           (is (= :ui/text (:tag wnode-fill)))
           :default
           (do
             (is (not (contains? (:props wnode-fill) :width))
                 ":fill-width? omits fixed :width prop so :ui/webview stretches edge-to-edge")
             (is (= {:height 560 :background "#161b22"}
                    (get-in wnode-fill [:props :style])))
             (is (= {:width 900 :height 380}
                    (get-in (t/find-by-test-id tree-fill-w "widget-sales-plotly") [:props :style]))
                 "explicit :width in :style is still preserved"))))))
    (testing "single-in-flight coalescing on [:cloview/widgets id] keeps previous widget mounted"
      (reset! hold? true)
      (st/dispatch! store [:app/widget 720])
      (st/dispatch! store [:app/widget 840])
      (st/dispatch! store [:app/widget 960])
      (is (= 1 (count @held)))
      (is (= 720 (get-in (first @held) [:params :width])))
      (is (= 960 (get-in (wstate :sales/plotly) [:pending :width])))
      (let [updating (wview :sales/plotly {})]
        (is (empty? (t/problems updating)))
        (is (= "Updating the widget..."
               (get-in (t/find-by-test-id updating "widget-sales-plotly-note") [:props :text])))
        #?(:cljd
           (is (some? (t/find-by-test-id updating "widget-sales-plotly")))
           :default
           (is (= {:file "/tmp/cloview-viz/widget-sales_plotly-1.html"}
                  (get-in (t/find-by-test-id updating "widget-sales-plotly") [:props :src]))
               "previous HTML bundle stays mounted while new widget renders")))
      ((:answer (first @held)))
      (is (= 2 (count @held)))
      (is (= 960 (get-in (second @held) [:params :width])) "840 was superseded")
      ((:answer (second @held)))
      (is (= :ready (:status (wstate :sales/plotly))))
      (is (= 960 (get-in (wstate :sales/plotly) [:widget :width])))
      (is (nil? (:pending (wstate :sales/plotly)))))
    (testing "widget failure state and spec validation"
      (reset! hold? false)
      (st/dispatch! store [:app/broken-widget])
      (is (= :failed (:status (wstate :widgets/bad))))
      (is (= "The widget could not be drawn: widget function did not return a widget"
             (get-in (wview :widgets/bad {}) [:props :text])))
      (is (thrown? #?(:cljd dynamic :default clojure.lang.ExceptionInfo)
                   (plot/widget-request-fx {} {:widget "plotly_bars"})))
      (is (thrown? #?(:cljd dynamic :default clojure.lang.ExceptionInfo)
                   (plot/widget-request-fx {} {:id :w :widget ""}))))
    (bridge/stop! :plot)))
