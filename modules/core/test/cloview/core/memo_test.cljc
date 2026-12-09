;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.memo-test
  (:require [clojure.test :refer [deftest is]]
            [cloview.core.memo :as memo]
            [cloview.core.tree :as t]))

(deftest memo-last-recomputes-only-when-arguments-change
  (let [calls (atom 0)
        f (memo/memo-last (memo/counting calls (fn [xs opts] (reduce + (map #(* % (:k opts)) xs)))))
        xs [1 2 3]]
    (is (= 12 (f xs {:k 2})))
    (is (= 12 (f xs {:k 2})))
    (is (= 1 @calls) "identical slice + equal options: cached")
    (is (= 12 (f [1 2 3] {:k 2})))
    (is (= 1 @calls) "equal (not identical) arguments: still cached")
    (is (= 18 (f xs {:k 3})))
    (is (= 2 @calls))
    (is (= 12 (f xs {:k 2})))
    (is (= 3 @calls) "single entry: the previous result was replaced")))

(deftest memo-view-returns-identical-normalized-node
  (let [calls (atom 0)
        panel* (memo/memo-view
                (memo/counting calls
                               (fn [title count-val]
                                 [:ui/column {:gap 4}
                                  [:ui/text {:text title}]
                                  [:ui/text {:text (str count-val)}]])))
        n1 (panel* "Summary" 42)
        n2 (panel* "Summary" 42)]
    (is (t/node? n1))
    (is (identical? n1 n2))
    (is (= 1 @calls))
    (is (identical? n1 (t/normalize n1)))
    (let [n3 (panel* "Summary" 43)]
      (is (not (identical? n1 n3)))
      (is (= 2 @calls))
      (is (= "43" (get-in n3 [:children 1 :props :text]))))))
