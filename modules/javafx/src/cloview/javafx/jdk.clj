;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.jdk
  "Runtime JDK provenance inspection and optional Oracle JDK audit guard for JavaFX apps.

  Oracle JDK 11+ stripped bundled JavaFX modules while introducing commercial OTN / NFTC
  audit exposure in enterprise environments. Cloview defaults to `:ignore` (zero friction
  when developers do not care), while allowing applications, CI pipelines, or enterprise
  deployments to opt into `:warn`, `:forbid-commercial`, or `:forbid` via:

  - `(app/start! {:oracle-jdk :forbid ...})` (or `:args` CLI flags `--forbid-oracle-jdk`,
    `--warn-oracle-jdk`, `--oracle-jdk <policy>`);
  - JVM system property `-Dcloview.javafx.oracle-jdk=ignore|warn|forbid-commercial|forbid`;
  - Environment variable `CLOVIEW_JAVAFX_ORACLE_JDK=ignore|warn|forbid-commercial|forbid`.

  Pure `java.base` + `clojure.core` (loads without JavaFX classes on headless test paths)."
  (:require [clojure.string :as str])
  (:import [java.lang ModuleLayer]))

(set! *warn-on-reflection* true)

(def javafx-module-names
  "Core OpenJFX & JS bridge modules bundled inside full-featured OpenJDK distributions
  such as BellSoft Liberica Full and Azul Zulu FX."
  ["javafx.base"
   "javafx.controls"
   "javafx.graphics"
   "javafx.media"
   "javafx.web"
   "jdk.jsobject"])

(def ^:private policy-aliases
  {:ignore            :ignore
   :allow             :ignore
   :none              :ignore
   :off               :ignore
   :false             :ignore
   :warn              :warn
   :warning           :warn
   :forbid-commercial :forbid-commercial
   :commercial        :forbid-commercial
   :forbid            :forbid
   :strict            :forbid
   :error             :forbid
   :deny              :forbid})

(def valid-policies
  "Canonical `:oracle-jdk` policy keywords."
  #{:ignore :warn :forbid-commercial :forbid})

(defn boot-javafx-modules
  "Set of `javafx.*` / `jdk.jsobject` module names present in `(ModuleLayer/boot)`."
  []
  (let [^ModuleLayer layer (ModuleLayer/boot)]
    (into #{}
          (filter (fn [^String m]
                    (.isPresent (.findModule layer m))))
          javafx-module-names)))

(defn- ci-includes? [s needle]
  (boolean (and s (str/includes? (str/lower-case (str s)) needle))))

(defn classify-jdk
  "Classify a JVM properties map `{:keys [vendor vm-vendor runtime-name vm-name version
  java-home boot-modules]}`.

  Note: `java.vm.specification.vendor` is `\"Oracle Corporation\"` on every compliant JVM
  and is intentionally never inspected here."
  [{:keys [vendor vm-vendor runtime-name vm-name version java-home boot-modules]}]
  (let [vendor-s (str (or vendor ""))
        vm-vendor-s (str (or vm-vendor ""))
        runtime-s (str (or runtime-name ""))
        vm-s (str (or vm-name ""))
        mods (set (or boot-modules #{}))
        oracle-vendor? (or (ci-includes? vendor-s "oracle")
                           (ci-includes? vm-vendor-s "oracle"))
        openjdk-runtime? (or (ci-includes? runtime-s "openjdk")
                             (ci-includes? vm-s "openjdk"))
        oracle-commercial? (and oracle-vendor? (not openjdk-runtime?))
        liberica? (or (ci-includes? vendor-s "bellsoft")
                      (ci-includes? runtime-s "liberica"))
        javafx-in-jdk? (and (contains? mods "javafx.controls")
                            (contains? mods "javafx.graphics")
                            (contains? mods "javafx.web"))]
    {:vendor vendor-s
     :vm-vendor vm-vendor-s
     :runtime-name runtime-s
     :vm-name vm-s
     :version (str (or version ""))
     :java-home (str (or java-home ""))
     :boot-modules mods
     :oracle-vendor? oracle-vendor?
     :openjdk-runtime? openjdk-runtime?
     :oracle-commercial? oracle-commercial?
     :liberica? liberica?
     :javafx-in-jdk? javafx-in-jdk?}))

(defn runtime-info
  "Inspect the currently running JVM."
  []
  (classify-jdk {:vendor (System/getProperty "java.vendor")
                 :vm-vendor (System/getProperty "java.vm.vendor")
                 :runtime-name (System/getProperty "java.runtime.name")
                 :vm-name (System/getProperty "java.vm.name")
                 :version (System/getProperty "java.version")
                 :java-home (System/getProperty "java.home")
                 :boot-modules (boot-javafx-modules)}))

(defn normalize-policy
  "Coerce a keyword, string, boolean, or nil into a canonical `:oracle-jdk` policy keyword
  (`:ignore`, `:warn`, `:forbid-commercial`, or `:forbid`). Throws `ex-info` on unknown
  values."
  [x]
  (cond
    (nil? x) nil
    (false? x) :ignore
    (true? x) :forbid
    :else
    (let [k (cond
              (keyword? x) (keyword (str/lower-case (name x)))
              (string? x) (let [trimmed (str/trim x)]
                            (when (seq trimmed)
                              (keyword (str/lower-case
                                        (if (str/starts-with? trimmed ":")
                                          (subs trimmed 1)
                                          trimmed)))))
              :else ::invalid)]
      (if (nil? k)
        nil
        (or (get policy-aliases k)
            (throw (ex-info (str "Invalid :oracle-jdk policy " (pr-str x)
                                 " (expected :ignore, :warn, :forbid-commercial, or :forbid)")
                            {:type :cloview.javafx/invalid-oracle-jdk-policy
                             :value x
                             :valid valid-policies})))))))

(defn parse-cli-policy
  "Extract an `:oracle-jdk` policy override from CLI arguments `args`, or nil if none."
  [args]
  (loop [xs (seq args) found nil]
    (if-some [[a & more] xs]
      (let [s (str a)]
        (cond
          (= s "--forbid-oracle-jdk") (recur more :forbid)
          (= s "--forbid-commercial-oracle-jdk") (recur more :forbid-commercial)
          (= s "--warn-oracle-jdk") (recur more :warn)
          (= s "--ignore-oracle-jdk") (recur more :ignore)
          (= s "--oracle-jdk")
          (if-some [v (first more)]
            (recur (next more) (normalize-policy v))
            (throw (ex-info "--oracle-jdk requires a policy argument (ignore|warn|forbid-commercial|forbid)"
                            {:type :cloview.javafx/invalid-oracle-jdk-policy})))
          (str/starts-with? s "--oracle-jdk=")
          (recur more (normalize-policy (subs s (count "--oracle-jdk="))))
          :else (recur more found)))
      found)))

(defn resolve-policy
  "Resolve the effective `:oracle-jdk` policy from `opts`, CLI `:args`, JVM property
  `cloview.javafx.oracle-jdk`, environment variable `CLOVIEW_JAVAFX_ORACLE_JDK`, or
  `:ignore` by default."
  ([] (resolve-policy nil))
  ([{:keys [oracle-jdk args sys-prop env-val] :as opts}]
   (or (when (contains? opts :oracle-jdk) (normalize-policy oracle-jdk))
       (parse-cli-policy args)
       (normalize-policy (if (contains? opts :sys-prop)
                           sys-prop
                           (System/getProperty "cloview.javafx.oracle-jdk")))
       (normalize-policy (if (contains? opts :env-val)
                           env-val
                           (System/getenv "CLOVIEW_JAVAFX_ORACLE_JDK")))
       :ignore)))

(defn- audit-message [policy {:keys [vendor runtime-name version oracle-commercial?]}]
  (let [kind (if oracle-commercial?
               "commercial Oracle Java SE runtime"
               "Oracle-vendor JVM runtime")]
    (str "[cloview.javafx] Detected " kind " ("
         (if (seq runtime-name) runtime-name "unknown runtime")
         ", vendor=\"" vendor "\", version=\"" version "\", policy=" (name policy) "). "
         "Oracle JDK 11+ does not bundle JavaFX and may trigger commercial license audits "
         "in enterprise environments. Recommended runtime: BellSoft Liberica Full JDK 21+ LTS "
         "(GPLv2+CE OpenJDK with bundled OpenJFX), or set :oracle-jdk :ignore to silence.")))

(defn evaluate-policy
  "Pure evaluation of `policy` against `jdk-info` (from `classify-jdk` or `runtime-info`).
  Returns `{:action :allow|:warn|:forbid :policy policy :jdk jdk-info :message string-or-nil}`."
  [policy {:keys [oracle-vendor? oracle-commercial?] :as jdk-info}]
  (let [p (or (normalize-policy policy) :ignore)]
    (case p
      :ignore
      {:action :allow :policy p :jdk jdk-info :message nil}

      :warn
      (if oracle-vendor?
        {:action :warn :policy p :jdk jdk-info :message (audit-message p jdk-info)}
        {:action :allow :policy p :jdk jdk-info :message nil})

      :forbid-commercial
      (if oracle-commercial?
        {:action :forbid :policy p :jdk jdk-info :message (audit-message p jdk-info)}
        {:action :allow :policy p :jdk jdk-info :message nil})

      :forbid
      (if oracle-vendor?
        {:action :forbid :policy p :jdk jdk-info :message (audit-message p jdk-info)}
        {:action :allow :policy p :jdk jdk-info :message nil}))))

(def openjfx-maven-exclusions
  "Maven coordinates pulled transitively by `cljfx` that can be excluded when running on
  a JDK with built-in OpenJFX modules (such as BellSoft Liberica Full or Azul Zulu FX)."
  '[org.openjfx/javafx-base
    org.openjfx/javafx-controls
    org.openjfx/javafx-graphics
    org.openjfx/javafx-media
    org.openjfx/javafx-web])

(defn assert-bundled-javafx!
  "Verify that `jdk-info` (defaults to `(runtime-info)`) carries built-in OpenJFX modules
  in `ModuleLayer/boot` (`javafx.controls`, `javafx.graphics`, `javafx.web`). Useful when
  running under the `:liberica-full` alias that excludes Maven `org.openjfx` EA jars."
  ([] (assert-bundled-javafx! (runtime-info)))
  ([{:keys [javafx-in-jdk? vendor runtime-name version boot-modules] :as jdk-info}]
   (if javafx-in-jdk?
     jdk-info
     (throw (ex-info (str "[cloview.javafx] Built-in OpenJFX modules were not found in the active JDK ("
                          runtime-name ", vendor=\"" vendor "\", version=\"" version "\"). "
                          "Either run with BellSoft Liberica Full JDK (21+ LTS recommended) "
                          "or omit the :liberica-full alias so Maven OpenJFX jars are included.")
                     {:type :cloview.javafx/missing-bundled-javafx
                      :boot-modules boot-modules
                      :jdk jdk-info})))))

(defn enforce-policy!
  "Enforce `:oracle-jdk` policy for `opts` (optional `:jdk-info` overrides `runtime-info`
  for deterministic tests). Prints to `*err*` on `:warn` and throws `ex-info` on `:forbid`."
  ([] (enforce-policy! nil))
  ([opts]
   (let [policy (resolve-policy opts)
         info (or (:jdk-info opts) (runtime-info))
         {:keys [action message] :as verdict} (evaluate-policy policy info)]
     (case action
       :allow verdict
       :warn (do (binding [*out* *err*]
                   (println message))
                 verdict)
       :forbid (throw (ex-info message
                               {:type :cloview.javafx/oracle-jdk-forbidden
                                :policy policy
                                :jdk info}))))))
