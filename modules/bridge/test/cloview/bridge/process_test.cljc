;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.bridge.process-test
  "Real child processes started through cloview.bridge.process and driven by the client,
  on Clojure/JVM, ClojureCLR and ClojureDart (desktop): the Java and Dart reference
  backends (modules/bridge/backends/{java,dart}), tree termination (:kill! reaching a
  grandchild), oversize stdout line skipping, and non-restarting spawn failures. Each
  backend test skips with a passing marker when its runtime or source cannot be found."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [cloview.bridge :as bridge]
            [cloview.bridge.client :as client]
            [cloview.bridge.process :as process]
            [cloview.bridge.protocol :as p]
            [cloview.core.store :as st]
            [cloview.fx.timer :as timer]
            #?@(:cljd [["dart:async" :as async]
                       ["dart:io" :as io]])))

(defn- file-exists? [path]
  #?(:cljd (.existsSync (io/File (str path)))
     :clj (.isFile (java.io.File. ^String path))
     :cljr (System.IO.File/Exists path)))

(defn- parent [path]
  #?(:cljd (let [f (io/File (str path))
                 p (.-path (.-parent f))]
             (when (not= p (.-path f)) p))
     :clj (.getParent (java.io.File. ^String path))
     :cljr (some-> (System.IO.Directory/GetParent path) (.FullName))))

(defn- env-var [k]
  #?(:cljd (get io/Platform.environment k)
     :clj (System/getenv k)
     :cljr (System.Environment/GetEnvironmentVariable k)))

(defn- start-dirs []
  (let [cwd #?(:cljd (.-path io/Directory.current)
               :clj (System/getProperty "user.dir")
               :cljr System.Environment/CurrentDirectory)
        load-path (or (env-var "CLOJURE_LOAD_PATH") "")]
    (into [cwd] (remove str/blank?) (str/split load-path #"[;:](?![\\/])"))))

(defn- repo-file
  "Locate `rel` (e.g. \"modules/bridge/backends/java/Backend.java\") in the repository
  at or above a start dir."
  [rel]
  (some (fn [start]
          (loop [dir start]
            (when dir
              (let [f (str dir "/" rel)]
                (if (file-exists? f) f (let [p (parent dir)] (when (not= p dir) (recur p))))))))
        (start-dirs)))

(defn- on-path? [win-names posix-names]
  (let [win? (= "windows" (process/platform))
        raw (or (env-var "PATH") (env-var "Path") "")
        sep (if win? #";" #":")
        names (if win? win-names posix-names)]
    (boolean
      (some (fn [dir]
              (let [d (str/replace dir #"^\"|\"$" "")]
                (when-not (str/blank? d)
                  (some #(file-exists? (str d "/" %)) names))))
            (str/split raw sep)))))

(defn- java-command []
  #?(:cljd (when (on-path? ["java.exe"] ["java"]) "java")
     :clj (let [home (System/getProperty "java.home")
                exe (java.io.File. (str home "/bin/java.exe"))]
            (if (.isFile exe) (str exe) (str home "/bin/java")))
     :cljr (when (on-path? ["java.exe"] ["java"]) "java")))

(defn- dart-command [src]
  (when (on-path? ["dart.exe" "dart.bat" "dart.cmd"] ["dart"])
    (if (= "windows" (process/platform))
      ["cmd" "/c" "dart" src]
      ["dart" src])))

(defn- grandchild-command []
  (if (= "windows" (process/platform))
    ["powershell" "-NoProfile" "-NonInteractive" "-Command"
     "$p = Start-Process -FilePath ping -ArgumentList '-n','60','127.0.0.1' -PassThru -WindowStyle Hidden; [Console]::Out.WriteLine($p.Id); [Console]::Out.Flush(); Wait-Process -Id $p.Id"]
    ["sh" "-c" "sleep 60 </dev/null >/dev/null 2>&1 & echo $!; wait"]))

(defn- oversize-command []
  (if (= "windows" (process/platform))
    ["powershell" "-NoProfile" "-NonInteractive" "-Command"
     "[Console]::Out.WriteLine(('x' * 50)); [Console]::Out.WriteLine('ok')"]
    ["sh" "-c" "printf '%050d\\nok\\n' 0"]))

;; ---------------------------------------------------------------------------
;; JVM & CLR helpers (blocking promises)

#?(:cljd nil
   :default
   (do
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
             (let [r (promise)]
               (client/request! c "math/add" {:a 2 :b 40} {:on-result #(deliver r %) :on-error #(deliver r %)})
               (is (= 42 (await! r))))
             (when check-utf8?
               (let [r (promise)]
                 (client/request! c "text/upper" {:text "cloview caf\u00e9 \u4e2d\u6587"}
                                  {:on-result #(deliver r %) :on-error #(deliver r %)})
                 (is (= "CLOVIEW CAF\u00c9 \u4e2d\u6587" (await! r)))))
             (let [r (promise)]
               (client/request! c "no/such" nil {:on-result #(deliver r %) :on-error #(deliver r %)})
               (is (= :method-not-found (:reason (await! r)))))
             (let [r (promise) seen (atom [])]
               (client/request! c "demo/count" {:to 3 :delay_ms 10}
                                {:on-notify (fn [m ps] (swap! seen conj [m ps]))
                                 :on-result #(deliver r %) :on-error #(deliver r %)})
               (is (= {:counted 3} (await! r)))
               (is (= [1 2 3] (keep #(get-in % [1 :item]) @seen)))
               (is (= 3 (count (filter #(= "$/progress" (first %)) @seen)))))
             (let [r (promise) first-progress (promise)]
               (client/request! c "demo/count" {:to 100 :delay_ms 50}
                                {:app-id :long :on-notify (fn [_ _] (deliver first-progress true))
                                 :on-result #(deliver r [:ok %]) :on-error #(deliver r (:reason %))})
               (await! first-progress)
               (is (true? (client/cancel! c :long)))
               (is (= :cancelled (await! r))))
             (let [done (promise)]
               (client/stop! c #(deliver done true))
               (is (true? (await! done)))
               (is (= 0 (:exit (await! exited))))
               (is (= :stopped (client/status c)))
               (is (= [:starting :ready :stopping :stopped] @statuses)))))))))

;; ---------------------------------------------------------------------------
;; ClojureDart helpers (async Completers + Futures)

#?(:cljd
   (do
     (defn- ^async/Completer box [] (async/Completer))

     (defn- put! [^async/Completer b v]
       (when-not (.-isCompleted b) (.complete b v)))

     (defn- ^Future take-fut [^async/Completer b ms]
       (.timeout (.-future b) (Duration .milliseconds (int ms)) .onTimeout (fn [] ::timeout)))

     (defn- delay-fut [ms]
       (Future/delayed (Duration .milliseconds (int ms))))

     (defn- pid-alive-cljd! [pid-str]
       (if (= "windows" (process/platform))
         (let [^io/ProcessResult r (await (io/Process.run "tasklist" ["/FI" (str "PID eq " pid-str) "/NH" "/FO" "CSV"]))]
           (str/includes? (str (.-stdout r)) (str "\"" pid-str "\"")))
         (let [^io/ProcessResult r (await (io/Process.run "kill" ["-0" (str pid-str)]))]
           (zero? (.-exitCode r)))))

     (defn- force-kill-pid-cljd! [pid-str]
       (if (= "windows" (process/platform))
         (await (io/Process.run "taskkill" ["/F" "/T" "/PID" (str pid-str)]))
         (await (io/Process.run "kill" ["-9" (str pid-str)]))))

     (defn- exercise-reference-backend-cljd!
       [command env expected-name check-utf8?]
       (let [ready (box) exited (box)
             statuses (atom [])
             c-atom (atom nil)
             t (process/spawn {:command command :env env}
                              {:on-line (fn [l] (client/receive! @c-atom l))
                               :on-exit (fn [info]
                                          (client/closed! @c-atom info)
                                          (put! ready info)
                                          (put! exited info))})
             c (client/create t {:schedule! timer/schedule! :startup-timeout-ms 60000
                                 :on-status (fn [s info]
                                              (swap! statuses conj s)
                                              (when (= s :ready) (put! ready info)))})]
         (reset! c-atom c)
         ;; start! sends $/initialize synchronously BEFORE Process.start resolves (tests write queueing)
         (client/start! c {:name "process-test-cljd"})
         (let [info (await (take-fut ready 30000))]
           (is (= expected-name (:name info)))
           (let [r (box)]
             (client/request! c "math/add" {:a 2 :b 40} {:on-result #(put! r %) :on-error #(put! r %)})
             (is (= 42 (await (take-fut r 30000)))))
           (when check-utf8?
             (let [r (box)]
               (client/request! c "text/upper" {:text "cloview caf\u00e9 \u4e2d\u6587"}
                                {:on-result #(put! r %) :on-error #(put! r %)})
               (is (= "CLOVIEW CAF\u00c9 \u4e2d\u6587" (await (take-fut r 30000))))))
           (let [r (box)]
             (client/request! c "no/such" nil {:on-result #(put! r %) :on-error #(put! r %)})
             (is (= :method-not-found (:reason (await (take-fut r 30000))))))
           (let [r (box) seen (atom [])]
             (client/request! c "demo/count" {:to 3 :delay_ms 10}
                              {:on-notify (fn [m ps] (swap! seen conj [m ps]))
                               :on-result #(put! r %) :on-error #(put! r %)})
             (is (= {:counted 3} (await (take-fut r 30000))))
             (is (= [1 2 3] (keep #(get-in % [1 :item]) @seen)))
             (is (= 3 (count (filter #(= "$/progress" (first %)) @seen)))))
           (let [r (box) first-progress (box)]
             (client/request! c "demo/count" {:to 100 :delay_ms 50}
                              {:app-id :long :on-notify (fn [_ _] (put! first-progress true))
                               :on-result #(put! r [:ok %]) :on-error #(put! r (:reason %))})
             (await (take-fut first-progress 30000))
             (is (true? (client/cancel! c :long)))
             (is (= :cancelled (await (take-fut r 30000)))))
           (let [done (box)]
             (client/stop! c #(put! done true))
             (is (true? (await (take-fut done 30000))))
             (is (= 0 (:exit (await (take-fut exited 30000)))))
             (is (= :stopped (client/status c)))
             (is (= [:starting :ready :stopping :stopped] @statuses))))))))

;; ---------------------------------------------------------------------------
;; Tests (all three desktop hosts)

(deftest java-reference-backend-over-stdio
  (if-some [src (repo-file "modules/bridge/backends/java/Backend.java")]
    (if-some [java (java-command)]
      #?(:cljd (await (exercise-reference-backend-cljd! [java src] {"JAVA_TOOL_OPTIONS" ""} "java-reference" false))
         :default (exercise-reference-backend! [java src] {"JAVA_TOOL_OPTIONS" ""} "java-reference" false))
      (is true "java not found on PATH: skipped"))
    (is true "modules/bridge/backends/java/Backend.java not found: skipped")))

(deftest dart-reference-backend-over-stdio
  (if-some [src (repo-file "modules/bridge/backends/dart/bin/backend.dart")]
    (if-some [cmd (dart-command src)]
      #?(:cljd (await (exercise-reference-backend-cljd! cmd {} "dart-reference" true))
         :default (exercise-reference-backend! cmd {} "dart-reference" true))
      (is true "dart not found on PATH: skipped"))
    (is true "modules/bridge/backends/dart/bin/backend.dart not found: skipped")))

(deftest kill-terminates-grandchild
  #?(:cljd
     (let [gpid-line (box)
           exited (box)
           t (process/spawn {:command (grandchild-command)}
                            {:on-line (fn [l]
                                        (let [s (str/trim l)]
                                          (when (re-matches #"\d+" s)
                                            (put! gpid-line s))))
                             :on-exit (fn [info]
                                        (put! gpid-line ::exited)
                                        (put! exited info))})
           raw (await (take-fut gpid-line 15000))]
       (is (and (string? raw) (some? (re-matches #"\d+" raw))))
       (when (and (string? raw) (some? (re-matches #"\d+" raw)))
         (try
           (is (true? (await (pid-alive-cljd! raw))))
           ((:kill! t))
           (is (not= ::timeout (await (take-fut exited 15000))))
           (loop [n 30]
             (when (and (pos? n) (await (pid-alive-cljd! raw)))
               (await (delay-fut 100))
               (recur (dec n))))
           (is (false? (await (pid-alive-cljd! raw))))
           (finally
             (when (await (pid-alive-cljd! raw))
               (await (force-kill-pid-cljd! raw)))
             ((:kill! t))))))
     :default
     (let [gpid-line (promise)
           exited (promise)
           t (try (process/spawn {:command (grandchild-command)}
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

(deftest oversize-stdout-line-is-skipped
  #?(:cljd
     (let [lines (atom [])
           skipped (atom [])
           exited (box)]
       (process/spawn {:command (oversize-command)}
                      {:max-line-chars 20
                       :on-line #(swap! lines conj %)
                       :on-too-large #(swap! skipped conj %)
                       :on-exit #(put! exited %)})
       (is (= {:exit 0} (await (take-fut exited 15000))))
       (is (= [50] @skipped))
       (is (= ["ok"] @lines)))
     :default
     (let [lines (atom [])
           skipped (atom [])
           exited (promise)]
       (process/spawn {:command (oversize-command)}
                      {:max-line-chars 20
                       :on-line #(swap! lines conj %)
                       :on-too-large #(swap! skipped conj %)
                       :on-exit #(deliver exited %)})
       (is (= {:exit 0} (await! exited)))
       (is (= [50] @skipped))
       (is (= ["ok"] @lines)))))

(deftest missing-program-fails-without-restarting
  (let [store (st/create-store {:db {:statuses [] :failed nil}})
        manifest {:manifest_version 1 :id "missing" :protocol p/protocol-version
                  :command {:default ["cloview-no-such-binary-9f8e7d"]}
                  :start "on-launch"
                  :restart {:policy "on-crash" :max_restarts 3 :window_ms 60000}}]
    (st/register-handlers!
     {:events-db {:m/status (fn [db [_ _id s _info]] (update db :statuses conj s))
                  :m/failed (fn [db [_ f]] (assoc db :failed f))}
      :events-fx {:m/call (fn [_ _] {:backend/call {:backend :missing :method "x" :on-failure [:m/failed]}})}})
    #?(:cljd
       (let [crashed (box)]
         (st/register-handlers!
          {:events-db {:m/status (fn [db [_ _id s _info]]
                                   (when (= s :crashed) (put! crashed true))
                                   (update db :statuses conj s))
                       :m/failed (fn [db [_ f]] (assoc db :failed f))}
           :events-fx {:m/call (fn [_ _] {:backend/call {:backend :missing :method "x" :on-failure [:m/failed]}})}})
         (bridge/install! {:manifests [manifest]
                           :dispatch! #(st/dispatch! store %)
                           :on-status [:m/status]})
         (is (true? (await (take-fut crashed 10000))))
         ;; wait past the 500 ms first-restart backoff to verify no restart was scheduled
         (await (delay-fut 700))
         (is (not-any? #{:restarting} (:statuses (st/db store))))
         (st/dispatch! store [:m/call])
         (is (= :not-running (get-in (st/db store) [:failed :reason])))
         (is (str/includes? (str (get-in (st/db store) [:failed :error])) "could not start:"))
         (bridge/stop! :missing))
       :default
       (do
         (bridge/install! {:manifests [manifest]
                           :dispatch! #(st/dispatch! store %)
                           :on-status [:m/status]})
         (sleep-ms! 700)
         (is (= :crashed (bridge/status :missing)))
         (is (not-any? #{:restarting} (:statuses (st/db store))))
         (st/dispatch! store [:m/call])
         (is (= :not-running (get-in (st/db store) [:failed :reason])))
         (is (str/includes? (str (get-in (st/db store) [:failed :error])) "could not start:"))
         (bridge/stop! :missing)))))
