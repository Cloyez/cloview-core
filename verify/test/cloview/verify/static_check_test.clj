;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.verify.static-check-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]))

(intern (create-ns 'cloview.static-check) '*invoke-main?* false)
(load-file "verify/static_check.clj")

(def ^:private run-checks (resolve 'cloview.static-check/run-checks))
(def ^:private core-cljd-entry? (resolve 'cloview.static-check/core-cljd-entry?))
(def ^:private app-has-flutter? (resolve 'cloview.static-check/app-has-flutter?))

(defn- write-file! [^java.io.File root rel content]
  (let [f (io/file root rel)]
    (.mkdirs (.getParentFile f))
    (spit f content :encoding "UTF-8")
    f))

(defn- delete-tree! [^java.io.File dir]
  (when (.exists dir)
    (doseq [^java.io.File f (reverse (file-seq dir))]
      (.delete f))))

(defn- with-temp-dir [f]
  (let [dir (.toFile (java.nio.file.Files/createTempDirectory
                      "cloview-static-check-test-"
                      (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (f dir)
      (finally
        (delete-tree! dir)))))

(def ^:private desktop-only-shared-cljc
  "(ns r-demo.core
  (:require [cloview.core.store :as st]))

#?(:clj (def host-runtime :jvm)
   :cljr (def host-runtime :clr))

(defonce lock-obj (Object.))

(defn make-store []
  (st/create-store {:db {:count 0 :host host-runtime}}))

(defn summary [n]
  (locking lock-obj
    (format \"host=%s count=%d\" (name host-runtime) (long n))))
")

(def ^:private desktop-javafx-clj
  "(ns r-demo.javafx.main
  (:require [r-demo.core :as core]))

(defn boot []
  [(core/make-store) (core/summary 3)])
")

(def ^:private desktop-wpf-cljr
  "(ns r-demo.wpf.main
  (:require [r-demo.core :as core]))

(defn boot []
  [(core/make-store) (core/summary 3)])
")

(def ^:private flutter-enabled-shared-cljc
  "(ns cross-demo.core
  (:require [cloview.core.store :as st]))

#?(:cljd (def host-runtime :dart)
   :clj (def host-runtime :jvm)
   :cljr (def host-runtime :clr))

(defn make-store []
  (st/create-store {:db {:host host-runtime}}))
")

(def ^:private flutter-enabled-cljd
  "(ns cross-demo.flutter.main
  (:require [cross-demo.core :as core]))

(defn main []
  (core/make-store))
")

(deftest core-cljd-scope-filter-test
  (testing "frozen V1 core modules, examples with flutter/, starter/templates and verify/cljd/src stay in scope"
    (is (true? (core-cljd-entry? "." "modules/core/src/cloview/core/store.cljc")))
    (is (true? (core-cljd-entry? "." "modules/fx/src/cloview/fx/storage.cljc")))
    (is (true? (core-cljd-entry? "." "modules/flutter/src/cloview/flutter/app.cljd")))
    (is (true? (core-cljd-entry? "." "modules/bridge/src/cloview/bridge.cljc")))
    (is (true? (core-cljd-entry? "." "modules/licensing/src/cloview/licensing.cljc")))
    (is (true? (core-cljd-entry? "." "examples/greeter/shared/src/greeter/core.cljc")))
    (is (true? (core-cljd-entry? "." "starter/templates/same-host/shared/src/cloview_app/core.cljc")))
    (is (true? (core-cljd-entry? "." "verify/cljd/src/cloview/verify/cljd_diag.clj"))))
  (testing "desktop-only modules and verify/src/test are exempt from ClojureDart scope"
    (is (false? (core-cljd-entry? "." "modules/javafx/src/cloview/javafx/app.clj")))
    (is (false? (core-cljd-entry? "." "modules/wpf/src/cloview/wpf/app.cljr")))
    (is (false? (core-cljd-entry? "." "modules/avalonia/src/cloview/avalonia/app.cljc")))
    (is (false? (core-cljd-entry? "." "examples/nonexistent-desktop-app/shared/src/demo/core.cljc")))
    (is (false? (core-cljd-entry? "." "verify/src/cloview/verify/report.cljc")))
    (is (false? (core-cljd-entry? "." "verify/test/cloview/verify/static_check_test.clj")))))

(deftest desktop-only-app-exempt-until-flutter-dir-exists-test
  (with-temp-dir
    (fn [^java.io.File apps-dir]
      (write-file! apps-dir "r-demo/shared/src/r_demo/core.cljc" desktop-only-shared-cljc)
      (write-file! apps-dir "r-demo/javafx/src/r_demo/javafx/main.clj" desktop-javafx-clj)
      (write-file! apps-dir "r-demo/wpf/src/r_demo/wpf/main.cljr" desktop-wpf-cljr)

      (testing "desktop-only app without flutter/ passes :clj and :cljr with 0 ClojureDart files or problems"
        (is (false? (app-has-flutter? (str apps-dir) "r-demo/shared/src/r_demo/core.cljc")))
        (let [{:keys [results problems]} (run-checks {:core "." :apps [(str apps-dir)]})]
          (is (= [] problems))
          (is (= 2 (get-in results [:clj :files])))
          (is (= 2 (get-in results [:cljr :files])))
          (is (= 0 (get-in results [:cljd :files])))
          (is (= 0 (get-in results [:cljd-host-pass :files])))
          (is (= 0 (get-in results [:cljd-coverage :files])))))

      (testing "creating r-demo/flutter/ immediately activates ClojureDart checks on r-demo"
        (let [flutter-dir (io/file apps-dir "r-demo" "flutter")]
          (.mkdirs flutter-dir)
          (is (true? (app-has-flutter? (str apps-dir) "r-demo/shared/src/r_demo/core.cljc")))
          (let [{:keys [results problems]} (run-checks {:core "." :apps [(str apps-dir)]})
                host-pass-problems (vec (get-in results [:cljd-host-pass :problems]))
                coverage-problems (vec (get-in results [:cljd-coverage :problems]))]
            (is (= 1 (get-in results [:cljd :files])))
            (is (= 1 (get-in results [:cljd-host-pass :files])))
            (is (= 1 (get-in results [:cljd-coverage :files])))
            (is (pos? (count problems)))
            (is (some #(str/includes? % "has :clj but no :cljd branch") host-pass-problems)
                (pr-str host-pass-problems))
            (is (some #(str/includes? % "locking - not defined by ClojureDart") coverage-problems)
                (pr-str coverage-problems))
            (is (some #(str/includes? % "format - not defined by ClojureDart") coverage-problems)
                (pr-str coverage-problems)))
          (delete-tree! flutter-dir)))

      (testing "mixed --app tree checks Flutter apps on :cljd while still exempting desktop-only siblings"
        (write-file! apps-dir "cross-demo/shared/src/cross_demo/core.cljc" flutter-enabled-shared-cljc)
        (write-file! apps-dir "cross-demo/flutter/src/cross_demo/flutter/main.cljd" flutter-enabled-cljd)
        (let [{:keys [results problems]} (run-checks {:core "." :apps [(str apps-dir)]})]
          (is (= [] problems))
          (is (= 3 (get-in results [:clj :files])))
          (is (= 3 (get-in results [:cljr :files])))
          (is (= 2 (get-in results [:cljd :files])))
          (is (= 1 (get-in results [:cljd-host-pass :files])))
          (is (= 2 (get-in results [:cljd-coverage :files]))))))))
