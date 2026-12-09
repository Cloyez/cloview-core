;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.jdk-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [cloview.javafx.jdk :as jdk]))

(def ^:private liberica-full-sample
  {:vendor "BellSoft"
   :vm-vendor "BellSoft"
   :runtime-name "OpenJDK Runtime Environment"
   :vm-name "OpenJDK 64-Bit Server VM"
   :version "21.0.5+11-LTS"
   :java-home "/opt/bellsoft/liberica-full-21"
   :boot-modules #{"javafx.base" "javafx.controls" "javafx.graphics"
                   "javafx.media" "javafx.web" "jdk.jsobject"}})

(def ^:private temurin-sample
  {:vendor "Eclipse Adoptium"
   :vm-vendor "Eclipse Adoptium"
   :runtime-name "OpenJDK Runtime Environment"
   :vm-name "OpenJDK 64-Bit Server VM"
   :version "21.0.5"
   :java-home "/opt/temurin-21"
   :boot-modules #{}})

(def ^:private oracle-openjdk-sample
  {:vendor "Oracle Corporation"
   :vm-vendor "Oracle Corporation"
   :runtime-name "OpenJDK Runtime Environment"
   :vm-name "OpenJDK 64-Bit Server VM"
   :version "21.0.2"
   :java-home "/opt/jdk-21"
   :boot-modules #{}})

(def ^:private oracle-commercial-sample
  {:vendor "Oracle Corporation"
   :vm-vendor "Oracle Corporation"
   :runtime-name "Java(TM) SE Runtime Environment"
   :vm-name "Java HotSpot(TM) 64-Bit Server VM"
   :version "21.0.4"
   :java-home "C:/Program Files/Java/jdk-21"
   :boot-modules #{}})

(deftest classify-jdk-vendors
  (testing "BellSoft Liberica Full is non-Oracle and detects bundled JavaFX modules"
    (let [info (jdk/classify-jdk liberica-full-sample)]
      (is (true? (:liberica? info)))
      (is (true? (:javafx-in-jdk? info)))
      (is (false? (:oracle-vendor? info)))
      (is (false? (:oracle-commercial? info)))))

  (testing "Eclipse Adoptium Temurin is non-Oracle without bundled JavaFX"
    (let [info (jdk/classify-jdk temurin-sample)]
      (is (false? (:liberica? info)))
      (is (false? (:javafx-in-jdk? info)))
      (is (false? (:oracle-vendor? info)))
      (is (false? (:oracle-commercial? info)))))

  (testing "Oracle jdk.java.net OpenJDK build vs Commercial Java(TM) SE Oracle JDK"
    (let [ojdk (jdk/classify-jdk oracle-openjdk-sample)
          comm (jdk/classify-jdk oracle-commercial-sample)]
      (is (true? (:oracle-vendor? ojdk)))
      (is (true? (:openjdk-runtime? ojdk)))
      (is (false? (:oracle-commercial? ojdk)))

      (is (true? (:oracle-vendor? comm)))
      (is (false? (:openjdk-runtime? comm)))
      (is (true? (:oracle-commercial? comm))))))

(deftest policy-resolution-priority
  (testing "defaults to :ignore when unconfigured"
    (is (= :ignore (jdk/resolve-policy {:sys-prop nil :env-val nil}))))

  (testing "explicit :oracle-jdk overrides CLI, sys-prop, and env-val"
    (is (= :ignore (jdk/resolve-policy {:oracle-jdk :ignore
                                        :args ["--forbid-oracle-jdk"]
                                        :sys-prop "forbid"
                                        :env-val "forbid"})))
    (is (= :forbid (jdk/resolve-policy {:oracle-jdk true
                                        :sys-prop "ignore"
                                        :env-val "ignore"}))))

  (testing "CLI flags override sys-prop and env-val"
    (is (= :forbid (jdk/resolve-policy {:args ["--forbid-oracle-jdk"]
                                        :sys-prop "ignore"
                                        :env-val "ignore"})))
    (is (= :forbid-commercial (jdk/resolve-policy {:args ["--oracle-jdk=forbid-commercial"]
                                                   :sys-prop "warn"
                                                   :env-val "ignore"})))
    (is (= :warn (jdk/resolve-policy {:args ["--oracle-jdk" "warn"]
                                      :sys-prop nil
                                      :env-val "ignore"}))))

  (testing "sys-prop overrides env-val"
    (is (= :warn (jdk/resolve-policy {:sys-prop "warn" :env-val "forbid"})))
    (is (= :forbid (jdk/resolve-policy {:sys-prop "" :env-val "strict"}))))

  (testing "invalid policy throws structured ex-info"
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid :oracle-jdk policy"
                          (jdk/normalize-policy :bogus)))))

(deftest policy-enforcement-behavior
  (let [liberica (jdk/classify-jdk liberica-full-sample)
        ojdk (jdk/classify-jdk oracle-openjdk-sample)
        comm (jdk/classify-jdk oracle-commercial-sample)]
    (testing ":ignore allows even commercial Oracle JDK silently"
      (let [err (java.io.StringWriter.)]
        (binding [*err* err]
          (is (= :allow (:action (jdk/enforce-policy! {:oracle-jdk :ignore :jdk-info comm})))))
        (is (= "" (str err)))))

    (testing ":warn prints to *err* on Oracle vendor but does not throw"
      (let [err (java.io.StringWriter.)]
        (binding [*err* err]
          (is (= :warn (:action (jdk/enforce-policy! {:oracle-jdk :warn :jdk-info comm})))))
        (is (str/includes? (str err) "BellSoft Liberica Full")))
      (let [err (java.io.StringWriter.)]
        (binding [*err* err]
          (is (= :allow (:action (jdk/enforce-policy! {:oracle-jdk :warn :jdk-info liberica})))))
        (is (= "" (str err)))))

    (testing ":forbid-commercial blocks Java(TM) SE but permits Oracle-built OpenJDK and Liberica"
      (is (= :allow (:action (jdk/enforce-policy! {:oracle-jdk :forbid-commercial :jdk-info liberica}))))
      (is (= :allow (:action (jdk/enforce-policy! {:oracle-jdk :forbid-commercial :jdk-info ojdk}))))
      (try
        (jdk/enforce-policy! {:oracle-jdk :forbid-commercial :jdk-info comm})
        (is false "expected commercial Oracle JDK to throw")
        (catch clojure.lang.ExceptionInfo ex
          (is (= :cloview.javafx/oracle-jdk-forbidden (:type (ex-data ex))))
          (is (= :forbid-commercial (:policy (ex-data ex)))))))

    (testing ":forbid blocks any Oracle-vendor runtime and permits non-Oracle OpenJDKs"
      (is (= :allow (:action (jdk/enforce-policy! {:oracle-jdk :forbid :jdk-info liberica}))))
      (is (thrown? clojure.lang.ExceptionInfo
                   (jdk/enforce-policy! {:oracle-jdk :forbid :jdk-info ojdk})))
      (is (thrown? clojure.lang.ExceptionInfo
                   (jdk/enforce-policy! {:oracle-jdk :forbid :jdk-info comm}))))))

(deftest bundled-javafx-assertion
  (let [liberica (jdk/classify-jdk liberica-full-sample)
        temurin (jdk/classify-jdk temurin-sample)]
    (is (= liberica (jdk/assert-bundled-javafx! liberica)))
    (is (= 5 (count jdk/openjfx-maven-exclusions)))
    (try
      (jdk/assert-bundled-javafx! temurin)
      (is false "expected missing bundled JavaFX to throw")
      (catch clojure.lang.ExceptionInfo ex
        (is (= :cloview.javafx/missing-bundled-javafx (:type (ex-data ex))))))))

(deftest live-runtime-inspection
  (let [live (jdk/runtime-info)]
    (is (string? (:vendor live)))
    (is (string? (:version live)))
    (is (set? (:boot-modules live)))))
