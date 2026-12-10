;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.components-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [cloview.core.components :as c]
            [cloview.core.reconcile :as r]
            [cloview.core.store :as st]
            [cloview.core.tree :as t]))

(def muscle-options
  [{:id "pectoralis-major" :label "Pectoralis major"}
   {:id "trapezius" :label "Trapezius"}
   {:id "biceps" :label "Biceps"}])

(deftest chip-group-structure
  (let [n (t/normalize [c/chip-group {:options muscle-options
                                      :selected #{"trapezius"}
                                      :on-toggle [:filter/toggle :muscles]
                                      :on-clear [:filter/clear :muscles]
                                      :test-id "muscles"}])
        chips (filter #(= :ui/toggle (:tag %)) (:children n))
        clear (t/find-by-test-id n "muscles/clear")]
    (is (= :ui/wrap (:tag n)))
    (is (= "muscles" (get-in n [:props :test-id])))
    (is (= ["pectoralis-major" "trapezius" "biceps"] (mapv :key chips)) "chips keyed by option id, order kept")
    (is (= [false true false] (mapv #(get-in % [:props :checked]) chips)))
    (is (= [:filter/toggle :muscles "biceps"] (get-in (last chips) [:props :on-toggle])))
    (is (= "Biceps" (get-in (last chips) [:props :label])))
    (is (= [:filter/clear :muscles] (get-in clear [:props :on-press])))
    (is (not (get-in clear [:props :disabled?])))
    (is (= [] (t/problems n)))))

(deftest chip-group-edge-cases
  (testing "nothing selected: clear is disabled; no :on-clear: no button"
    (let [n (t/normalize [c/chip-group {:options muscle-options :selected [] :on-clear [:clear]}])]
      (is (true? (get-in (last (:children n)) [:props :disabled?])))))
  (is (not-any? #(= :ui/button (:tag %))
                (:children (t/normalize [c/chip-group {:options muscle-options}]))))
  (testing "empty options show the empty text and keep the :ui/wrap root"
    (let [n (t/normalize [c/chip-group {:options [] :empty-text "No equipment yet"}])]
      (is (= :ui/wrap (:tag n)))
      (is (= "No equipment yet" (get-in (first (:children n)) [:props :text])))))
  (testing "a disabled option, and labels default to ids"
    (let [n (t/normalize [c/chip-group {:options [{:id "low"} {:id "high" :disabled? true}]}])]
      (is (= ["low" "high"] (mapv #(get-in % [:props :label]) (:children n))))
      (is (= [nil true] (mapv #(get-in % [:props :disabled?]) (:children n)))))))

(st/reg-event-db :ct/toggle (fn [db [_ dim id on?]] (update db dim (if on? conj disj) id)))

(deftest chip-toggle-round-trip-through-the-reconciler
  ;; the path the WPF host takes: user toggles -> event -> db -> nothing written back;
  ;; an external db change -> exactly one :checked patch, its echo swallowed
  (let [events (atom [])
        store (st/create-store {:db {:muscles #{}} :on-event (fn [e _] (swap! events conj e))})
        view (fn [db] [c/chip-group {:options muscle-options :selected (:muscles db)
                                     :on-toggle [:ct/toggle :muscles] :test-id "m"}])
        mock (r/mock-host {:echo-controlled? true})
        rctx (r/create-reconciler (:ops mock) {:dispatch! #(st/dispatch! store %)})]
    (r/render! rctx (view (st/db store)))
    (let [chip (r/handle-by-test-id rctx "m/trapezius")]
      (r/clear-log! mock)
      (r/mock-fire! mock chip :on-toggle true)
      (is (= #{"trapezius"} (:muscles (st/db store))))
      (r/render! rctx (view (st/db store)))
      (is (= [] (r/op-log mock)) "the host already shows the toggled state: nothing is written back")
      (st/dispatch! store [:ct/toggle :muscles "trapezius" false])
      (r/render! rctx (view (st/db store)))
      (is (= [[:patch chip {:checked false}]] (r/op-log mock)) "an external change is one patch")
      (is (= [[:ct/toggle :muscles "trapezius" true] [:ct/toggle :muscles "trapezius" false]] @events)
          "the mock's synchronous echo of the programmatic write was not dispatched"))))

(def calendar-fixture
  ;; 2026-10: Thursday the 1st, so the grid starts on Monday 2026-09-28
  {:month "2026-10"
   :weekdays ["Mon" "Tue" "Wed" "Thu" "Fri" "Sat" "Sun"]
   :cells (vec (concat
                [{:date "2026-09-28" :day 28 :in-month? false :duration-min 0.0 :sets 0
                  :planned-items 0 :completed-items 0 :plan-complete? false}
                 {:date nil :day nil :in-month? false :duration-min 0.0 :sets 0
                  :planned-items 0 :completed-items 0 :plan-complete? false}
                 {:date "2026-09-30" :day 30 :in-month? false :duration-min 0.0 :sets 0
                  :planned-items 0 :completed-items 0 :plan-complete? false}
                 {:date "2026-10-01" :day 1 :in-month? true :duration-min 44.6 :sets 2
                  :planned-items 2 :completed-items 1 :plan-complete? false}]
                (for [d (range 2 40)]
                  {:date (str "2026-10-" (if (< d 10) (str "0" d) d)) :day d :in-month? true
                   :duration-min 0.0 :sets 0 :planned-items 0 :completed-items 0 :plan-complete? false})))})

(deftest month-grid-structure
  (let [n (t/normalize [c/month-grid {:calendar calendar-fixture
                                      :selected "2026-10-01"
                                      :today "2026-10-02"
                                      :kcal {"2026-10-01" 312.4}
                                      :on-select [:calendar/select-date]
                                      :on-prev [:calendar/prev] :on-next [:calendar/next]
                                      :on-today [:calendar/today]
                                      :test-id "cal"}])
        grid (second (:children n))
        cells (filter #(= :ui/button (:tag %)) (:children grid))
        oct1 (t/find-by-test-id n "cal/2026-10-01")]
    (is (= :ui/column (:tag n)))
    (is (= 49 (count (:children grid))) "7 weekday names + 42 cells")
    (is (= 42 (count cells)))
    (is (= [0 0] [(get-in (first cells) [:props :grid/col]) (dec (get-in (first cells) [:props :grid/row]))]))
    (is (= [6 6] [(get-in (last cells) [:props :grid/col]) (get-in (last cells) [:props :grid/row])]))
    (testing "every value is written out; the selection is bracketed (not colour only)"
      (is (= "[1]\n2 sets · 44.6 min\n312 kcal\n1/2 done" (get-in oct1 [:props :label])))
      (is (str/includes? (get-in (t/find-by-test-id n "cal/2026-10-02") [:props :label]) "(today)")))
    (is (= [:calendar/select-date "2026-10-01"] (get-in oct1 [:props :on-press])))
    (testing "adjacent-month cells select their exact date; blank cells emit nothing"
      (is (= [:calendar/select-date "2026-09-28"] (get-in (first cells) [:props :on-press])))
      (is (nil? (get-in (second cells) [:props :on-press])))
      (is (true? (get-in (second cells) [:props :disabled?]))))
    (is (= [] (t/problems n)))))

(deftest month-grid-unknown-energy-and-bounds
  (let [cal (assoc calendar-fixture :month "1900-01")
        n (t/normalize [c/month-grid {:calendar cal :on-prev [:p] :on-next [:n] :test-id "cal"}])]
    (is (true? (get-in (t/find-by-test-id n "cal/prev") [:props :disabled?])) "1900-01 is the lower bound")
    (is (nil? (get-in (t/find-by-test-id n "cal/prev") [:props :on-press])))
    (is (= [:n] (get-in (t/find-by-test-id n "cal/next") [:props :on-press])))
    (is (str/includes? (get-in (t/find-by-test-id n "cal/2026-10-01") [:props :label]) "? kcal")
        "activity without a known kcal value is shown as unknown, never 0"))
  (let [n (t/normalize [c/month-grid {:calendar (assoc calendar-fixture :month "2100-12")
                                      :on-prev [:p] :on-next [:n] :test-id "cal"}])]
    (is (true? (get-in (t/find-by-test-id n "cal/next") [:props :disabled?])) "2100-12 is the upper bound")))

(deftest design-system-composites
  (testing "section-header"
    (let [n (t/normalize [c/section-header {:title "Portfolio"
                                            :subtitle "Live positions"
                                            :trailing [:ui/button {:test-id "refresh" :label "Refresh"}]
                                            :test-id "sec"}])]
      (is (= :ui/row (:tag n)))
      (is (= "Portfolio" (get-in (t/find-by-test-id n "sec/title") [:props :text])))
      (is (= "Live positions" (get-in (t/find-by-test-id n "sec/subtitle") [:props :text])))
      (is (= "Refresh" (get-in (t/find-by-test-id n "refresh") [:props :label])))
      (is (= [] (t/problems n)))))
  (testing "card with header and children"
    (let [n (t/normalize [c/card {:title "Summary"
                                  :subtitle "Updated today"
                                  :trailing [c/badge {:text "OK" :tone :success :test-id "b"}]
                                  :shadow :md
                                  :test-id "card-1"}
                          [:ui/text {:test-id "body" :text "Card content"}]])]
      (is (= :ui/column (:tag n)))
      (is (= :md (get-in n [:props :style :shadow])))
      (is (= "Summary" (get-in (t/find-by-test-id n "card-1/title") [:props :text])))
      (is (= "OK" (get-in (t/find-by-test-id n "b/text") [:props :text])))
      (is (= "Card content" (get-in (t/find-by-test-id n "body") [:props :text])))
      (is (= [] (t/problems n)))))
  (testing "badge across all tones and dark theme"
    (doseq [tone [:neutral :accent :success :warning :danger]]
      (let [n (t/normalize [c/badge {:text (name tone) :tone tone :theme :dark :test-id "pill"}])]
        (is (= :ui/box (:tag n)))
        (is (= (name tone) (get-in (t/find-by-test-id n "pill/text") [:props :text])))
        (is (= [] (t/problems n))))))
  (testing "stat-card"
    (let [n (t/normalize [c/stat-card {:label "Sharpe Ratio"
                                       :value "1.84"
                                       :hint "+0.12 vs benchmark"
                                       :tone :accent
                                       :test-id "kpi"}])]
      (is (= :ui/column (:tag n)))
      (is (= "Sharpe Ratio" (get-in (t/find-by-test-id n "kpi/label") [:props :text])))
      (is (= "1.84" (get-in (t/find-by-test-id n "kpi/value") [:props :text])))
      (is (= "+0.12 vs benchmark" (get-in (t/find-by-test-id n "kpi/hint") [:props :text])))
      (is (= "#0F6CBD" (get-in (t/find-by-test-id n "kpi/value") [:props :style :color])))
      (is (= [] (t/problems n)))))
  (testing "callout with action map"
    (let [n (t/normalize [c/callout {:title "R worker offline"
                                     :text "Start Rscript to render plots."
                                     :tone :warning
                                     :action {:label "Retry" :on-press [:r/retry] :variant :primary}
                                     :test-id "alert"}])]
      (is (= :ui/column (:tag n)))
      (is (= "R worker offline" (get-in (t/find-by-test-id n "alert/title") [:props :text])))
      (is (= "Start Rscript to render plots." (get-in (t/find-by-test-id n "alert/text") [:props :text])))
      (is (= [:r/retry] (get-in (t/find-by-test-id n "alert/action") [:props :on-press])))
      (is (= :primary (get-in (t/find-by-test-id n "alert/action") [:props :variant])))
      (is (= [] (t/problems n))))))

(st/reg-event-db :ct/slider (fn [db [_ v]] (assoc db :vol v)))
(st/reg-event-db :ct/notes (fn [db [_ s]] (assoc db :notes s)))

(deftest desktop-controlled-slider-and-text-area-round-trip
  (let [events (atom [])
        store (st/create-store {:db {:vol 25.0 :notes "hi"} :on-event (fn [e _] (swap! events conj e))})
        view (fn [db]
               [:ui/column
                [:ui/slider {:test-id "sl" :value (:vol db) :min 0 :max 100 :on-change [:ct/slider]}]
                [:ui/text-area {:test-id "ta" :value (:notes db) :rows 5 :on-change [:ct/notes]}]])
        mock (r/mock-host {:echo-controlled? true})
        rctx (r/create-reconciler (:ops mock) {:dispatch! #(st/dispatch! store %)})]
    (r/render! rctx (view (st/db store)))
    (let [sl (r/handle-by-test-id rctx "sl")
          ta (r/handle-by-test-id rctx "ta")]
      (r/clear-log! mock)
      (r/mock-fire! mock sl :on-change 60.0)
      (r/render! rctx (view (st/db store)))
      (is (= [] (r/op-log mock)) "user slider move is not written back")
      (st/dispatch! store [:ct/slider 80.0])
      (r/render! rctx (view (st/db store)))
      (is (= [[:patch sl {:value 80.0}]] (r/op-log mock)))
      (r/clear-log! mock)
      (r/mock-type! mock ta "hello" 3)
      (r/render! rctx (view (st/db store)))
      (is (= [] (r/op-log mock)))
      (st/dispatch! store [:ct/notes "hi"])
      (r/render! rctx (view (st/db store)))
      (is (= 2 (:caret (r/element mock ta))) "text-area caret clamped and preserved")
      (is (= [[:ct/slider 60.0] [:ct/slider 80.0] [:ct/notes "hello"] [:ct/notes "hi"]] @events)))))

(st/reg-event-db :ct/view (fn [db [_ id]] (assoc db :view id)))

(deftest gnome-hig-composites
  (testing "view-switcher structure and reconciler round-trip"
    (let [opts [{:id :library :label "Library"}
                {:id :analytics :label "Analytics"}
                {:id :settings :label "Settings" :disabled? true}]
          n (t/normalize [c/view-switcher {:options opts
                                           :selected :library
                                           :on-select [:ct/view]
                                           :design :gnome
                                           :test-id "vs"}])
          lib (t/find-by-test-id n "vs/library")
          ana (t/find-by-test-id n "vs/analytics")
          set-btn (t/find-by-test-id n "vs/settings")]
      (is (= :ui/box (:tag n)))
      (is (true? (get-in lib [:props :checked])))
      (is (false? (get-in ana [:props :checked])))
      (is (true? (get-in set-btn [:props :disabled?])))
      (is (= [:ct/view :analytics] (get-in ana [:props :on-toggle])))
      (is (= [] (t/problems n))))
    (let [store (st/create-store {:db {:view :library}})
          view (fn [db]
                 [c/view-switcher {:options [{:id :library :label "Library"}
                                             {:id :analytics :label "Analytics"}]
                                   :selected (:view db)
                                   :on-select [:ct/view]
                                   :test-id "vs"}])
          mock (r/mock-host {:echo-controlled? true})
          rctx (r/create-reconciler (:ops mock) {:dispatch! #(st/dispatch! store %)})]
      (r/render! rctx (view (st/db store)))
      (r/mock-fire! mock (r/handle-by-test-id rctx "vs/analytics") :on-toggle true)
      (is (= :analytics (:view (st/db store))))))
  (testing "header-bar with centered title and with centered view-switcher"
    (let [hb1 (t/normalize [c/header-bar {:title "Document Viewer"
                                          :subtitle "Page 3 of 12"
                                          :leading [:ui/button {:test-id "back" :label "Back"}]
                                          :trailing [[:ui/button {:test-id "find" :label "Find"}]
                                                     [:ui/button {:test-id "menu" :label "Menu"}]]
                                          :test-id "hb"}])
          hb2 (t/normalize [c/header-bar {:center [c/view-switcher {:options [{:id :a :label "A"}]
                                                                    :selected :a
                                                                    :test-id "hb-vs"}]
                                          :test-id "hb2"}])]
      (is (= :ui/box (:tag hb1)))
      (is (= "Document Viewer" (get-in (t/find-by-test-id hb1 "hb/title") [:props :text])))
      (is (= "Page 3 of 12" (get-in (t/find-by-test-id hb1 "hb/subtitle") [:props :text])))
      (is (= "Back" (get-in (t/find-by-test-id hb1 "back") [:props :label])))
      (is (= "Menu" (get-in (t/find-by-test-id hb1 "menu") [:props :label])))
      (is (some? (t/find-by-test-id hb2 "hb-vs/a")))
      (is (= [] (t/problems hb1)))
      (is (= [] (t/problems hb2)))))
  (testing "preference-group and action-row with portable 1px hairlines"
    (let [n (t/normalize [c/preference-group {:title "Appearance"
                                              :description "Customize workspace colors and density."
                                              :design :gnome
                                              :theme :dark
                                              :test-id "prefs"}
                          [c/action-row {:title "Dark Style"
                                         :subtitle "Prefer dark Adwaita surfaces"
                                         :trailing [:ui/switch {:test-id "sw-dark" :checked true}]
                                         :test-id "row-dark"}]
                          [c/action-row {:title "Accent Profile"
                                         :value "Blue"
                                         :trailing [c/badge {:text "Default" :tone :accent}]
                                         :test-id "row-accent"}]])
          list-node (t/find-by-test-id n "prefs/list")]
      (is (= :ui/column (:tag n)))
      (is (= "Appearance" (get-in (t/find-by-test-id n "prefs/title") [:props :text])))
      (is (= "Customize workspace colors and density."
             (get-in (t/find-by-test-id n "prefs/description") [:props :text])))
      (is (= "Dark Style" (get-in (t/find-by-test-id n "row-dark/title") [:props :text])))
      (is (= "Blue" (get-in (t/find-by-test-id n "row-accent/value") [:props :text])))
      (is (= 3 (count (:children list-node))) "2 action-rows separated by 1 hairline :ui/box")
      (is (= [:ui/row :ui/box :ui/row] (mapv :tag (:children list-node))))
      (is (= [] (t/problems n))))))

(deftest keyword-registration
  (c/register!)
  (is (= :ui/wrap (:tag (t/normalize [:cloview/chip-group {:options muscle-options}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/month-grid {:calendar calendar-fixture}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/card {:title "A"} [:ui/text "B"]]))))
  (is (= :ui/box (:tag (t/normalize [:cloview/badge {:text "New" :tone :accent}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/stat-card {:label "K" :value "1"}]))))
  (is (= :ui/row (:tag (t/normalize [:cloview/section-header {:title "H"}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/callout {:title "Note" :text "ok"}]))))
  (is (= :ui/box (:tag (t/normalize [:cloview/header-bar {:title "Top"}]))))
  (is (= :ui/box (:tag (t/normalize [:cloview/view-switcher {:options [{:id :a :label "A"}] :selected :a}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/preference-group {:title "Prefs"}
                                        [:cloview/action-row {:title "Row"}]]))))
  (is (= :ui/row (:tag (t/normalize [:cloview/action-row {:title "Row"}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/task-steps {:summary "Run" :steps []}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/approval-banner {:gate-id :g1 :title "Confirm"}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/diff-preview {:path "a.clj" :diff "+ok"}]))))
  (is (= :ui/column (:tag (t/normalize [:cloview/collapsible-drawer {:title "Logs"} [:ui/text "x"]])))))

(deftest stage4-composites-structure-and-accessibility
  (c/register!)
  (testing "task-steps statuses, k/N progress badge, step selection, and expand/collapse"
    (let [steps [{:id :fetch :title "Fetch papers" :subtitle "12 PDFs" :status :done :duration-text "4s"}
                 {:id :parse :title "Extract sections" :status :done :duration-text "9s"}
                 {:id :synth :title "Stream synthesis" :subtitle "48 tok/s" :status :in-progress}
                 {:id :gate  :title "Write report" :status :awaiting-approval}
                 {:id :pause :title "Index vectors" :status :paused}
                 {:id :pend  :title "Archive" :status :pending}
                 {:id :err   :title "Notify webhook" :status :failed}
                 {:id :skip  :title "Optional upload" :status :skipped}]
          n (t/normalize [:cloview/task-steps {:summary "Worked for 13s"
                                               :expanded? true
                                               :steps steps
                                               :selected-step-id :synth
                                               :on-select-step [:run/select-step]
                                               :on-toggle-expand [:run/expand]
                                               :trailing-action {:label "Cancel" :on-press [:run/cancel]}
                                               :design :modern
                                               :test-id "ts"}])
          collapsed (t/normalize [:cloview/task-steps {:summary "Worked for 13s"
                                                       :expanded? false
                                                       :steps steps
                                                       :on-toggle-expand [:run/expand]
                                                       :test-id "ts-c"}])]
      (is (= [] (t/problems n)))
      (is (every? #(contains? t/v1-tags (:tag %)) (t/node-seq n))
          "task-steps expands strictly to canonical v1-tags")
      (is (nil? (get-in n [:props :style :shadow]))
          "task-steps defaults to zero shadow for dense desktop lists")
      (is (= "Worked for 13s" (get-in (t/find-by-test-id n "ts/summary") [:props :text])))
      (is (= "2/8 steps" (get-in (t/find-by-test-id n "ts/progress/text") [:props :text])))
      (is (= "[DONE]" (get-in (t/find-by-test-id n "ts/fetch/status/text") [:props :text])))
      (is (= "[RUN]" (get-in (t/find-by-test-id n "ts/synth/status/text") [:props :text])))
      (is (= "[WAIT]" (get-in (t/find-by-test-id n "ts/gate/status/text") [:props :text])))
      (is (= "[PAUSE]" (get-in (t/find-by-test-id n "ts/pause/status/text") [:props :text])))
      (is (= "[ ]" (get-in (t/find-by-test-id n "ts/pend/status/text") [:props :text])))
      (is (= "[FAIL]" (get-in (t/find-by-test-id n "ts/err/status/text") [:props :text])))
      (is (= "[SKIP]" (get-in (t/find-by-test-id n "ts/skip/status/text") [:props :text])))
      (is (= "4s" (get-in (t/find-by-test-id n "ts/fetch/duration") [:props :text])))
      (is (= [:run/select-step :synth] (get-in (t/find-by-test-id n "ts/synth") [:props :on-press])))
      (is (str/starts-with? (get-in (t/find-by-test-id n "ts/synth") [:props :label]) "> ")
          "selected step carries non-color-only '> ' marker")
      (is (= [:run/expand false] (get-in (t/find-by-test-id n "ts/toggle") [:props :on-press])))
      (is (= [:run/cancel] (get-in (t/find-by-test-id n "ts/trailing") [:props :on-press])))
      (is (nil? (t/find-by-test-id collapsed "ts-c/steps")))
      (is (= [:run/expand true] (get-in (t/find-by-test-id collapsed "ts-c/toggle") [:props :on-press])))))

  (testing "approval-banner airspace-safe inline card (zero :ui/modal)"
    (let [n (t/normalize [:cloview/approval-banner
                          {:gate-id "gate-42"
                           :kind :file-write
                           :title "Write synthesis report outside scratch/"
                           :description "Review target path and token budget before proceeding."
                           :details [{:label "Path" :value "reports/2026-q4.md"}
                                     {:label "Est. Tokens" :value "8,400 in / 1,200 out"}]
                           :extra-action {:label "Edit Path" :on-press [:gate/edit "gate-42"]}
                           :on-approve [:gate/approve]
                           :on-reject [:gate/reject]
                           :design :fluent
                           :theme :dark
                           :test-id "hitl"}])]
      (is (= [] (t/problems n)))
      (is (not-any? #(= :ui/modal (:tag %)) (t/node-seq n))
          "approval-banner never mounts :ui/modal (WPF WebView2 airspace-safe)")
      (is (= "[GATE: FILE-WRITE]" (get-in (t/find-by-test-id n "hitl/badge/text") [:props :text])))
      (is (= "Write synthesis report outside scratch/"
             (get-in (t/find-by-test-id n "hitl/title") [:props :text])))
      (is (some? (t/find-by-test-id n "hitl/details")))
      (is (= [:gate/approve "gate-42"] (get-in (t/find-by-test-id n "hitl/approve") [:props :on-press])))
      (is (= [:gate/reject "gate-42"] (get-in (t/find-by-test-id n "hitl/reject") [:props :on-press])))
      (is (= [:gate/edit "gate-42"] (get-in (t/find-by-test-id n "hitl/extra") [:props :on-press])))))

  (testing "diff-preview unified diff classification and optional :max-height :ui/scroll"
    (let [diff-str "--- a/deps.edn\n+++ b/deps.edn\n@@ -1,3 +1,4 @@\n {:paths [\"src\"]\n- :deps {}\n+ :deps {org.clojure/clojure {:mvn/version \"1.12.0\"}}\n+ :aliases {}}"
          n-plain (t/normalize [:cloview/diff-preview {:path "deps.edn"
                                                       :diff diff-str
                                                       :test-id "dp1"}])
          n-scroll (t/normalize [:cloview/diff-preview {:path "deps.edn"
                                                        :diff diff-str
                                                        :max-height 180
                                                        :design :modern
                                                        :theme :dark
                                                        :test-id "dp2"}])]
      (is (= [] (t/problems n-plain)))
      (is (= [] (t/problems n-scroll)))
      (is (= "deps.edn" (get-in (t/find-by-test-id n-plain "dp1/path") [:props :text])))
      (is (= "+2 -1" (get-in (t/find-by-test-id n-plain "dp1/stats/text") [:props :text])))
      (is (nil? (t/find-by-test-id n-plain "dp1/scroll")))
      (is (= :ui/scroll (:tag (t/find-by-test-id n-scroll "dp2/scroll"))))
      (is (= 180 (get-in (t/find-by-test-id n-scroll "dp2/scroll") [:props :style :max-height])))))

  (testing "collapsible-drawer toggles children visibility"
    (let [closed (t/normalize [:cloview/collapsible-drawer {:title "Sandbox Console"
                                                            :subtitle "0 errors"
                                                            :expanded? false
                                                            :on-toggle [:drawer/toggle]
                                                            :test-id "dr"}
                               [:ui/text {:test-id "dr-child" :text "log output"}]])
          opened (t/normalize [:cloview/collapsible-drawer {:title "Sandbox Console"
                                                            :expanded? true
                                                            :on-toggle [:drawer/toggle]
                                                            :test-id "dr"}
                               [:ui/text {:test-id "dr-child" :text "log output"}]])]
      (is (= [] (t/problems closed)))
      (is (= [] (t/problems opened)))
      (is (nil? (t/find-by-test-id closed "dr-child")))
      (is (= [:drawer/toggle true] (get-in (t/find-by-test-id closed "dr/toggle") [:props :on-press])))
      (is (= "log output" (get-in (t/find-by-test-id opened "dr-child") [:props :text])))
      (is (= [:drawer/toggle false] (get-in (t/find-by-test-id opened "dr/toggle") [:props :on-press]))))))
