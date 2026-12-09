;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.package-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [cloview.javafx.package :as pkg])
  (:import [java.io File]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]
           [java.util.jar JarFile]))

(defn- temp-dir ^File []
  (.toFile (Files/createTempDirectory "cloview-pkg-test-" (make-array FileAttribute 0))))

(defn- delete-tree! [^File dir]
  (when (.exists dir)
    (doseq [^File f (reverse (file-seq dir))]
      (.delete f))))

(deftest parse-jdk-release-and-inspect
  (let [root (temp-dir)]
    (try
      (let [bin (doto (io/file root "bin") (.mkdirs))
            jmods (doto (io/file root "jmods") (.mkdirs))
            exe (if (re-find #"(?i)^windows" (str (System/getProperty "os.name")))
                  "jpackage.exe"
                  "jpackage")]
        (spit (io/file bin exe) "")
        (doseq [m ["java.base" "java.desktop" "javafx.base" "javafx.controls" "javafx.graphics" "javafx.web" "jdk.jsobject"]]
          (spit (io/file jmods (str m ".jmod")) ""))
        (spit (io/file root "release")
              "IMPLEMENTOR=\"BellSoft\"\nJAVA_VERSION=\"21.0.5\"\nMODULES=\"java.base java.desktop javafx.controls javafx.graphics javafx.web\"\n")
        (let [info (pkg/inspect-jdk-home root)]
          (is (true? (:liberica? info)))
          (is (false? (:oracle-vendor? info)))
          (is (true? (:has-jpackage? info)))
          (is (true? (:javafx-jmods? info)))
          (is (contains? (set (pkg/select-runtime-modules info)) "javafx.web"))))
      (finally
        (delete-tree! root)))))

(deftest plan-jpackage-strips-openjfx-on-liberica-full
  (let [jars [(io/file "/m2/clojure-1.12.6.jar")
              (io/file "/m2/cljfx-1.10.363.jar")
              (io/file "/m2/javafx-controls-22-ea+16-win.jar")
              (io/file "/m2/javafx-web-22-ea+16-win.jar")]
        liberica-jdk {:jpackage-bin "/jdk/bin/jpackage"
                      :javafx-jmods? true
                      :available-jmods #{"java.base" "java.desktop" "javafx.controls" "javafx.web" "jdk.jsobject"}}
        temurin-jdk {:jpackage-bin "/temurin/bin/jpackage"
                     :javafx-jmods? false
                     :available-jmods #{"java.base" "java.desktop"}}]
    (testing "BellSoft Liberica Full strips Maven org.openjfx EA jars and links javafx.* jmods"
      (let [plan (pkg/plan-jpackage {:jdk-info liberica-jdk
                                     :app-name "NotesApp"
                                     :app-version "1.2.0"
                                     :package-type "app-image"
                                     :input-dir "/tmp/in"
                                     :dest-dir "/tmp/dist"
                                     :main-ns "notes-app.javafx.main"
                                     :jars jars})]
        (is (= "clojure-1.12.6.jar" (:main-jar plan)))
        (is (= ["clojure-1.12.6.jar" "cljfx-1.10.363.jar"]
               (mapv #(.getName ^File %) (:kept-jars plan))))
        (is (= 2 (count (:stripped-openjfx-jars plan))))
        (is (some #{"javafx.controls"} (:add-modules plan)))
        (is (some #{"-Dcloview.app.dir=$APPDIR"} (:command plan)))
        (is (some #{"-Djavafx.animation.pulse=120"} (:command plan)))))

    (testing "Standard non-FX OpenJDK retains classpath OpenJFX jars"
      (let [plan (pkg/plan-jpackage {:jdk-info temurin-jdk
                                     :app-name "NotesApp"
                                     :input-dir "/tmp/in"
                                     :dest-dir "/tmp/dist"
                                     :main-ns "notes-app.javafx.main"
                                     :jars jars})]
        (is (= 4 (count (:kept-jars plan))))
        (is (empty? (:stripped-openjfx-jars plan)))
        (is (not-any? #(re-find #"^javafx\." %) (:add-modules plan)))))))

(deftest write-sources-jar-precedence-and-cli-parser
  (let [root (temp-dir)]
    (try
      (let [d1 (doto (io/file root "src1" "demo") (.mkdirs))
            d2 (doto (io/file root "src2" "demo") (.mkdirs))
            out-jar (io/file root "out" "app-sources.jar")]
        (spit (io/file d1 "a.clj") "(ns demo.a) :first")
        (spit (io/file d2 "a.clj") "(ns demo.a) :second")
        (spit (io/file d2 "b.clj") "(ns demo.b) :only-second")
        (pkg/write-sources-jar! [(io/file root "src1") (io/file root "src2")] out-jar)
        (is (.isFile out-jar))
        (with-open [jf (JarFile. out-jar)]
          (is (= "(ns demo.a) :first"
                 (slurp (.getInputStream jf (.getJarEntry jf "demo/a.clj")) :encoding "UTF-8")))
          (is (some? (.getJarEntry jf "demo/b.clj")))))
      (finally
        (delete-tree! root))))

  (let [opts (pkg/parse-cli-args ["--name" "QuantDesk"
                                  "--main-ns" "quant.javafx.main"
                                  "--type" "app-image"
                                  "--forbid-oracle-jdk"
                                  "--java-option" "-Xmx512m"
                                  "--dry-run"])]
    (is (= "QuantDesk" (:app-name opts)))
    (is (= "quant.javafx.main" (:main-ns opts)))
    (is (= :forbid (:oracle-jdk opts)))
    (is (= ["-Xmx512m"] (:extra-java-opts opts)))
    (is (true? (:dry-run? opts)))))
