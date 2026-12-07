;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.bridge.process
  "Child-process transport of the backend bridge: starts a backend from a launch spec
  (cloview.bridge.manifest/launch-spec) with pipes for stdin, stdout and stderr.

  Implemented for Clojure/JVM, ClojureCLR and ClojureDart (dart:io Process.start on
  desktop; throws ex-info {:reason :unsupported} on Android and iOS).

  Contract of `spawn`:
    - lines written with :send! go to the backend's stdin, UTF-8, each ending in \\n;
    - every stdout line (UTF-8, \\n or \\r\\n) is passed to :on-line, in order, from a
      reader thread; a line longer than :max-line-chars is skipped and reported to
      :on-too-large with its length;
    - stderr lines go to :on-stderr (they are always drained, so a chatty backend never
      blocks on a full pipe);
    - :on-exit gets {:exit code} once, after stdout ended and the process exited;
    - :close! closes stdin (the backend must treat EOF as \"exit now\": that is also
      what happens when the GUI process dies, so backends never outlive their GUI);
    - :kill! kills the process and its descendants."
  (:require [clojure.string :as str]
            [cloview.core.text :as text]
            #?@(:cljd [["dart:async" :as async]
                       ["dart:convert" :as dc]
                       ["dart:io" :as io]])))

(defn platform
  "This machine's platform key for manifest commands: windows, macos, linux, android, ios."
  []
  (let [os #?(:cljd io/Platform.operatingSystem
              :clj (System/getProperty "os.name")
              ;; Environment.OSVersion says "Unix" on both Linux and macOS
              :cljr (cond (System.OperatingSystem/IsWindows) "windows"
                          (System.OperatingSystem/IsMacOS) "macos"
                          (System.OperatingSystem/IsAndroid) "android"
                          (System.OperatingSystem/IsIOS) "ios"
                          :else "linux"))
        os (text/ascii-lower (str os))]
    (cond
      (str/includes? os "android") "android"
      (str/includes? os "ios") "ios"
      (str/includes? os "win") "windows"
      (or (str/includes? os "mac") (str/includes? os "darwin")) "macos"
      :else "linux")))

(def default-max-line-chars 16777216)

;; ---------------------------------------------------------------------------
;; JVM

#?(:cljd nil
   :clj
   (do
     (defn- read-lines!
       "Read `rdr` line by line until EOF, calling (on-line s); lines longer than `max`
       characters are skipped and reported with (on-too-large n)."
       [^java.io.Reader rdr max on-line on-too-large]
       (let [sb (StringBuilder.)
             push! (fn [skipping? n ch]
                     (cond
                       skipping? [true (inc n)]
                       (>= (.length sb) max) (do (.setLength sb 0) [true (inc n)])
                       :else (do (.append sb (char ch)) [false (inc n)])))]
         (loop [skipping? false n 0 cr? false]
           (let [c (.read rdr)]
             (cond
               (neg? c) (let [[skipping? _] (if cr? (push! skipping? n 13) [skipping? n])]
                          (when (and (pos? (.length sb)) (not skipping?)) (on-line (str sb))))
               (= c 10) (do (if skipping? (on-too-large n) (on-line (str sb)))
                            (.setLength sb 0)
                            (recur false 0 false))
               :else (let [[skipping? n] (if cr? (push! skipping? n 13) [skipping? n])]
                       (if (= c 13)
                         (recur skipping? n true)
                         (let [[skipping? n] (push! skipping? n c)]
                           (recur skipping? n false)))))))))

     (defn- daemon! [^String thread-name f]
       (doto (Thread. ^Runnable f thread-name) (.setDaemon true) (.start)))

     (defn spawn
       [{:keys [command cwd env]} {:keys [on-line on-stderr on-exit max-line-chars on-too-large]}]
       (let [pb (ProcessBuilder. ^java.util.List (vec command))
             _ (when cwd (.directory pb (java.io.File. ^String cwd)))
             _ (doseq [[k v] env] (.put (.environment pb) (str k) (str v)))
             ^Process proc (try (.start pb)
                                (catch java.io.IOException e
                                  (throw (ex-info (str "Cannot start backend: " (.getMessage e))
                                                  {:reason :spawn :command command} e))))
             utf8 java.nio.charset.StandardCharsets/UTF_8
             w (java.io.BufferedWriter. (java.io.OutputStreamWriter. (.getOutputStream proc) utf8))
             max (or max-line-chars default-max-line-chars)
             noop (fn [& _] nil)]
         (daemon! "cloview-bridge-stderr"
                  (fn []
                    (with-open [r (java.io.BufferedReader. (java.io.InputStreamReader. (.getErrorStream proc) utf8))]
                      (loop [] (when-some [l (try (.readLine r) (catch java.io.IOException _ nil))]
                                 ((or on-stderr noop) l)
                                 (recur))))))
         (daemon! "cloview-bridge-stdout"
                  (fn []
                    (try
                      (with-open [r (java.io.BufferedReader. (java.io.InputStreamReader. (.getInputStream proc) utf8))]
                        (read-lines! r max on-line (or on-too-large noop)))
                      (catch java.io.IOException _ nil))
                    (on-exit {:exit (.waitFor proc)})))
         {:send! (fn [^String line]
                   (locking w
                     (.write w line)
                     (.write w "\n")
                     (.flush w)))
          :close! (fn [] (try (locking w (.close w)) (catch java.io.IOException _ nil)))
          :kill! (fn []
                   (doseq [^java.lang.ProcessHandle h (iterator-seq (.iterator (.descendants (.toHandle proc))))]
                     (.destroyForcibly h))
                   (.destroyForcibly proc))
          :alive? (fn [] (.isAlive proc))
          :pid (.pid proc)}))))

;; ---------------------------------------------------------------------------
;; ClojureCLR

#?(:cljr
   (do
     (defn- read-lines!
       [^System.IO.TextReader rdr max on-line on-too-large]
       (let [sb (System.Text.StringBuilder.)
             push! (fn [skipping? n ch]
                     (cond
                       skipping? [true (inc n)]
                       (>= (.Length sb) max) (do (.set_Length sb 0) [true (inc n)])
                       :else (do (.Append sb (char ch)) [false (inc n)])))]
         (loop [skipping? false n 0 cr? false]
           (let [c (.Read rdr)]
             (cond
               (neg? c) (let [[skipping? _] (if cr? (push! skipping? n 13) [skipping? n])]
                          (when (and (pos? (.Length sb)) (not skipping?)) (on-line (.ToString sb))))
               (= c 10) (do (if skipping? (on-too-large n) (on-line (.ToString sb)))
                            (.set_Length sb 0)
                            (recur false 0 false))
               :else (let [[skipping? n] (if cr? (push! skipping? n 13) [skipping? n])]
                       (if (= c 13)
                         (recur skipping? n true)
                         (let [[skipping? n] (push! skipping? n c)]
                           (recur skipping? n false)))))))))

     (defn- background! [f]
       (doto (System.Threading.Thread. (gen-delegate System.Threading.ThreadStart [] (f)))
         (.set_IsBackground true)
         (.Start)))

     (defn spawn
       [{:keys [command cwd env]} {:keys [on-line on-stderr on-exit max-line-chars on-too-large]}]
       (let [utf8 (System.Text.UTF8Encoding. false)
             psi (System.Diagnostics.ProcessStartInfo. (str (first command)))
             _ (doseq [a (rest command)] (.Add (.ArgumentList psi) (str a)))
             _ (doto psi
                 (.set_UseShellExecute false)
                 (.set_CreateNoWindow true)
                 (.set_RedirectStandardInput true)
                 (.set_RedirectStandardOutput true)
                 (.set_RedirectStandardError true)
                 (.set_StandardInputEncoding utf8)
                 (.set_StandardOutputEncoding utf8)
                 (.set_StandardErrorEncoding utf8))
             _ (when cwd (.set_WorkingDirectory psi cwd))
             _ (doseq [[k v] env]
                 (let [e (.Environment psi)]
                   (.Remove e (str k))
                   (.Add e (str k) (str v))))
             proc (try (System.Diagnostics.Process/Start psi)
                       (catch System.Exception e
                         (throw (ex-info (str "Cannot start backend: " (.Message e))
                                         {:reason :spawn :command command}))))
             w (.StandardInput proc)
             lock (Object.)
             max (or max-line-chars default-max-line-chars)
             noop (fn [& _] nil)]
         (background! (fn []
                        (try
                          (loop [] (when-some [l (.ReadLine (.StandardError proc))]
                                     ((or on-stderr noop) l)
                                     (recur)))
                          (catch System.Exception _ nil))))
         (background! (fn []
                        (try (read-lines! (.StandardOutput proc) max on-line (or on-too-large noop))
                             (catch System.Exception _ nil))
                        (.WaitForExit proc)
                        (on-exit {:exit (.ExitCode proc)})))
         {:send! (fn [line]
                   (locking lock
                     (.Write w (str line "\n"))
                     (.Flush w)))
          :close! (fn [] (try (locking lock (.Close w)) (catch System.Exception _ nil)))
          :kill! (fn [] (try (.Kill proc true) (catch System.Exception _ nil)))
          :alive? (fn [] (not (.HasExited proc)))
          :pid (.Id proc)}))))

;; ---------------------------------------------------------------------------
;; ClojureDart (desktop: dart:io Process.start; mobile: :unsupported)

#?(:cljd
   (do
     (defn- write-line-cljd! [^io/Process proc line]
       (try
         (let [^io/IOSink sink (.-stdin proc)]
           (.add sink (.encode dc/utf8 (str line "\n"))))
         (catch Object _ nil)))

     (defn- kill-tree-cljd! [^io/Process proc]
       (let [pid (str (.-pid proc))
             kill-self! (fn []
                          (try (.kill proc io/ProcessSignal.sigkill)
                               (catch Object _ nil)))]
         (if (= "windows" (platform))
           (-> (io/Process.run "taskkill" ["/F" "/T" "/PID" pid])
               (.then (fn [_] (kill-self!) nil))
               (.catchError (fn [_] (kill-self!) nil)))
           (-> (io/Process.run "pkill" ["-KILL" "-P" pid])
               (.then (fn [_] (kill-self!) nil))
               (.catchError (fn [_] (kill-self!) nil))))))

     (defn- drain-stdout-cljd!
       [^io/Process proc max-chars on-line on-too-large ^async/Completer done]
       (let [sb (StringBuffer)
             skipping (volatile! false)
             n (volatile! 0)
             cr (volatile! false)
             push! (fn [^int code]
                     (cond
                       @skipping (vswap! n inc)
                       (>= (.-length sb) max-chars)
                       (do (.clear sb)
                           (vreset! skipping true)
                           (vswap! n inc))
                       :else
                       (do (.writeCharCode sb code)
                           (vswap! n inc))))
             ^Stream stream (.transform (.-stdout proc) (.-decoder dc/utf8))]
         (.listen stream
                  (fn [^String chunk]
                    (let [len (.-length chunk)]
                      (loop [i 0]
                        (when (< i len)
                          (let [code (.codeUnitAt chunk i)]
                            (if (= code 10)
                              (do (vreset! cr false)
                                  (if @skipping
                                    (on-too-large @n)
                                    (on-line (.toString sb)))
                                  (.clear sb)
                                  (vreset! skipping false)
                                  (vreset! n 0))
                              (do (when @cr
                                    (vreset! cr false)
                                    (push! 13))
                                  (if (= code 13)
                                    (vreset! cr true)
                                    (push! code)))))
                          (recur (inc i)))))
                    nil)
                  .onError (fn [_] nil)
                  .onDone (fn []
                            (when @cr
                              (vreset! cr false)
                              (push! 13))
                            (when (and (pos? (.-length sb)) (not @skipping))
                              (on-line (.toString sb)))
                            (when-not (.-isCompleted done)
                              (.complete done nil))
                            nil)
                  .cancelOnError false)))

     (defn spawn
       [{:keys [command cwd env]} {:keys [on-line on-stderr on-exit max-line-chars on-too-large]}]
       (let [plat (platform)]
         (when (contains? #{"android" "ios"} plat)
           (throw (ex-info (str "cloview.bridge.process/spawn is not supported on " plat)
                           {:reason :unsupported :command command})))
         (when-not (seq command)
           (throw (ex-info "Cannot start backend: empty command"
                           {:reason :spawn :command command})))
         (let [st (atom {:proc nil :queue [] :close? false :kill? false
                         :stdin-closed? false :done? false})
               max-chars (int (or max-line-chars default-max-line-chars))
               noop (fn [& _] nil)
               finish! (fn [info]
                         (let [[old _] (swap-vals! st assoc :done? true)]
                           (when-not (:done? old)
                             (on-exit info))))
               close-stdin! (fn [^io/Process proc]
                              (let [[old _] (swap-vals! st assoc :stdin-closed? true)]
                                (when-not (:stdin-closed? old)
                                  (try
                                    (let [^io/IOSink sink (.-stdin proc)]
                                      (.catchError (.close sink) (fn [_] nil)))
                                    (catch Object _ nil)))))
               exe (str (first command))
               args (mapv str (rest command))
               env-map (when (seq env)
                         (into {} (map (fn [[k v]] [(str k) (str v)])) env))]
           (-> (io/Process.start exe args
                                 .workingDirectory (when (some? cwd) (str cwd))
                                 .environment env-map
                                 .includeParentEnvironment true)
               (.then (fn [^io/Process proc]
                        (let [^io/IOSink sink (.-stdin proc)
                              ^async/Completer stdout-done (async/Completer)
                              ^Stream err-dec (.transform (.-stderr proc) (.-decoder dc/utf8))
                              ^Stream err-lines (.transform err-dec (dc/LineSplitter))]
                          (.catchError (.-done sink) (fn [_] nil))
                          (.listen err-lines
                                   (fn [^String l] ((or on-stderr noop) l) nil)
                                   .onError (fn [_] nil)
                                   .cancelOnError false)
                          (drain-stdout-cljd! proc max-chars on-line (or on-too-large noop) stdout-done)
                          (-> (.-future stdout-done)
                              (.then (fn [_] (.-exitCode proc)))
                              (.then (fn [code] (finish! {:exit code}) nil))
                              (.catchError (fn [_] (finish! {:exit -1}) nil)))
                          (let [[old _] (swap-vals! st #(assoc % :proc proc :queue []))]
                            (if (:kill? old)
                              (kill-tree-cljd! proc)
                              (do (doseq [line (:queue old)]
                                    (write-line-cljd! proc line))
                                  (when (:close? old)
                                    (close-stdin! proc))))))
                        nil))
               (.catchError (fn [e]
                              (swap! st assoc :queue [])
                              (finish! {:reason :spawn
                                        :error (str "Cannot start backend: " e)
                                        :command command})
                              nil)))
           {:send! (fn [line]
                     (let [s (str line)
                           [old _] (swap-vals! st
                                               (fn [cur]
                                                 (if (or (:proc cur) (:done? cur) (:close? cur) (:kill? cur))
                                                   cur
                                                   (update cur :queue conj s))))]
                       (when (and (not (:done? old)) (not (:close? old)) (not (:kill? old)))
                         (when-some [^io/Process p (:proc old)]
                           (write-line-cljd! p s)))))
            :close! (fn []
                      (let [[old _] (swap-vals! st assoc :close? true)]
                        (when-some [^io/Process p (:proc old)]
                          (close-stdin! p))))
            :kill! (fn []
                     (let [[old _] (swap-vals! st assoc :kill? true)]
                       (when-some [^io/Process p (:proc old)]
                         (kill-tree-cljd! p))))
            :alive? (fn [] (not (:done? @st)))
            :pid nil})))))
