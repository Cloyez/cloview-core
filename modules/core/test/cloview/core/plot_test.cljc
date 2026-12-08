;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.plot-test
  (:require [clojure.test :refer [deftest is testing]]
            [cloview.core.plot :as plot]))

(def ^:private sample-bar-coordmap
  {:width 640
   :height 360
   :panels
   [{:panel 1
     :bbox {:left 40.0 :right 600.0 :top 20.0 :bottom 320.0}
     :domain {:x [0.5 4.5] :y [0.0 250.0]}
     :axes {:x {:kind "discrete"
                :ticks [{:pos 1 :label "Q1"}
                        {:pos 2 :label "Q2"}
                        {:pos 3 :label "Q3"}
                        {:pos 4 :label "Q4"}]}
            :y {:kind "continuous"
                :ticks [{:pos 0 :label "0"}
                        {:pos 100 :label "100"}
                        {:pos 200 :label "200"}]}}
     :items [{:index 1 :kind "bar" :x 1 :y 120
              :xmin 0.65 :xmax 1.35 :ymin 0 :ymax 120
              :bbox {:left 61.0 :right 159.0 :top 176.0 :bottom 320.0}
              :label "Q1"}
             {:index 2 :kind "bar" :x 2 :y 210
              :xmin 1.65 :xmax 2.35 :ymin 0 :ymax 210
              :bbox {:left 201.0 :right 299.0 :top 68.0 :bottom 320.0}
              :label "Q2"}
             {:index 3 :kind "bar" :x 3 :y 220
              :xmin 2.65 :xmax 3.35 :ymin 0 :ymax 220
              :bbox {:left 341.0 :right 439.0 :top 56.0 :bottom 320.0}
              :label "Q3"}
             {:index 4 :kind "bar" :x 4 :y 180
              :xmin 3.65 :xmax 4.35 :ymin 0 :ymax 180
              :bbox {:left 481.0 :right 579.0 :top 104.0 :bottom 320.0}
              :label "Q4"}]}]})

(def ^:private sample-date-coordmap
  {:width 640
   :height 360
   :panels
   [{:panel 1
     :bbox {:left 60.0 :right 620.0 :top 20.0 :bottom 320.0}
     :domain {:x [20727.0 20734.0] :y [70.0 72.0]}
     :axes {:x {:kind "date"
                :ticks [{:pos 20727 :label "Oct 01"}
                        {:pos 20730 :label "Oct 04"}
                        {:pos 20734 :label "Oct 08"}]}
            :y {:kind "continuous"
                :ticks [{:pos 70.0 :label "70.0"}
                        {:pos 71.0 :label "71.0"}
                        {:pos 72.0 :label "72.0"}]}}
     :items [{:index 1 :kind "point" :x 20727 :y 71.2
              :px 60.0 :py 140.0 :label "2026-10-01"}
             {:index 2 :kind "point" :x 20730 :y 71.0
              :px 300.0 :py 170.0 :label "2026-10-04"}
             {:index 3 :kind "point" :x 20734 :y 70.8
              :px 620.0 :py 200.0 :label "2026-10-08"}]}]})

(deftest affine-transforms-and-panel-lookup
  (let [panel (first (:panels sample-bar-coordmap))]
    (testing "find-panel strictly inside and clamped outside"
      (is (= 1 (:panel (plot/find-panel sample-bar-coordmap 120.0 200.0))))
      (is (nil? (plot/find-panel sample-bar-coordmap 10.0 200.0)))
      (is (= 1 (:panel (plot/find-panel sample-bar-coordmap 10.0 200.0 true)))))
    (testing "bidirectional data->px and px->data with inverted Y axis"
      (is (= [40.0 320.0] (plot/data->px panel [0.5 0.0])))
      (is (= [600.0 20.0] (plot/data->px panel [4.5 250.0])))
      (is (= [320.0 170.0] (plot/data->px panel [2.5 125.0])))
      (is (= [0.5 0.0] (plot/px->data panel [40.0 320.0])))
      (is (= [4.5 250.0] (plot/px->data panel [600.0 20.0])))
      (is (= [2.5 125.0] (plot/px->data panel [320.0 170.0]))))))

(deftest axis-value-formatting-portable
  (testing "discrete axis snaps to ticks"
    (let [ax (get-in sample-bar-coordmap [:panels 0 :axes :x])]
      (is (= "Q1" (plot/format-axis-value ax 1.0)))
      (is (= "Q2" (plot/format-axis-value ax 2.22)))
      (is (= "Q3" (plot/format-axis-value ax 2.85)))
      (is (= "Q4" (plot/format-axis-value ax 4.4)))))
  (testing "date and datetime axes via Howard Hinnant civil-from-days"
    (is (= "1970-01-01" (plot/days->iso-date 0)))
    (is (= "1969-12-31" (plot/days->iso-date -1)))
    (is (= "2000-02-29" (plot/days->iso-date (plot/iso-date->days "2000-02-29"))))
    (is (= "2026-10-01" (plot/days->iso-date 20727)))
    (is (= 20727 (plot/iso-date->days "2026-10-01")))
    (is (= "2026-10-04" (plot/format-axis-value {:kind "date"} 20730.1)))
    (is (= "2026-10-01 12:30"
           (plot/format-axis-value {:kind "datetime"} (+ (* 20727 86400) (* 12 3600) (* 30 60))))))
  (testing "continuous axis adaptive precision with zero host float formatting"
    (is (= "125" (plot/format-axis-value {:kind "continuous"} 125.4 [0 250])))
    (is (= "71.2" (plot/format-axis-value {:kind "continuous"} 71.2 [60 90])))
    (is (= "71.25" (plot/format-axis-value {:kind "continuous"} 71.25 [70 72])))
    (is (= "0.125" (plot/format-axis-value {:kind "continuous"} 0.125 [0 0.5])))
    (is (= "0" (plot/format-axis-value {:kind "continuous"} -0.0001 [0 10])))
    (is (= "-3.05" (plot/format-axis-value {:kind "continuous"} -3.05 [-5 0])))))

(deftest item-picking-and-hover-info
  (testing "bar hit-testing"
    (let [hit (plot/pick-item sample-bar-coordmap 250.0 200.0)]
      (is (some? hit))
      (is (= 1 (:panel hit)))
      (is (= "Q2" (get-in hit [:item :label])))
      (is (= "Q2" (:x-label hit)))
      (is (= "210" (:y-label hit))))
    (is (nil? (plot/pick-item sample-bar-coordmap 180.0 200.0))
        "gap between bars returns nil"))
  (testing "point hit-testing within radius"
    (let [hit (plot/pick-item sample-date-coordmap 306.0 166.0)]
      (is (some? hit))
      (is (= "2026-10-04" (get-in hit [:item :label])))
      (is (= "2026-10-04" (:x-label hit)))
      (is (= "71" (:y-label hit))))
    (is (nil? (plot/pick-item sample-date-coordmap 320.0 170.0))
        "20px away exceeds default 10px hit radius"))
  (testing "hover-info returns crosshair coordinates inside panel and nil outside"
    (let [h (plot/hover-info sample-bar-coordmap 250.0 170.0)]
      (is (some? h))
      (is (= "Q2" (:x-label h)))
      (is (= "125" (:y-label h)))
      (is (= "Q2" (get-in h [:hit :item :label]))))
    (is (nil? (plot/hover-info sample-bar-coordmap 10.0 170.0)))))

(deftest range-brushing-and-persisted-selection
  (testing "tiny drag (< 4px) is treated as click (returns nil)"
    (is (nil? (plot/compute-brush sample-bar-coordmap [220.0 150.0] [222.5 155.0] :x))))
  (testing "horizontal :x brush across Q2 and Q3 bars"
    (let [b (plot/compute-brush sample-bar-coordmap [190.0 180.0] [450.0 120.0] :x)]
      (is (some? b))
      (is (= :x (:mode b)))
      (is (= {:left 190.0 :right 450.0 :top 20.0 :bottom 320.0} (:rect b))
          ":x brush spans full panel height")
      (is (= ["Q2" "Q3"] (:x-labels b)))
      (is (= "Q2" (:x-min-label b)))
      (is (= "Q3" (:x-max-label b)))
      (is (= 2 (:count b)))
      (is (= 430 (:y-sum b)))
      (is (= "Q2 .. Q3 (2 bars, sum 430)" (:summary-label b)))))
  (testing "dragging beyond panel bounds clamps cleanly to panel bbox"
    (let [b (plot/compute-brush sample-bar-coordmap [340.0 150.0] [999.0 500.0] :x)]
      (is (= 600.0 (get-in b [:rect :right])))
      (is (= ["Q3" "Q4"] (:x-labels b)))
      (is (= 400 (:y-sum b)))))
  (testing ":y and :xy brushing"
    (let [by (plot/compute-brush sample-bar-coordmap [100.0 200.0] [120.0 50.0] :y)
          bxy (plot/compute-brush sample-date-coordmap [55.0 130.0] [320.0 180.0] :xy)]
      (is (= :y (:mode by)))
      (is (= [40.0 600.0] [(get-in by [:rect :left]) (get-in by [:rect :right])]))
      (is (= :xy (:mode bxy)))
      (is (= 2 (:count bxy)))
      (is (= ["2026-10-01" "2026-10-04"] (:x-labels bxy)))))
  (testing "selection->brush reconstructs pixel rects from :x-labels, :x-range, :y-range and ISO dates"
    (let [from-labels (plot/selection->brush sample-bar-coordmap {:x-labels ["Q2" "Q3"]} :x)
          from-xrange (plot/selection->brush sample-bar-coordmap {:x-range [1.6 3.4]} :x)
          from-dates (plot/selection->brush sample-date-coordmap
                                            {:x-range ["2026-10-01" "2026-10-04"]} :x)
          from-yrange (plot/selection->brush sample-date-coordmap {:y-range [70.9 71.3]} :y)]
      (is (= ["Q2" "Q3"] (:x-labels from-labels)))
      (is (= 430 (:y-sum from-labels)))
      (is (= [20.0 320.0] [(get-in from-labels [:rect :top]) (get-in from-labels [:rect :bottom])]))
      (is (= ["Q2" "Q3"] (:x-labels from-xrange)))
      (is (= 2 (:count from-dates)))
      (is (= "2026-10-01" (:x-min-label from-dates)))
      (is (= "2026-10-04" (:x-max-label from-dates)))
      (is (= :y (:mode from-yrange)))
      (is (= 2 (:count from-yrange))))))
