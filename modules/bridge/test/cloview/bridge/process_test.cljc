;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.bridge.process-test
  "Real child processes started through cloview.bridge.process and driven by the client,
  on Clojure/JVM and ClojureCLR: the Java and Dart reference backends
  (modules/bridge/backends/{java,dart}), plus tree termination (:kill! reaching a
  grandchild). Each backend test skips with a passing marker when its runtime or source
  cannot be found, and on ClojureDart (no process transport there yet)."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [cloview.bridge.client :as client]
            [cloview.bridge.process :as process]
            [cloview.fx.timer :as timer]))

#?(:cljd nil
   :default
   (do
     (defn- file-exists? [path]
       #?(:clj (.isFile (java.io.File. ^String path)) :cljr (System.IO.File/Exists path)))

     (defn- parent [path]
       #?(:clj (.getParent (java.io.File. ^String path))
          :cljr (some-> (System.IO.Directory/GetParent path) (.FullName))))

     (defn- env-var [k]
       #?(:clj (System/getenv k)
          :cljr (System.Environment/GetEnvironmentVariable k)))

     (defn- start-dirs []
       (let [cwd #?(:clj (System/getProperty "user.dir") :cljr System.Environment/CurrentDirectory)
             load-path (or (env-var "CLOJURE_LOAD_PATH") "")]
         (into [cwd] (remove str/blank?) (str/split load-path #"[;:](?![\\/])"))))

     (defn- repo-file
       "Locate `rel` (e.g. \"modules/bridge/backends/java/Backend.java\") in the
       repository at or above a start dir."
       [rel]
       (some (fn [start]
               (loop [dir start]
                 (when dir
                   (let [f (str dir "/" rel)]
                     (if (file-exists? f) f (let [p (parent dir)] (when (not= p dir) (recur p))))))))
             (start-dirs)))

     (defn- java-command []
       #?(:clj (let [home (System/getProperty "java.home")
                     exe (java.io.File. (str home "/bin/java.exe"))]
                 (if (.isFile exe) (str exe) (str home "/bin/java")))
          :cljr "java"))

     (defn- dart-on-path? []
       (let [win? (= "windows" (process/platform))
             raw (or (env-var "PATH") (env-var "Path") "")
             sep (if win? #";" #":")
             names (if win? ["dart.exe" "dart.bat" "dart.cmd"] ["dart"])]
         (boolean
           (some (fn [dir]
                   (let [d (str/replace dir #"^\"|\"$" "")]
                     (when-not (str/blank? d)
                       (some #(file-exists? (str d "/" %)) names))))
                 (str/split raw sep)))))

     (defn- dart-command [src]
       (when (dart-on-path?)
         (if (= "windows" (process/platform))
           ["cmd" "/c" "dart" src]
           ["dart" src])))

     (defn- await! [p] (deref p 30000 ::timeout))

     (defn- sleep-ms! [ms]
       #?(:clj (Thread/sleep (long ms))
          :cljr (System.Threading.Thread/Sleep (int ms))))

     (defn- parse-pid [s]
       #?(:clj (Long/parseLong s)
          :cljr (System.Int64/Parse s)))

     (defn- pid-alive? [pid]
       #?(:clj (let [opt (java.lang.ProcessHandle/of (long pid))]
                 (and (.isPresent opt)
                      (.isAlive ^java.lang.ProcessHandle (.get opt))))
          :cljr (try
                  (let [p (System.Diagnostics.Process/GetProcessById (int pid))]
                    (try (not (.HasExited p))
                         (finally (.Dispose p))))
                  (catch System.Exception _ false))))

     (defn- force-kill-pid! [pid]
       #?(:clj (let [opt (java.lang.ProcessHandle/of (long pid))]
                 (when (.isPresent opt)
                   (.destroyForcibly ^java.lang.ProcessHandle (.get opt))))
          :cljr (try
                  (let [p (System.Diagnostics.Process/GetProcessById (int pid))]
                    (try (.Kill p true)
                         (finally (.Dispose p))))
                  (catch System.Exception _ nil))))

     (defn- exercise-reference-backend!
       "Run the standard reference-backend checks against `command` expecting server
       `expected-name`; when `check-utf8?` is true, also verify text/upper with
       non-ASCII UTF-8 text."
       [command env expected-name check-utf8?]
       (let [ready (promise) exited (promise)
             statuses (atom [])
             c-atom (atom nil)
             t (try (process/spawn {:command command :env env}
                                   {:on-line (fn [l] (client/receive! @c-atom l))
                                    :on-exit (fn [info] (client/closed! @c-atom info) (deliver exited info))})
                    (catch #?(:clj Throwable :cljr System.Exception) _ nil))]
         (if (nil? t)
           (is true (str expected-name " runtime not found: skipped"))
           (let [c (client/create t {:schedule! timer/schedule! :startup-timeout-ms 60000
                                     :on-status (fn [s info] (swap! statuses conj s)
                                                  (when (= s :ready) (deliver ready info)))})]
             (reset! c-atom c)
             (client/start! c {:name "process-test"})
             (is (= expected-name (:name (await! ready))))
             ;; a plain call
             (let [r (promise)]
               (client/request! c "math/add" {:a 2 :b 40} {:on-result #(deliver r %) :on-error #(deliver r %)})
               (is (= 42 (await! r))))
             ;; non-ASCII UTF-8 round-trip (regression guard for Windows code pages, decision 74a)
             (when check-utf8?
               (let [r (promise)]
                 (client/request! c "text/upper" {:text "cloview caf\u00e9 \u4e2d\u6587"}
                                  {:on-result #(deliver r %) :on-error #(deliver r %)})
                 (is (= "CLOVIEW CAF\u00c9 \u4e2d\u6587" (await! r)))))
             ;; backend error
             (let [r (promise)]
               (client/request! c "no/such" nil {:on-result #(deliver r %) :on-error #(deliver r %)})
               (is (= :method-not-found (:reason (await! r)))))
             ;; progress and stream notifications, then the result
             (let [r (promise) seen (atom [])]
               (client/request! c "demo/count" {:to 3 :delay_ms 10}
                                {:on-notify (fn [m ps] (swap! seen conj [m ps]))
                                 :on-result #(deliver r %) :on-error #(deliver r %)})
               (is (= {:counted 3} (await! r)))
               (is (= [1 2 3] (keep #(get-in % [1 :item]) @seen)))
               (is (= 3 (count (filter #(= "$/progress" (first %)) @seen)))))
             ;; cancellation of a long request
             (let [r (promise) first-progress (promise)]
               (client/request! c "demo/count" {:to 100 :delay_ms 50}
                                {:app-id :long :on-notify (fn [_ _] (deliver first-progress true))
                                 :on-result #(deliver r [:ok %]) :on-error #(deliver r (:reason %))})
               (await! first-progress)
               (is (true? (client/cancel! c :long)))
               (is (= :cancelled (await! r))))
             ;; orderly shutdown: the process exits by itself with 0
             (let [done (promise)]
               (client/stop! c #(deliver done true))
               (is (true? (await! done)))
               (is (= 0 (:exit (await! exited))))
               (is (= :stopped (client/status c)))
               (is (= [:starting :ready :stopping :stopped] @statuses)))))))))

(deftest java-reference-backend-over-stdio
  #?(:cljd (is true "no process transport on ClojureDart yet")
     :default
     (if-some [src (repo-file "modules/bridge/backends/java/Backend.java")]
       (exercise-reference-backend! [(java-command) src] {"JAVA_TOOL_OPTIONS" ""} "java-reference" false)
       (is true "modules/bridge/backends/java/Backend.java not found: skipped"))))

(deftest dart-reference-backend-over-stdio
  #?(:cljd (is true "no process transport on ClojureDart yet")
     :default
     (if-some [src (repo-file "modules/bridge/backends/dart/bin/backend.dart")]
       (if-some [cmd (dart-command src)]
         (exercise-reference-backend! cmd {} "dart-reference" true)
         (is true "dart not found on PATH: skipped"))
       (is true "modules/bridge/backends/dart/bin/backend.dart not found: skipped"))))

(deftest kill-terminates-grandchild
  #?(:cljd (is true "no process transport on ClojureDart yet")
     :default
     (let [win? (= "windows" (process/platform))
           cmd (if win?
                 ["powershell" "-NoProfile" "-NonInteractive" "-Command"
                  "$p = Start-Process -FilePath ping -ArgumentList '-n','60','127.0.0.1' -PassThru -WindowStyle Hidden; [Console]::Out.WriteLine($p.Id); [Console]::Out.Flush(); Wait-Process -Id $p.Id"]
                 ["sh" "-c" "sleep 60 </dev/null >/dev/null 2>&1 & echo $!; wait"])
           gpid-line (promise)
           exited (promise)
           t (try (process/spawn {:command cmd}
                                 {:on-line (fn [l]
                                             (let [s (str/trim l)]
                                               (when (re-matches #"\d+" s)
                                                 (deliver gpid-line s))))
                                  :on-exit (fn [info] (deliver exited info))})
                  (catch #?(:clj Throwable :cljr System.Exception) _ nil))]
       (if (nil? t)
         (is true "shell not found: skipped")
         (let [raw (deref gpid-line 15000 ::timeout)]
           (is (not= ::timeout raw))
           (when (not= ::timeout raw)
             (let [gpid (parse-pid raw)]
               (try
                 (is (true? (pid-alive? gpid)))
                 ((:kill! t))
                 (is (not= ::timeout (deref exited 15000 ::timeout)))
                 (loop [n 30]
                   (when (and (pos? n) (pid-alive? gpid))
                     (sleep-ms! 100)
                     (recur (dec n))))
                 (is (false? (pid-alive? gpid)))
                 (finally
                   (when (pid-alive? gpid)
                     (force-kill-pid! gpid))
                   ((:kill! t)))))))))))
