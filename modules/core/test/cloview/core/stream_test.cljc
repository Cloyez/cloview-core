;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.stream-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [cloview.core.stream :as stream]))

(deftest open-append-ignore-empty-and-ring-buffer-trimming
  (let [reg (stream/create-registry {:default-max-chunks 3})]
    (is (= {:stream-id :s1 :seq 0 :base-seq 0 :chunks [] :text "" :status :idle}
           (stream/snapshot reg :s1)))
    (stream/open! reg :s1)
    (is (= :open (:status (stream/snapshot reg :s1))))
    (testing "nil and empty chunks are ignored without advancing :seq"
      (is (= 0 (stream/append! reg :s1 nil)))
      (is (= 0 (stream/append! reg :s1 "")))
      (is (= 0 (:seq (stream/snapshot reg :s1)))))
    (testing "ring-buffer trims leading chunks while advancing :base-seq and monotonic :seq"
      (is (= 1 (stream/append! reg :s1 "A")))
      (is (= 2 (stream/append! reg :s1 "B")))
      (is (= 3 (stream/append! reg :s1 "C")))
      (is (= {:stream-id :s1 :seq 3 :base-seq 0 :chunks ["A" "B" "C"] :text "ABC" :status :open}
             (stream/snapshot reg :s1)))
      (is (= 4 (stream/append! reg :s1 "D")))
      (is (= 5 (stream/append! reg :s1 "E")))
      (let [snap (stream/snapshot reg :s1)]
        (is (= 5 (:seq snap)))
        (is (= 2 (:base-seq snap)))
        (is (= ["C" "D" "E"] (:chunks snap)))
        (is (= "CDE" (:text snap)))
        (is (= (:seq snap) (+ (:base-seq snap) (count (:chunks snap)))))))))

(deftest background-burst-coalescing-into-single-ui-flush
  (let [ui-thread? (atom false)
        posted (atom [])
        batches (atom [])
        reg (stream/create-registry
             {:executor {:ui-thread? (fn [] @ui-thread?)
                         :post! (fn [f] (swap! posted conj f))}})
        {:keys [snapshot unsubscribe!]}
        (stream/subscribe! reg :llm/step-1 :view-1 (fn [b] (swap! batches conj b)))]
    (is (= {:stream-id :llm/step-1 :seq 0 :base-seq 0 :chunks [] :text "" :status :idle}
           snapshot))
    ;; Simulate 50 high-frequency background token writes before the UI thread runs
    (dotimes [i 50]
      (stream/append! reg :llm/step-1 (str "t" i " ")))
    (stream/append! reg :llm/step-1 nil)
    (stream/append! reg :llm/step-1 "")
    (is (= 1 (count @posted)) "at most one UI-thread flush callback queued per burst")
    (is (= [] @batches) "nothing delivered until UI flush runs")
    ;; Drain on UI thread
    (reset! ui-thread? true)
    (let [f (first @posted)]
      (reset! posted [])
      (f))
    (is (= 1 (count @batches)) "all 50 tokens coalesced into one batch delivery")
    (let [b (first @batches)
          expected (str/join "" (map #(str "t" % " ") (range 50)))]
      (is (= :llm/step-1 (:stream-id b)))
      (is (= 1 (:from-seq b)))
      (is (= 50 (:to-seq b)))
      (is (= 50 (count (:chunks b))))
      (is (= expected (:text b)))
      (is (= :open (:status b)))
      (is (= expected (:text (stream/snapshot reg :llm/step-1)))))
    ;; Second burst after flush queues a fresh single post!
    (reset! ui-thread? false)
    (stream/append! reg :llm/step-1 "done.")
    (is (= 1 (count @posted)))
    (reset! ui-thread? true)
    ((first @posted))
    (is (= 2 (count @batches)))
    (is (= {:stream-id :llm/step-1
            :from-seq 51
            :to-seq 51
            :chunks ["done."]
            :text "done."
            :status :open}
           (second @batches)))
    (unsubscribe!)))

(deftest byte-exact-snapshot-plus-delta-continuity-across-tab-switches
  (let [ui-thread? (atom false)
        posted (atom [])
        reg (stream/create-registry
             {:executor {:ui-thread? (fn [] @ui-thread?)
                         :post! (fn [f] (swap! posted conj f))}})
        drain-ui! (fn []
                    (reset! ui-thread? true)
                    (while (seq @posted)
                      (let [q @posted]
                        (reset! posted [])
                        (doseq [f q] (f))))
                    (reset! ui-thread? false))
        rendered (atom "")
        active-unsub (atom nil)
        mount-view! (fn [view-key]
                      (when-some [u @active-unsub] (u))
                      (let [{:keys [snapshot unsubscribe!]}
                            (stream/subscribe!
                             reg :agent/trace view-key
                             (fn [batch]
                               (if (:reset? batch)
                                 (reset! rendered "")
                                 (swap! rendered str (:text batch)))))]
                        (reset! rendered (:text snapshot))
                        (reset! active-unsub unsubscribe!)))
        unmount-view! (fn []
                        (when-some [u @active-unsub]
                          (u)
                          (reset! active-unsub nil)))
        expected (atom "")]
    ;; Phase 1: View mounted on Tab A while chunks arrive
    (mount-view! :tab-a-1)
    (doseq [c ["Alpha " "Beta " "Gamma\n"]]
      (swap! expected str c)
      (stream/append! reg :agent/trace c))
    (drain-ui!)
    (is (= @expected @rendered))

    ;; Phase 2: User switches away (unmounts view) while background stream keeps writing
    (unmount-view!)
    (doseq [c ["Delta " "Epsilon "]]
      (swap! expected str c)
      (stream/append! reg :agent/trace c))

    ;; Phase 3: User switches back mid-burst BEFORE pending UI flush even drains, and more chunks land!
    (mount-view! :tab-a-2)
    (doseq [c ["Zeta " "Eta\n"]]
      (swap! expected str c)
      (stream/append! reg :agent/trace c))
    (drain-ui!)
    (is (= @expected @rendered)
        "atomic snapshot(N) + subscribe(> N) guarantees 0 dropped and 0 duplicated chars")

    ;; Phase 4: Rapid remount loop across 20 chunks
    (dotimes [i 20]
      (let [c (str "[chunk-" i "]")]
        (when (zero? (rem i 3))
          (mount-view! (keyword (str "remount-" i))))
        (swap! expected str c)
        (stream/append! reg :agent/trace c)
        (when (zero? (rem i 4))
          (drain-ui!))))
    (drain-ui!)
    (is (= @expected @rendered))
    (unmount-view!)))

(deftest reset-stream-reentrant-ui-append-close-and-evict
  (let [reg (stream/create-registry)
        seen (atom [])
        {:keys [unsubscribe!]}
        (stream/subscribe!
         reg :build/log :console
         (fn [batch]
           (swap! seen conj batch)
           ;; Re-entrant append on synchronous UI thread must queue behind current delivery
           (when (= "trigger" (:text batch))
             (stream/append! reg :build/log "-followup"))))]
    (stream/append! reg :build/log "trigger")
    (is (= ["trigger" "-followup"] (mapv :text @seen))
        "re-entrant UI-thread append delivers in strict causal order")
    (let [s-before (:seq (stream/snapshot reg :build/log))
          s-reset (stream/reset-stream! reg :build/log)]
      (is (> s-reset s-before))
      (is (= {:stream-id :build/log
              :reset? true
              :seq s-reset
              :text ""
              :status :open}
             (peek @seen)))
      (is (= "" (:text (stream/snapshot reg :build/log)))))
    (stream/append! reg :build/log "after-reset")
    (stream/close! reg :build/log)
    (is (= :closed (:status (stream/snapshot reg :build/log))))
    (is (= "after-reset" (:text (stream/snapshot reg :build/log))))
    (unsubscribe!)
    (let [count-after-unsub (count @seen)]
      (stream/append! reg :build/log "ignored-by-unsubscribed")
      (is (= count-after-unsub (count @seen))))
    (stream/close-and-evict! reg :build/log)
    (is (= {:stream-id :build/log :seq 0 :base-seq 0 :chunks [] :text "" :status :idle}
           (stream/snapshot reg :build/log)))))
