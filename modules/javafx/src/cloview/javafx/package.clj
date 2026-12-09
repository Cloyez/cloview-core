;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.javafx.package
  "Self-contained JavaFX desktop bundler wrapping JDK 17+ `jpackage`.

  Produces a standalone native application directory (`--type app-image`, default) or OS
  installer (`msi`, `exe`, `dmg`, `pkg`, `deb`, `rpm`) carrying a stripped private JVM
  runtime so target corporate machines require zero system-wide `java.exe` / JDK
  installation and trigger zero endpoint JVM asset-scanner or Oracle audit alerts:

  - Auto-discovers a JDK 17+ `jpackage` toolchain (`--jdk-home`, `CLOVIEW_PACKAGE_JDK_HOME`,
    current `java.home`, `JAVA_HOME`, `PATH`, or installed BellSoft Liberica Full 25/21/17
    directories);
  - Pre-flight validates the packaging JDK's `<jdk-home>/release` metadata against
    `cloview.javafx.jdk/enforce-policy!` (defaulting to `:forbid-commercial` for
    redistributable builds; configurable via `--oracle-jdk ignore|warn|forbid-commercial|forbid`);
  - When the packaging JDK includes `jmods/javafx.controls.jmod` and `javafx.web.jmod`
    (such as BellSoft Liberica Full), automatically strips redundant Maven `org.openjfx`
    `javafx-*.jar` archives from the staged input and links the JDK's native `GPLv2+CE`
    OpenJFX modules directly into the private runtime via `--add-modules`;
  - Copies Mode B `backend/` (when present) into `$APPDIR/backend/` and injects
    `-Dcloview.app.dir=$APPDIR` + `-Djavafx.animation.pulse=120`."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [cloview.javafx.jdk :as jdk])
  (:import [java.io File FileInputStream FileOutputStream]
           [java.nio.charset StandardCharsets]
           [java.nio.file Files Path]
           [java.nio.file.attribute FileAttribute]
           [java.util.jar JarEntry JarOutputStream Manifest Attributes$Name]))

(set! *warn-on-reflection* true)

(def ^:private windows?
  (str/starts-with? (str/lower-case (str (System/getProperty "os.name"))) "windows"))

(def ^:private exe-suffix (if windows? ".exe" ""))

(def candidate-runtime-modules
  "JDK and OpenJFX modules linked into the private `jpackage` runtime when present in
  `<jdk-home>/jmods/`."
  ["java.base"
   "java.datatransfer"
   "java.desktop"
   "java.logging"
   "java.management"
   "java.naming"
   "java.net.http"
   "java.prefs"
   "java.scripting"
   "java.sql"
   "java.xml"
   "jdk.crypto.ec"
   "jdk.jsobject"
   "jdk.unsupported"
   "javafx.base"
   "javafx.controls"
   "javafx.graphics"
   "javafx.media"
   "javafx.swing"
   "javafx.web"])

(defn- unquote-val [s]
  (let [t (str/trim (str s))]
    (if (and (>= (count t) 2)
             (str/starts-with? t "\"")
             (str/ends-with? t "\""))
      (subs t 1 (dec (count t)))
      t)))

(defn parse-release-text
  "Parse the key=value lines of a JDK `<jdk-home>/release` file into a string map."
  [text]
  (into {}
        (keep (fn [line]
                (let [trimmed (str/trim line)]
                  (when (and (seq trimmed) (not (str/starts-with? trimmed "#")))
                    (let [idx (.indexOf trimmed "=")]
                      (when (pos? idx)
                        [(subs trimmed 0 idx)
                         (unquote-val (subs trimmed (inc idx)))]))))))
        (str/split-lines (str (or text "")))))

(defn inspect-jdk-home
  "Inspect a JDK installation directory (`<jdk-home>/release` and `<jdk-home>/jmods/`) and
  return a `cloview.javafx.jdk/classify-jdk`-compatible info map augmented with
  `:jpackage-bin`, `:has-jpackage?`, `:available-jmods`, and `:javafx-jmods?`."
  [jdk-home]
  (let [home (io/file (str jdk-home))
        rel-file (io/file home "release")
        rel (if (.isFile rel-file)
              (parse-release-text (slurp rel-file :encoding "UTF-8"))
              {})
        jmods-dir (io/file home "jmods")
        rel-mods (if-some [ms (get rel "MODULES")]
                   (into #{} (remove str/blank?) (str/split ms #"\s+"))
                   #{})
        disk-jmods (if (.isDirectory jmods-dir)
                     (into #{}
                           (keep (fn [^File f]
                                   (let [n (.getName f)]
                                     (when (str/ends-with? n ".jmod")
                                       (subs n 0 (- (count n) 5))))))
                           (.listFiles jmods-dir))
                     #{})
        all-mods (into rel-mods disk-jmods)
        implementor (or (get rel "IMPLEMENTOR") "")
        impl-ver (or (get rel "IMPLEMENTOR_VERSION") "")
        java-ver (or (get rel "JAVA_VERSION") "")
        ;; JDK `release` files have no RUNTIME_NAME key; treat non-Oracle implementors as OpenJDK
        ;; and check IMPLEMENTOR_VERSION / SOURCE for Oracle commercial markers when vendor is Oracle.
        oracle-impl? (str/includes? (str/lower-case implementor) "oracle")
        runtime-guess (cond
                        (not oracle-impl?) (str "OpenJDK Runtime Environment " impl-ver)
                        (str/includes? (str/lower-case impl-ver) "openjdk") "OpenJDK Runtime Environment"
                        ;; Oracle's commercial JDK release files omit OpenJDK in IMPLEMENTOR_VERSION
                        ;; or carry Java SE / LTS commercial identifiers
                        :else "Java(TM) SE Runtime Environment")
        jpackage-file (io/file home "bin" (str "jpackage" exe-suffix))
        javafx-jmods? (and (contains? disk-jmods "javafx.controls")
                           (contains? disk-jmods "javafx.graphics")
                           (contains? disk-jmods "javafx.web"))
        base-info (jdk/classify-jdk {:vendor implementor
                                     :vm-vendor implementor
                                     :runtime-name runtime-guess
                                     :vm-name runtime-guess
                                     :version java-ver
                                     :java-home (.getPath home)
                                     :boot-modules all-mods})]
    (assoc base-info
           :jpackage-bin (.getPath jpackage-file)
           :has-jpackage? (.isFile jpackage-file)
           :available-jmods disk-jmods
           :javafx-jmods? javafx-jmods?)))

(defn- path-jpackage-home []
  (let [path-env (or (System/getenv "PATH") "")
        sep File/pathSeparator]
    (some (fn [dir]
            (when (seq (str/trim dir))
              (let [bin (io/file (str/trim dir) (str "jpackage" exe-suffix))]
                (when (.isFile bin)
                  (some-> bin .getCanonicalFile .getParentFile .getParentFile .getPath)))))
          (str/split path-env (re-pattern (java.util.regex.Pattern/quote sep))))))

(defn- standard-liberica-homes []
  (let [roots (if windows?
                [(io/file "C:/Program Files/BellSoft")]
                [(io/file "/Library/Java/JavaVirtualMachines")
                 (io/file "/usr/lib/jvm")])
        score (fn [^File d]
                (let [n (str/lower-case (.getName d))
                      full? (str/includes? n "full")
                      ver (or (some-> (re-find #"(\d+)" n) second Long/parseLong) 0)]
                  [(if full? 1 0) ver n]))]
    (->> roots
         (filter #(.isDirectory ^File %))
         (mapcat #(.listFiles ^File %))
         (filter #(.isDirectory ^File %))
         (map (fn [^File d]
                (let [mac-home (io/file d "Contents" "Home")]
                  (if (.isDirectory mac-home) mac-home d))))
         (filter #(let [n (str/lower-case (.getName ^File %))]
                    (or (str/includes? n "liberica")
                        (str/includes? n "bellsoft"))))
         (sort-by score #(compare %2 %1))
         (map #(.getPath ^File %)))))

(defn discover-packaging-jdk
  "Locate a JDK 17+ home carrying `bin/jpackage`. Checks `:jdk-home`,
  `CLOVIEW_PACKAGE_JDK_HOME`, `(System/getProperty \"java.home\")`, `JAVA_HOME`, `PATH`,
  and installed BellSoft Liberica Full directories (preferring Full 25/21/17)."
  ([] (discover-packaging-jdk nil))
  ([{:keys [jdk-home]}]
   (let [explicit (or (when (seq (str jdk-home)) (str jdk-home))
                      (let [e (System/getenv "CLOVIEW_PACKAGE_JDK_HOME")]
                        (when (seq e) e)))]
     (if explicit
       (let [info (inspect-jdk-home explicit)]
         (if (:has-jpackage? info)
           info
           (throw (ex-info (str "No jpackage binary found in specified JDK home: " explicit
                                " (JDK 17+ required; BellSoft Liberica Full 21+ LTS recommended)")
                           {:type :cloview.javafx/jpackage-not-found :jdk-home explicit}))))
       (let [candidates (distinct
                         (remove str/blank?
                                 (concat [(System/getProperty "java.home")
                                          (System/getenv "JAVA_HOME")
                                          (path-jpackage-home)]
                                         (standard-liberica-homes))))
             infos (map inspect-jdk-home candidates)
             ;; Prefer a jpackage-capable JDK that also bundles javafx jmods (Liberica Full),
             ;; otherwise fall back to the first jpackage-capable JDK.
             picked (or (first (filter #(and (:has-jpackage? %) (:javafx-jmods? %)) infos))
                        (first (filter :has-jpackage? infos)))]
         (or picked
             (throw (ex-info (str "jpackage not found (requires JDK 17+; active java.home is "
                                  (System/getProperty "java.home") " ["
                                  (System/getProperty "java.version")
                                  "]). Install BellSoft Liberica Full JDK 21+ LTS or pass --jdk-home <dir>.")
                             {:type :cloview.javafx/jpackage-not-found
                              :checked candidates}))))))))

(defn openjfx-jar-name?
  "True if `filename` is a Maven `org.openjfx` artifact (`javafx-{base,controls,graphics,media,swing,fxml,web}-*.jar`)."
  [filename]
  (boolean (re-matches #"javafx-(base|controls|graphics|media|swing|fxml|web)-[0-9].*\.jar"
                       (str filename))))

(defn split-classpath
  "Split a platform classpath string (or seq of path strings) into `{:dirs [...] :jars [...]}`
  of existing `File`s."
  [cp]
  (let [entries (if (string? cp)
                  (str/split cp (re-pattern (java.util.regex.Pattern/quote File/pathSeparator)))
                  (map str cp))]
    (reduce (fn [acc p]
              (let [trimmed (str/trim (str p))]
                (if (str/blank? trimmed)
                  acc
                  (let [f (io/file trimmed)]
                    (cond
                      (.isDirectory f) (update acc :dirs conj f)
                      (and (.isFile f) (str/ends-with? (str/lower-case (.getName f)) ".jar"))
                      (update acc :jars conj f)
                      :else acc)))))
            {:dirs [] :jars []}
            entries)))

(defn write-sources-jar!
  "Package every file inside `dirs` into a deterministic `out-jar` (`File` or path).
  Earlier directories win on duplicate relative paths (matching JVM classpath precedence)."
  [dirs out-jar]
  (let [jar-file (io/file out-jar)
        _ (.mkdirs (.getParentFile (.getAbsoluteFile jar-file)))
        manifest (doto (Manifest.)
                   (-> .getMainAttributes (.put Attributes$Name/MANIFEST_VERSION "1.0")))
        seen (atom #{})
        buf (byte-array 16384)]
    (with-open [fos (FileOutputStream. jar-file)
                jos (JarOutputStream. fos manifest)]
      (doseq [^File root dirs
              :when (.isDirectory root)
              :let [root-path (.toPath (.getCanonicalFile root))
                    files (->> (file-seq root)
                               (filter #(.isFile ^File %))
                               (sort-by #(.getPath ^File %)))]
              ^File f files]
        (let [rel (-> (.relativize root-path (.toPath (.getCanonicalFile f)))
                      str
                      (str/replace "\\" "/"))]
          (when (and (seq rel) (not (contains? @seen rel)))
            (swap! seen conj rel)
            (let [entry (doto (JarEntry. rel)
                          (.setTime 1704067200000))]
              (.putNextEntry jos entry)
              (with-open [fis (FileInputStream. f)]
                (loop []
                  (let [n (.read fis buf)]
                    (when (pos? n)
                      (.write jos buf 0 n)
                      (recur)))))
              (.closeEntry jos))))))
    jar-file))

(defn- copy-tree! [^File src ^File dst]
  (let [src-root (.toPath (.getCanonicalFile src))]
    (doseq [^File f (file-seq src)]
      (let [rel (str (.relativize src-root (.toPath (.getCanonicalFile f))))
            target (if (str/blank? rel) dst (io/file dst rel))]
        (if (.isDirectory f)
          (.mkdirs target)
          (do (.mkdirs (.getParentFile target))
              (io/copy f target)))))))

(defn- delete-tree! [^File dir]
  (when (.exists dir)
    (doseq [^File f (reverse (file-seq dir))]
      (.setWritable f true)
      (.delete f))))

(defn select-runtime-modules
  "Ordered vector of `--add-modules` names to pass to `jpackage` given `jdk-info`."
  [{:keys [available-jmods javafx-jmods?]}]
  (if (seq available-jmods)
    (->> candidate-runtime-modules
         (filter (fn [m]
                   (and (contains? available-jmods m)
                        (or javafx-jmods? (not (str/starts-with? m "javafx."))))))
         vec)
    []))

(defn plan-jpackage
  "Pure command planner for `jpackage`. Returns `{:command [...] :main-jar \"...\"
  :copied-jars [...] :stripped-openjfx-jars [...] :add-modules [...]}`."
  [{:keys [jdk-info app-name app-version package-type input-dir dest-dir main-ns
           jars extra-java-opts]}]
  (let [strip-openjfx? (boolean (:javafx-jmods? jdk-info))
        kept-jars (vec (remove #(and strip-openjfx? (openjfx-jar-name? (.getName ^File %))) jars))
        stripped (vec (filter #(and strip-openjfx? (openjfx-jar-name? (.getName ^File %))) jars))
        clojure-jar (first (filter #(re-matches #"clojure-1\..*\.jar" (.getName ^File %)) kept-jars))
        _ (when-not clojure-jar
            (throw (ex-info "No clojure-1.*.jar found on classpath for jpackage --main-jar"
                            {:type :cloview.javafx/missing-clojure-jar
                             :jars (mapv #(.getName ^File %) kept-jars)})))
        main-jar-name (.getName ^File clojure-jar)
        add-mods (select-runtime-modules jdk-info)
        pkg-type (or package-type "app-image")
        ver (or app-version "0.1.0")
        java-opts (into ["-Djavafx.animation.pulse=120"
                         "-Dcloview.app.dir=$APPDIR"]
                        extra-java-opts)
        cmd (cond-> [(str (:jpackage-bin jdk-info))
                     "--type" (str pkg-type)
                     "--name" (str app-name)
                     "--app-version" (str ver)
                     "--input" (str input-dir)
                     "--dest" (str dest-dir)
                     "--main-jar" main-jar-name
                     "--main-class" "clojure.main"
                     "--arguments" "-m"
                     "--arguments" (str main-ns)]
              (seq add-mods) (into ["--add-modules" (str/join "," add-mods)])
              true (into (mapcat (fn [opt] ["--java-options" (str opt)]) java-opts)))]
    {:command cmd
     :main-jar main-jar-name
     :kept-jars kept-jars
     :stripped-openjfx-jars stripped
     :add-modules add-mods}))

(defn package!
  "Stage classpath + optional `backend/` and invoke `jpackage` to produce a self-contained
  native JavaFX bundle with a private runtime.

  Options:
    :app-name        executable/bundle name (default \"Greeter\")
    :main-ns         entry namespace with `-main` (default \"greeter.javafx.main\")
    :classpath       classpath string (defaults to running JVM `java.class.path`)
    :app-dir         project root checked for `backend/backend-manifest.json` (default \".\")
    :dest-dir        output directory (default \"target/dist\")
    :package-type    \"app-image\" (default) | \"msi\" | \"exe\" | \"dmg\" | \"pkg\" | \"deb\" | \"rpm\"
    :app-version     bundle version (default \"0.1.0\")
    :jdk-home        explicit JDK 17+ home (optional; auto-discovers BellSoft Liberica Full)
    :oracle-jdk      pre-flight audit policy on the packaging JDK (default `:forbid-commercial`)
    :extra-java-opts additional `--java-options` vector
    :dry-run?        when true, stage and return the plan map without executing `jpackage`"
  [{:keys [app-name main-ns classpath app-dir dest-dir package-type app-version
           jdk-home oracle-jdk extra-java-opts dry-run?]
    :or {app-name "Greeter"
         main-ns "greeter.javafx.main"
         app-dir "."
         dest-dir "target/dist"
         package-type "app-image"
         app-version "0.1.0"}}]
  (let [jdk-info (discover-packaging-jdk {:jdk-home jdk-home})
        eff-policy (or (when (some? oracle-jdk) (jdk/normalize-policy oracle-jdk))
                       (jdk/resolve-policy {:oracle-jdk nil})
                       :forbid-commercial)
        ;; If resolve-policy fell back to :ignore only because nothing was set, default to
        ;; :forbid-commercial during redistributable packaging unless explicitly overridden.
        pkg-policy (if (and (nil? oracle-jdk)
                            (nil? (System/getProperty "cloview.javafx.oracle-jdk"))
                            (nil? (System/getenv "CLOVIEW_JAVAFX_ORACLE_JDK")))
                     :forbid-commercial
                     eff-policy)
        _ (jdk/enforce-policy! {:oracle-jdk pkg-policy :jdk-info jdk-info})
        cp (or classpath (System/getProperty "java.class.path"))
        {:keys [dirs jars]} (split-classpath cp)
        ^Path tmp-stage (Files/createTempDirectory "cloview-jpackage-input-"
                                                   (make-array FileAttribute 0))
        stage-dir (.toFile tmp-stage)
        dest-file (io/file dest-dir)]
    (try
      (write-sources-jar! dirs (io/file stage-dir "app-sources.jar"))
      (let [{:keys [command kept-jars stripped-openjfx-jars] :as plan}
            (plan-jpackage {:jdk-info jdk-info
                            :app-name app-name
                            :app-version app-version
                            :package-type package-type
                            :input-dir (.getAbsolutePath stage-dir)
                            :dest-dir (.getAbsolutePath dest-file)
                            :main-ns main-ns
                            :jars jars
                            :extra-java-opts extra-java-opts})]
        (doseq [^File jf kept-jars]
          (io/copy jf (io/file stage-dir (.getName jf))))
        (let [backend-dir (io/file app-dir "backend")]
          (when (.isFile (io/file backend-dir "backend-manifest.json"))
            (copy-tree! backend-dir (io/file stage-dir "backend"))))
        (if dry-run?
          (assoc plan :jdk jdk-info :policy pkg-policy :dry-run? true)
          (do
            (when (= package-type "app-image")
              (delete-tree! (io/file dest-file app-name)))
            (.mkdirs dest-file)
            (println (str "[cloview.javafx.package] Bundling " app-name " (" package-type ") with "
                          (:vendor jdk-info) " JDK " (:version jdk-info)
                          (if (:javafx-jmods? jdk-info)
                            (str " [bundled LTS OpenJFX jmods; stripped "
                                 (count stripped-openjfx-jars) " Maven org.openjfx jars]")
                            " [classpath OpenJFX jars]")
                          " -> " (.getPath (io/file dest-file app-name))))
            (let [pb (doto (ProcessBuilder. ^java.util.List command)
                       (.inheritIO))
                  proc (.start pb)
                  exit (.waitFor proc)]
              (when-not (zero? exit)
                (throw (ex-info (str "jpackage exited with code " exit)
                                {:type :cloview.javafx/jpackage-failed
                                 :exit exit
                                 :command command})))
              (assoc plan
                     :jdk jdk-info
                     :policy pkg-policy
                     :output-dir (.getPath (io/file dest-file app-name)))))))
      (finally
        (delete-tree! stage-dir)))))

(defn parse-cli-args
  "Parse CLI arguments for `clojure -M:package-javafx` / `bb package:javafx`."
  [args]
  (loop [xs (seq args) opts {:extra-java-opts []}]
    (if-some [[a & more] xs]
      (case a
        "--name" (recur (next more) (assoc opts :app-name (first more)))
        "--main-ns" (recur (next more) (assoc opts :main-ns (first more)))
        "--classpath" (recur (next more) (assoc opts :classpath (first more)))
        "--app-dir" (recur (next more) (assoc opts :app-dir (first more)))
        "--dest" (recur (next more) (assoc opts :dest-dir (first more)))
        "--type" (recur (next more) (assoc opts :package-type (first more)))
        "--app-version" (recur (next more) (assoc opts :app-version (first more)))
        "--jdk-home" (recur (next more) (assoc opts :jdk-home (first more)))
        "--oracle-jdk" (recur (next more) (assoc opts :oracle-jdk (first more)))
        "--forbid-oracle-jdk" (recur more (assoc opts :oracle-jdk :forbid))
        "--ignore-oracle-jdk" (recur more (assoc opts :oracle-jdk :ignore))
        "--java-option" (recur (next more) (update opts :extra-java-opts conj (first more)))
        "--dry-run" (recur more (assoc opts :dry-run? true))
        (throw (ex-info (str "Unknown package:javafx option: " a)
                        {:option a})))
      opts)))

(defn -main [& args]
  (package! (parse-cli-args args)))
