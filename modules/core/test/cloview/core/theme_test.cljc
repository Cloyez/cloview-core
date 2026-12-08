;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.theme-test
  (:require [clojure.test :refer [deftest is testing]]
            [cloview.core.style :as s]
            [cloview.core.theme :as theme]))

(deftest design-system-registry
  (let [catalog (theme/design-systems)]
    (is (= #{:fluent :gnome :modern :apple} (set (keys catalog))))
    (is (= :active (:status (theme/design-systems :fluent))))
    (is (= [:wpf] (:default-for (theme/design-systems :fluent))))
    (is (= :active (:status (theme/design-systems :gnome))))
    (is (= [:gtk] (:default-for (theme/design-systems :gnome))))
    (is (= :active (:status (theme/design-systems :modern))))
    (is (= {:status :planned :targets [:macos :ios]}
           (select-keys (theme/design-systems :apple) [:status :targets])))
    (is (thrown? #?(:cljd dynamic :clj Exception :cljr System.Exception)
                 (theme/palette :apple))
        "planned :apple design system throws clearly until implemented")))

(deftest palettes-and-tokens
  (let [fluent-light (theme/palette)
        fluent-dark (theme/palette :dark)
        gnome-light (theme/palette :gnome)
        gnome-dark (theme/palette {:design :gnome :mode :dark})
        modern-light (theme/palette {:design :modern :mode :light})
        modern-dark (theme/palette :modern :dark)]
    (is (= [:fluent :light] [(:design fluent-light) (:mode fluent-light)]))
    (is (= [:fluent :dark] [(:design fluent-dark) (:mode fluent-dark)]))
    (is (= [:gnome :light] [(:design gnome-light) (:mode gnome-light)]))
    (is (= [:gnome :dark] [(:design gnome-dark) (:mode gnome-dark)]))
    (is (= [:modern :light] [(:design modern-light) (:mode modern-light)]))
    (is (= [:modern :dark] [(:design modern-dark) (:mode modern-dark)]))
    (is (= fluent-light (theme/palette :light)))
    (is (= fluent-light (theme/palette nil)))
    (is (= gnome-dark (theme/palette gnome-dark)) "already-resolved palette is idempotent")
    (is (= {:none 0 :sm 6 :md 10 :lg 14} theme/radii))
    (is (= 12 (get-in gnome-light [:radii :md])) "GNOME HIG uses 12px card radii")
    (is (= 6 (get-in modern-light [:radii :md])) "Modern Primer uses sharp 6px card radii")
    (is (= "#0F6CBD" (:accent fluent-light)))
    (is (= "#3584E4" (:accent gnome-light)))
    (is (= "#0969DA" (:accent modern-light)))
    (is (= "#1F883D" (:primary-action modern-light)))
    (doseq [p [fluent-light fluent-dark gnome-light gnome-dark modern-light modern-dark]
            k [:bg-canvas :bg-surface :bg-subtle :bg-elevated
               :border-subtle :border-strong
               :text-primary :text-secondary :text-muted :text-on-accent
               :primary-action :primary-action-border
               :neutral :neutral-bg :neutral-border
               :accent :accent-bg :accent-border
               :success :success-bg :success-border
               :warning :warning-bg :warning-border
               :danger :danger-bg :danger-border]]
      (is (string? (get p k)) (str (:design p) "/" (:mode p) " missing " k)))
    (is (thrown? #?(:cljd dynamic :clj Exception :cljr System.Exception)
                 (theme/palette :neon)))))

(deftest typography-helpers
  (doseq [design [:fluent :gnome :modern]
          mode [:light :dark]
          role [:display :title :heading :subheading :body :label :caption]]
    (let [st (theme/text-style {:design design :mode mode} role)
          norm (s/normalize st)]
      (is (= #{} (s/unknown-keys st)))
      (is (number? (:font-size norm)))
      (is (integer? (:font-weight norm)))
      (is (map? (:color norm)))))
  (is (= (theme/text-style :light :heading) (theme/text-style :heading)))
  (is (= 700 (:font-weight (s/normalize (theme/text-style :gnome :heading)))))
  (is (thrown? #?(:cljd dynamic :clj Exception :cljr System.Exception)
               (theme/text-style :unknown-role))))

(deftest surface-card-badge-input-and-button-styles
  (testing "surface levels across all 3 design systems"
    (doseq [design [:fluent :gnome :modern]
            mode [:light :dark]
            lvl [:canvas :subtle :surface :elevated]]
      (let [st (theme/surface-style {:design design :mode mode} lvl)]
        (is (= #{} (s/unknown-keys st)))
        (is (map? (:background (s/normalize st))))))
    (is (= :md (:shadow (theme/surface-style :elevated))))
    (is (thrown? #?(:cljd dynamic :clj Exception :cljr System.Exception)
                 (theme/surface-style :floating))))
  (testing "card-style per design system"
    (let [default-card (theme/card-style)
          gnome-card (theme/card-style {:design :gnome :theme :dark})
          modern-card (theme/card-style {:design :modern :theme :light})]
      (is (= #{} (s/unknown-keys default-card)))
      (is (= 10.0 (:radius (s/normalize default-card))))
      (is (some? (:shadow (s/normalize default-card))))
      (is (= 12.0 (:radius (s/normalize gnome-card))))
      (is (= 6.0 (:radius (s/normalize modern-card))))
      (is (nil? (:shadow (s/normalize modern-card))) "Modern Primer cards default to crisp border, no drop-shadow")))
  (testing "badge-style across all designs and tones"
    (doseq [design [:fluent :gnome :modern]
            mode [:light :dark]
            tone [:neutral :accent :success :warning :danger]]
      (let [st (theme/badge-style {:design design :mode mode} tone)
            norm (s/normalize st)]
        (is (= #{} (s/unknown-keys st)))
        (is (pos? (:radius norm)))
        (is (= 600 (:font-weight norm))))))
  (testing "input-style and button-variant-style across designs"
    (doseq [design [:fluent :gnome :modern]
            variant [:primary :secondary :subtle :danger]]
      (let [bst (theme/button-variant-style {:design design :mode :light} variant)]
        (is (= #{} (s/unknown-keys bst)))
        (is (map? (s/normalize bst)))))
    (is (= "#0F6CBD" (:background (theme/button-variant-style :fluent :primary))))
    (is (= "#3584E4" (:background (theme/button-variant-style :gnome :primary))))
    (is (= "#1F883D" (:background (theme/button-variant-style :modern :primary))))
    (let [normal (s/normalize (theme/input-style {:design :gnome :width 220}))
          invalid (s/normalize (theme/input-style {:design :modern :theme :dark :invalid? true :read-only? true}))]
      (is (= 220.0 (:width normal)))
      (is (= 8.0 (:radius normal)))
      (is (not= (:border-color normal) (:border-color invalid))))))
