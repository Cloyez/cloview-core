;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.i18n-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [cloview.core.i18n :as i18n]
            [cloview.core.memo :as memo]
            [cloview.core.store :as st]
            [cloview.core.tree :as t]))

(deftest normalize-locale-and-fallback-chains
  (testing "BCP 47 locale normalization across keywords, strings, underscores, and nil"
    (is (= :en (i18n/normalize-locale nil)))
    (is (= :en (i18n/normalize-locale "")))
    (is (= :en (i18n/normalize-locale "  ")))
    (is (= :en (i18n/normalize-locale "en")))
    (is (= :en-US (i18n/normalize-locale "en-us")))
    (is (= :en-GB (i18n/normalize-locale "en_GB")))
    (is (= :zh-Hant (i18n/normalize-locale "zh-hant")))
    (is (= :zh-Hant (i18n/normalize-locale "zh-hk")))
    (is (= :zh-Hant (i18n/normalize-locale "zh_TW")))
    (is (= :zh-Hant (i18n/normalize-locale "zh-mo")))
    (is (= :zh-Hant (i18n/normalize-locale :ZH_HANT)))
    (is (= :zh-Hant-HK (i18n/normalize-locale "zh-hant-hk")))
    (is (= :zh-Hant-TW (i18n/normalize-locale "zh_Hant_TW")))
    (is (= :zh-Hans (i18n/normalize-locale "zh-hans")))
    (is (= :zh-Hans (i18n/normalize-locale "zh")))
    (is (= :zh-Hans (i18n/normalize-locale "zh-cn")))
    (is (= :zh-Hans (i18n/normalize-locale "zh_SG")))
    (is (= :zh-Hans-CN (i18n/normalize-locale "zh-hans-cn")))
    (is (= :fr-CA (i18n/normalize-locale "fr-ca")))
    (is (= :fr (i18n/normalize-locale "fr"))))

  (testing "deterministic deduplicated fallback chains"
    (is (= [:zh-Hant-HK :zh-Hant :en] (i18n/fallback-chain :zh-Hant-HK)))
    (is (= [:zh-Hant-TW :zh-Hant :en] (i18n/fallback-chain "zh-hant-tw")))
    (is (= [:zh-Hant :en] (i18n/fallback-chain :zh-Hant)))
    (is (= [:zh-Hans :en] (i18n/fallback-chain :zh-Hans)))
    (is (= [:zh-Hans-CN :zh-Hans :en] (i18n/fallback-chain "zh-hans-cn")))
    (is (= [:fr-CA :fr :en] (i18n/fallback-chain :fr-CA)))
    (is (= [:en-US :en] (i18n/fallback-chain "en-us")))
    (is (= [:en] (i18n/fallback-chain :en)))
    (is (= [:fr-CA :fr :zh-Hant] (i18n/fallback-chain "fr-ca" :zh-Hant))))

  (testing "neutral self-named script labels with zero region pointing"
    (is (= [{:id :en :label "English"}
            {:id :zh-Hant :label "繁體中文"}
            {:id :zh-Hans :label "简体中文"}]
           i18n/default-locale-options))
    (doseq [{:keys [label]} i18n/default-locale-options]
      (is (not (str/includes? label "("))))
    (is (= "English" (i18n/locale-label :en)))
    (is (= "繁體中文" (i18n/locale-label "zh-HK")))
    (is (= "简体中文" (i18n/locale-label "zh-CN")))
    (is (= "Français" (i18n/locale-label :fr)))
    (is (= "Deutsch" (i18n/locale-label :de)))
    (is (= "日本語" (i18n/locale-label :ja)))
    (is (= "한국어" (i18n/locale-label :ko)))
    (is (= "es-419" (i18n/locale-label "es-419")))))

(deftest catalog-normalization-merge-and-interpolation
  (testing "entry-major, locale-major, and explicit wrapper catalog normalization"
    (let [entry-cat (i18n/make-catalog
                     {:header/run {:en "Run" :zh-Hant "執行" :zh-Hans "运行"}
                      :header/stop {:en "Stop" "zh_HK" "停止"}})
          locale-cat (i18n/make-catalog
                      {:en {:header/run "Run" :header/stop "Stop"}
                       :zh-Hant {:header/run "執行" :header/stop "停止"}
                       "zh-cn" {:header/run "运行"}})
          wrapped-cat (i18n/make-catalog
                       {:by-locale {:en {:header/run "Run"}}
                        :entries {:header/run {:zh-Hant "執行"}}})]
      (is (= entry-cat (i18n/make-catalog entry-cat)) "make-catalog is idempotent")
      (is (= "執行" (i18n/t entry-cat :zh-Hant :header/run)))
      (is (= "停止" (i18n/t entry-cat "zh-tw" :header/stop)))
      (is (= "執行" (i18n/t locale-cat :zh-Hant :header/run)))
      (is (= "运行" (i18n/t locale-cat :zh-Hans :header/run)))
      (is (= "Stop" (i18n/t locale-cat :zh-Hans :header/stop))
          "missing :zh-Hans key falls back cleanly to :en")
      (is (= ["Run" "執行"]
             [(i18n/t wrapped-cat :en :header/run)
              (i18n/t wrapped-cat :zh-Hant :header/run)]))))

  (testing "merge-catalogs deep-merges per message key without wiping other locales"
    (let [base (i18n/make-catalog {:app/title {:en "Workbench" :zh-Hant "工作台" :zh-Hans "工作台"}})
          override (i18n/make-catalog {:zh-Hant {:app/title "分析工作台"}
                                       :en {:app/extra "Extra"}})
          merged (i18n/merge-catalogs base nil override)]
      (is (= "Workbench" (i18n/t merged :en :app/title)))
      (is (= "分析工作台" (i18n/t merged :zh-Hant :app/title)))
      (is (= "工作台" (i18n/t merged :zh-Hans :app/title)))
      (is (= "Extra" (i18n/t merged :zh-Hant :app/extra)))))

  (testing "pure .cljc interpolation without regex $ or \\ replacement hazards"
    (is (= "Found 0 of 12 items"
           (i18n/interpolate "Found {done} of {total} items" {:done 0 "total" 12})))
    (is (= "Price: $100\\raw {unknown}"
           (i18n/interpolate "Price: {amount} {unknown}" {:amount "$100\\raw"})))
    (is (= "Empty {} and {42}"
           (i18n/interpolate "Empty {} and {{x}}" {:x 42}))))

  (testing "t and tr with dynamic *locale*, fn templates, fallback chain, and missing keys"
    (let [cat (i18n/make-catalog
               {:msg/count {:en (fn [{:keys [n]}]
                                  (if (= 1 n) "1 domain" (str n " domains")))
                            :zh-Hant "共 {n} 個域名"
                            :zh-Hant-HK "香港區共 {n} 個域名"}
                :msg/title {:en "Domain Desk" :zh-Hant "域名工作台"}})
          tr-dyn (i18n/tr cat)
          tr-hant (i18n/tr cat :zh-Hant)]
      (is (= "1 domain" (tr-dyn :msg/count {:n 1})))
      (is (= "3 domains" (tr-dyn :msg/count {:n 3})))
      (is (= "共 3 個域名" (tr-hant :msg/count {:n 3})))
      (binding [i18n/*locale* :zh-Hant-HK]
        (is (= "香港區共 5 個域名" (tr-dyn :msg/count {:n 5})))
        (is (= "域名工作台" (tr-dyn :msg/title))
            ":zh-Hant-HK falls back to :zh-Hant before :en"))
      (is (= "[ns/missing]" (i18n/t cat :en :ns/missing)))
      (is (= "[plain]" (i18n/t cat :en :plain)))
      (is (= "Custom 7" (i18n/t cat :en :ns/missing {:default "Custom {n}" :n 7}))))))

(deftest db-helpers-and-store-handlers
  (is (= :zh-Hant (i18n/locale {:cloview/locale "zh-hk"})))
  (is (= :zh-Hans (i18n/locale {:locale "zh-cn"})))
  (is (= :fr-CA (i18n/effective-locale {:locale-fn (fn [db] (:user-lang db))}
                                       {:user-lang "fr_ca" :cloview/locale :en})))
  (is (= :zh-Hant (i18n/effective-locale {:locale :en} {:cloview/locale :zh-Hant})))
  (is (= :zh-Hans (i18n/effective-locale {:locale "zh-cn"} {})))
  (is (= {:cloview/locale :zh-Hant :other 1}
         (i18n/set-locale-in-db {:other 1} "zh-tw")))
  (is (= {:cloview/locale :zh-Hans :locale :zh-Hans}
         (i18n/set-locale-in-db {:locale :en} "zh-cn"))
      "updates legacy :locale key when already present in db")

  (testing ":cloview/set-locale handler and :cloview/locale subscription"
    (let [observed (atom [])
          _ (st/register-handlers!
             (merge-with merge
                         (i18n/handlers {:on-change [:i18n-test/changed]})
                         {:events-db {:i18n-test/changed
                                      (fn [db [_ loc]]
                                        (swap! observed conj loc)
                                        (assoc db :notified loc))}}))
          store (st/create-store {:db {:cloview/locale :en :locale :en}})]
      (is (= :en (st/sub (st/db store) :cloview/locale)))
      (st/dispatch! store [:cloview/set-locale "zh-HK"])
      (is (= :zh-Hant (:cloview/locale (st/db store))))
      (is (= :zh-Hant (:locale (st/db store))))
      (is (= :zh-Hant (:notified (st/db store))))
      (is (= [:zh-Hant] @observed))
      (is (= :zh-Hant (st/sub (st/db store) :cloview/locale))))))

(deftest built-in-catalog-and-memo-view-locale-invalidation
  (testing "built-in UI strings across :en, :zh-Hant, and :zh-Hans"
    (is (= ["Clear" "清除" "清除"]
           [(i18n/ui-text :en :chip-group/clear)
            (i18n/ui-text :zh-Hant :chip-group/clear)
            (i18n/ui-text :zh-Hans :chip-group/clear)]))
    (is (= ["2/5 steps" "已完成 2/5 步" "已完成 2/5 步"]
           [(i18n/ui-text :en :task-steps/progress {:done 2 :total 5})
            (i18n/ui-text :zh-Hant :task-steps/progress {:done 2 :total 5})
            (i18n/ui-text :zh-Hans :task-steps/progress {:done 2 :total 5})]))
    (is (= ["[APPROVAL REQUIRED]" "[需人工審批]" "[需人工审批]"]
           [(i18n/ui-text :en :approval-banner/required)
            (i18n/ui-text :zh-Hant :approval-banner/required)
            (i18n/ui-text :zh-Hans :approval-banner/required)]))
    (is (= ["分鐘" "分钟" "min"]
           [(:min (i18n/month-grid-labels :zh-Hant))
            (:min (i18n/month-grid-labels :zh-Hans))
            (:min (i18n/month-grid-labels :en))])))

  (testing "memo/memo-view automatically invalidates when i18n/*locale* changes"
    (let [calls (atom 0)
          cat (i18n/make-catalog {:hdr/title {:en "Overview"
                                              :zh-Hant "總覽"
                                              :zh-Hans "总览"}})
          tr* (i18n/tr cat)
          sub-view* (memo/memo-view
                     (memo/counting calls
                                    (fn [count-n]
                                      [:ui/row {:test-id "hdr"}
                                       [:ui/text {:test-id "hdr/t" :text (tr* :hdr/title)}]
                                       [:ui/text {:test-id "hdr/n" :text (str count-n)}]])))
          n-en-1 (binding [i18n/*locale* :en] (sub-view* 10))
          n-en-2 (binding [i18n/*locale* :en] (sub-view* 10))]
      (is (identical? n-en-1 n-en-2) "identical args + same locale reuses pointer in O(1)")
      (is (= 1 @calls))
      (is (= "Overview" (get-in (t/find-by-test-id n-en-2 "hdr/t") [:props :text])))
      (let [n-hant (binding [i18n/*locale* :zh-Hant] (sub-view* 10))
            n-hant-2 (binding [i18n/*locale* :zh-Hant] (sub-view* 10))
            n-hans (binding [i18n/*locale* :zh-Hans] (sub-view* 10))]
        (is (not (identical? n-en-2 n-hant)) "switching *locale* invalidates memo-view cache")
        (is (identical? n-hant n-hant-2))
        (is (= 3 @calls))
        (is (= "總覽" (get-in (t/find-by-test-id n-hant "hdr/t") [:props :text])))
        (is (= "总览" (get-in (t/find-by-test-id n-hans "hdr/t") [:props :text])))))))
