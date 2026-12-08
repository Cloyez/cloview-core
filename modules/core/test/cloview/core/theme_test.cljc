;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.theme-test
  (:require [clojure.test :refer [deftest is testing]]
            [cloview.core.style :as s]
            [cloview.core.theme :as theme]))

(deftest palettes-and-tokens
  (let [light (theme/palette)
        dark (theme/palette :dark)]
    (is (= :light (:mode light)))
    (is (= :dark (:mode dark)))
    (is (= light (theme/palette :light)))
    (is (= light (theme/palette nil)))
    (is (= dark (theme/palette dark)) "passing an already-resolved palette is idempotent")
    (is (= {:none 0 :sm 6 :md 10 :lg 14} theme/radii))
    (is (= 8 (:sm theme/spacing)))
    (is (= 16 (:lg theme/spacing)))
    (doseq [p [light dark]
            k [:bg-canvas :bg-surface :bg-subtle :bg-elevated
               :border-subtle :border-strong
               :text-primary :text-secondary :text-muted :text-on-accent
               :neutral :neutral-bg :neutral-border
               :accent :accent-bg :accent-border
               :success :success-bg :success-border
               :warning :warning-bg :warning-border
               :danger :danger-bg :danger-border]]
      (is (string? (get p k)) (str (:mode p) " missing " k)))
    (is (not= (:bg-canvas light) (:bg-canvas dark)))
    (is (= "#0F6CBD" (:accent light)))
    (is (= "#C42B1C" (:danger light)))
    (is (thrown? #?(:cljd dynamic :clj Exception :cljr System.Exception)
                 (theme/palette :neon)))))

(deftest typography-helpers
  (doseq [mode [:light :dark]
          role [:display :title :heading :subheading :body :label :caption]]
    (let [st (theme/text-style mode role)
          norm (s/normalize st)]
      (is (= #{} (s/unknown-keys st)))
      (is (number? (:font-size norm)))
      (is (integer? (:font-weight norm)))
      (is (map? (:color norm)))))
  (is (= (theme/text-style :light :heading) (theme/text-style :heading)))
  (is (thrown? #?(:cljd dynamic :clj Exception :cljr System.Exception)
               (theme/text-style :unknown-role))))

(deftest surface-card-badge-and-input-styles
  (testing "surface levels"
    (doseq [mode [:light :dark]
            lvl [:canvas :subtle :surface :elevated]]
      (let [st (theme/surface-style mode lvl)]
        (is (= #{} (s/unknown-keys st)))
        (is (map? (:background (s/normalize st))))))
    (is (= :md (:shadow (theme/surface-style :elevated))))
    (is (thrown? #?(:cljd dynamic :clj Exception :cljr System.Exception)
                 (theme/surface-style :floating))))
  (testing "card-style"
    (let [default-card (theme/card-style)
          flat-dark (theme/card-style {:theme :dark :padding 24 :radius :lg :shadow :none :border? false})]
      (is (= #{} (s/unknown-keys default-card)))
      (is (= 10.0 (:radius (s/normalize default-card))))
      (is (some? (:shadow (s/normalize default-card))))
      (is (= 14.0 (:radius (s/normalize flat-dark))))
      (is (nil? (:shadow (s/normalize flat-dark))))
      (is (nil? (:border-width (s/normalize flat-dark))))))
  (testing "badge-style across all tones"
    (doseq [mode [:light :dark]
            tone [:neutral :accent :success :warning :danger]]
      (let [st (theme/badge-style mode tone)
            norm (s/normalize st)]
        (is (= #{} (s/unknown-keys st)))
        (is (= 6.0 (:radius norm)))
        (is (= 600 (:font-weight norm)))))
    (is (thrown? #?(:cljd dynamic :clj Exception :cljr System.Exception)
                 (theme/badge-style :purple))))
  (testing "input-style"
    (let [normal (s/normalize (theme/input-style {:width 220}))
          invalid (s/normalize (theme/input-style {:theme :dark :invalid? true :read-only? true}))]
      (is (= 220.0 (:width normal)))
      (is (= 6.0 (:radius normal)))
      (is (not= (:border-color normal) (:border-color invalid))))))
