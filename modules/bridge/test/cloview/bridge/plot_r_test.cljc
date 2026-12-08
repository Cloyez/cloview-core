;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.bridge.plot-r-test
  "R-specific visualization bridge tests (`cloview.bridge.plot-r` + `backend.R`):
  `plot-r/manifest`, `:r/plot` & `:r/widget` convenience aliases, and live R subprocess
  tests across Tier 1 (`plot/render` + `coordmap`) and Tier 2 (`widget/list`,
  `widget/render` for `plotly_bars` and `girafe_bars` with injected `window.cloview`
  bridge script and shared `lib/` assets)."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [cloview.bridge :as bridge]
            [cloview.bridge.loopback :as loopback]
            [cloview.bridge.manifest :as manifest]
            [cloview.bridge.plot-r :as plot-r]
            [cloview.bridge.process :as process]
            [cloview.core.plot :as cplot]
            [cloview.core.store :as st]
            #?(:cljd ["dart:io" :as io])))

;; ---------------------------------------------------------------------------
;; Host helpers (files, directories, PATH, sleeping)

(defn- file-exists? [path]
  #?(:cljd (.existsSync (io/File (str path)))
     :clj (.isFile (java.io.File. ^String path))
     :cljr (System.IO.File/Exists path)))

(defn- dir-exists? [path]
  #?(:cljd (.existsSync (io/Directory (str path)))
     :clj (.isDirectory (java.io.File. ^String path))
     :cljr (System.IO.Directory/Exists path)))

(defn- parent [path]
  #?(:cljd (let [f (io/File (str path))
                 p (.-path (.-parent f))]
             (when (not= p (.-path f)) p))
     :clj (.getParent (java.io.File. ^String path))
     :cljr (some-> (System.IO.Directory/GetParent path) (.FullName))))

(defn- getenv [k]
  #?(:cljd (get io/Platform.environment k)
     :clj (System/getenv k)
     :cljr (System.Environment/GetEnvironmentVariable k)))

(defn- repo-file
  "`rel` in the repository above the working directory or a CLOJURE_LOAD_PATH entry."
  [rel]
  (let [cwd #?(:cljd (.-path io/Directory.current)
               :clj (System/getProperty "user.dir")
               :cljr System.Environment/CurrentDirectory)]
    (some (fn [start]
            (loop [dir start]
              (when dir
                (let [f (str dir "/" rel)]
                  (if (file-exists? f) f (let [p (parent dir)] (when (not= p dir) (recur p))))))))
          (into [cwd] (remove str/blank?) (str/split (or (getenv "CLOJURE_LOAD_PATH") "") #"[;:](?![\\/])")))))

(defn- slurp-abs [path]
  #?(:cljd (.readAsStringSync (io/File (str path)))
     :clj (slurp path :encoding "UTF-8")
     :cljr (System.IO.File/ReadAllText path System.Text.Encoding/UTF8)))

(defn- slurp* [rel]
  (slurp-abs (repo-file rel)))

(defn- rscript
  "Full path of Rscript on the PATH, or nil."
  []
  (let [win? (= "windows" (process/platform))
        names (if win? ["Rscript.exe"] ["Rscript"])]
    (some (fn [dir]
            (let [d (str/replace dir #"^\"|\"$" "")]
              (when-not (str/blank? d)
                (some (fn [n] (let [f (str d "/" n)] (when (file-exists? f) f))) names))))
          (remove str/blank? (str/split (or (getenv "PATH") (getenv "Path") "") (if win? #";" #":"))))))

(defn- temp-dir []
  #?(:cljd (.-path io/Directory.systemTemp)
     :clj (System/getProperty "java.io.tmpdir")
     :cljr (System.IO.Path/GetTempPath)))

#?(:cljd nil
   :default
   (do
     (defn- sleep! [ms]
       #?(:clj (Thread/sleep (long ms)) :cljr (System.Threading.Thread/Sleep (int ms))))

     (defn- wait-for [pred]
       (loop [n 0]
         (cond (pred) true
               (> n 1200) false          ; 60 s: cold R package loads
               :else (do (sleep! 50) (recur (inc n))))))))

#?(:cljd
   (defn- wait-for-cljd [pred]
     (loop [n 0]
       (cond (pred) true
             (> n 1200) false
             :else (do (await (Future/delayed (Duration .milliseconds 50)))
                       (recur (inc n)))))))

(defn- r-app-store []
  (let [store (st/create-store {:db {}})]
    (st/register-handlers!
     {:events-fx {:app/chart (fn [_ [_ w]]
                               {:r/plot {:id :trend
                                         :plot "weight_trend"
                                         :data {:date ["2026-10-01" "2026-10-08"] :kg [71.2 70.8]}
                                         :width w :height 300}})
                  :app/bars (fn [_ [_ w]]
                              {:r/plot {:id :bars
                                        :plot "category_bars"
                                        :data {:cat ["Q1" "Q2" "Q3" "Q4"]
                                               :val [120 210 220 180]}
                                        :width w :height 360}})
                  :app/broken (fn [_ _]
                                {:r/plot {:id :charts/bad :plot "broken" :format "svg"}})
                  :app/unknown-u (fn [_ _]
                                   {:r/plot {:id :u :plot "nope \u00fc\u4f53"}})
                  :app/hist (fn [_ _]
                              {:r/plot {:id :hist
                                        :plot "histogram"
                                        :data {:v [1 2 2 3]}
                                        :options {:label "Gewicht \u2014 \u00fcmlaut \u4f53\u91cd"}
                                        :width 300 :height 200 :scale 1}})
                  :app/plotly-widget (fn [_ _]
                                       {:r/widget {:id :plotly-bars
                                                   :widget "plotly_bars"
                                                   :data {:cat ["Q1" "Q2" "Q3" "Q4"]
                                                          :val [120 210 220 180]}
                                                   :width 640 :height 400}})
                  :app/girafe-widget (fn [_ _]
                                       {:r/widget {:id :girafe-bars
                                                   :widget "girafe_bars"
                                                   :data {:cat ["Q1" "Q2" "Q3" "Q4"]
                                                          :val [120 210 220 180]}
                                                   :width 640 :height 400}})
                  :app/unknown-widget (fn [_ _]
                                        {:r/widget {:id :bad-w :widget "no_such_widget"}})}})
    store))

(deftest plot-r-manifest-and-aliases
  (let [m-default (plot-r/manifest)
        m-custom (plot-r/manifest {:id :r-custom
                                   :rscript "/usr/bin/Rscript"
                                   :backend-script "/srv/r/backend.R"
                                   :plot-files ["/srv/r/my_plots.R"]
                                   :start "on-launch"})]
    (is (= "on-demand" (:start m-default)))
    (is (= {:id "r"
            :command ["/opt/app/R/bin/Rscript.exe" "--vanilla" "/opt/app/backend/r/backend.R"]
            :cwd "/opt/app/backend/r"
            :env {"CLOVIEW_R_OUT" "/tmp/x/cloview-r"}}
           (manifest/launch-spec m-default "windows" {:appDir "/opt/app" :tempDir "/tmp/x"})))
    (is (= ["Rscript" "--vanilla" "/opt/app/backend/r/backend.R"]
           (:command (manifest/launch-spec m-default "linux" {:appDir "/opt/app" :tempDir "/tmp/x"}))))
    (is (= {:id "r-custom"
            :command ["/usr/bin/Rscript" "--vanilla" "/srv/r/backend.R" "/srv/r/my_plots.R"]
            :cwd nil
            :env {"CLOVIEW_R_OUT" "/tmp/x/cloview-r"}}
           (manifest/launch-spec m-custom "windows" {:tempDir "/tmp/x"}))))
  (when (repo-file "modules/bridge/backends/r/backend-manifest.json")
    (let [shipped (manifest/parse (slurp* "modules/bridge/backends/r/backend-manifest.json"))]
      (is (= "on-demand" (:start shipped)))
      (is (= {:id "r"
              :command ["/opt/app/R/bin/Rscript.exe" "--vanilla" "/opt/app/backend/r/backend.R"]
              :cwd "/opt/app/backend/r"
              :env {"CLOVIEW_R_OUT" "/tmp/x/cloview-r"}}
             (manifest/launch-spec shipped "windows" {:appDir "/opt/app" :tempDir "/tmp/x"})))))
  (testing ":r/plot and :r/widget convenience aliases route to the configured R backend"
    (let [store (r-app-store)]
      (bridge/install! {:manifests [(plot-r/manifest {:rscript "Rscript"
                                                      :backend-script "backend.R"
                                                      :start "on-launch"})]
                        :vars {:tempDir "/tmp"}
                        :transport-fn (loopback/transport-fn
                                       (fn [{:keys [method params]} {:keys [respond!]}]
                                         (case method
                                           "plot/render"
                                           (respond! {:path "/tmp/p.png"
                                                      :width_px 1280 :height_px 600
                                                      :format "png" :ms 5})
                                           "widget/render"
                                           (respond! {:path "/tmp/w.html"
                                                      :widget (:widget params)
                                                      :width (:width params)
                                                      :height (:height params)
                                                      :format "html" :ms 8}))))
                        :dispatch! (fn [ev] (st/dispatch! store ev))})
      (plot-r/install! {:backend :r})
      (st/dispatch! store [:app/chart 640])
      (st/dispatch! store [:app/plotly-widget])
      (is (= :ready (:status (plot-r/plot-state (st/db store) :trend))))
      (is (= :ready (:status (plot-r/widget-state (st/db store) :plotly-bars))))
      (is (= "/tmp/w.html" (get-in (plot-r/widget-state (st/db store) :plotly-bars) [:widget :path])))
      (bridge/stop! :r))))

(deftest r-backend-over-stdio
  (let [r (rscript)
        script (repo-file "modules/bridge/backends/r/backend.R")]
    (if-not (and r script)
      (is true "Rscript or backend.R not found: skipped")
      #?(:cljd
         (let [store (r-app-store)
               state #(plot-r/plot-state (st/db store) %)]
           (st/register-handlers! {:events-db {:app/r-status (fn [db _] db)}})
           (bridge/install! {:manifests [(plot-r/manifest {:rscript r :backend-script script})]
                             :vars {:tempDir (temp-dir)}
                             :dispatch! (fn [ev] (st/dispatch! store ev))
                             :on-status [:app/r-status]})
           (plot-r/install! {:backend :r})
           (st/dispatch! store [:app/chart 640])
           (is (await (wait-for-cljd #(contains? #{:ready :failed} (:status (state :trend))))))
           (let [{:keys [status image error]} (state :trend)]
             (is (= :ready status) (str error))
             (is (= [1280 600 "png"] [(:width-px image) (:height-px image) (:format image)]))
             (is (file-exists? (:path image))))
           (bridge/stop! :r)
           (is (await (wait-for-cljd #(= :stopped (bridge/status :r))))))
         :default
         (let [store (r-app-store)
               state #(plot-r/plot-state (st/db store) %)
               wstate #(plot-r/widget-state (st/db store) %)]
           (st/register-handlers!
            {:events-fx {:app/raw (fn [_ [_ k method params]]
                                    {:backend/call {:backend :r
                                                    :method method
                                                    :params params
                                                    :on-success [:app/raw-done k]
                                                    :on-failure [:app/raw-done k]}})}
             :events-db {:app/r-status (fn [db [_ st-map]] (assoc db :r-status st-map))
                         :app/raw-done (fn [db [_ k v]] (assoc-in db [:raw k] v))}})
           (bridge/install! {:manifests [(plot-r/manifest {:rscript r :backend-script script})]
                             :vars {:tempDir (temp-dir)}
                             :dispatch! (fn [ev] (st/dispatch! store ev))
                             :on-status [:app/r-status]})
           (plot-r/install! {:backend :r})
           (st/dispatch! store [:app/chart 640])
           (is (wait-for #(contains? #{:ready :failed} (:status (state :trend)))))
           (testing "$/initialize advertises plot/* and widget/* methods and package flags"
             (let [info (bridge/backend-info :r)
                   methods (set (:methods info))
                   pkgs (:packages info)]
               (is (contains? methods "plot/render"))
               (is (contains? methods "plot/list"))
               (is (contains? methods "widget/render"))
               (is (contains? methods "widget/list"))
               (doseq [k [:ggplot2 :ragg :svglite :htmlwidgets :plotly :ggiraph]]
                 (is (boolean? (get pkgs k)) (str "missing boolean package flag " k)))))
           (let [{:keys [status image error]} (state :trend)
                 cm (:coordmap image)
                 panel (first (:panels cm))]
             (is (= :ready status) (str error))
             (is (= [1280 600 "png"] [(:width-px image) (:height-px image) (:format image)]))
             (is (file-exists? (:path image)))
             (is (str/includes? (str/replace (:path image) "\\" "/") "cloview-r") "written to CLOVIEW_R_OUT")
             (testing "date line+point plot exports date coordmap and deduplicated points"
               (is (= [640 300] [(:width cm) (:height cm)]))
               (is (= "date" (get-in panel [:axes :x :kind])))
               (is (seq (get-in panel [:axes :x :ticks])))
               (is (= 2 (count (:items panel))) "geom_line + geom_point vertices deduplicated")
               (is (= ["2026-10-01" "2026-10-08"] (mapv :label (:items panel))))
               (let [p0 (first (:items panel))
                     hit (cplot/pick-item cm (:px p0) (:py p0))]
                 (is (= "2026-10-01" (:x-label hit))))))
           (testing "discrete bar chart coordmap, bar hit-testing and X-range brushing"
             (st/dispatch! store [:app/bars 640])
             (is (wait-for #(contains? #{:ready :failed} (:status (state :bars)))))
             (is (= :ready (:status (state :bars))) (str (:error (state :bars))))
             (let [cm (get-in (state :bars) [:image :coordmap])
                   panel (first (:panels cm))
                   pb (:bbox panel)
                   items (:items panel)]
               (is (= [640 360] [(:width cm) (:height cm)]))
               (is (< 0.0 (:left pb) (:right pb) 640.0))
               (is (< 0.0 (:top pb) (:bottom pb) 360.0))
               (is (= "discrete" (get-in panel [:axes :x :kind])))
               (is (= ["Q1" "Q2" "Q3" "Q4"] (mapv :label (get-in panel [:axes :x :ticks]))))
               (is (= 4 (count items)))
               (let [[b1 b2 b3 b4] (mapv :bbox items)]
                 (is (< (:left pb) (:left b1) (:right b1)
                        (:left b2) (:right b2)
                        (:left b3) (:right b3)
                        (:left b4) (:right b4) (:right pb)))
                 (let [q2-cx (* 0.5 (+ (:left b2) (:right b2)))
                       q2-cy (* 0.5 (+ (:top b2) (:bottom b2)))
                       q3-cx (* 0.5 (+ (:left b3) (:right b3)))
                       hit (cplot/pick-item cm q2-cx q2-cy)
                       brushed (cplot/compute-brush cm [q2-cx q2-cy] [q3-cx q2-cy] :x)]
                   (is (= "Q2" (:x-label hit)))
                   (is (= 210 (:y hit)))
                   (is (= ["Q2" "Q3"] (:x-labels brushed)))
                   (is (= 430 (:y-sum brushed)))))))
           (testing "non-ASCII text, histogram coordmap and unknown plot errors"
             (st/dispatch! store [:app/hist])
             (is (wait-for #(contains? #{:ready :failed} (:status (state :hist)))))
             (is (= :ready (:status (state :hist))) (str (:error (state :hist))))
             (let [cm (get-in (state :hist) [:image :coordmap])
                   panel (first (:panels cm))]
               (is (= "continuous" (get-in panel [:axes :x :kind])))
               (is (= 3 (count (:items panel)))))
             (st/dispatch! store [:app/unknown-u])
             (is (wait-for #(contains? #{:ready :failed} (:status (state :u)))))
             (is (str/includes? (str (:error (state :u))) "nope \u00fc\u4f53"))
             (st/dispatch! store [:app/broken])
             (is (wait-for #(contains? #{:ready :failed} (:status (state :charts/bad)))))
             (is (= :failed (:status (state :charts/bad))))
             (is (str/includes? (str (:error (state :charts/bad))) "unknown plot 'broken'")))
           (testing "Tier 2 widget/list and widget/render for plotly_bars and girafe_bars"
             (st/dispatch! store [:app/raw :wlist "widget/list" {}])
             (is (wait-for #(some? (get-in (st/db store) [:raw :wlist]))))
             (is (= ["girafe_bars" "plotly_bars"] (get-in (st/db store) [:raw :wlist])))
             (let [pkgs (:packages (bridge/backend-info :r))]
               (when (and (:htmlwidgets pkgs) (:plotly pkgs))
                 (st/dispatch! store [:app/plotly-widget])
                 (is (wait-for #(contains? #{:ready :failed} (:status (wstate :plotly-bars)))))
                 (let [{:keys [status widget error]} (wstate :plotly-bars)]
                   (is (= :ready status) (str error))
                   (is (= ["plotly_bars" "html" 640 400]
                          [(:widget widget) (:format widget) (:width widget) (:height widget)]))
                   (is (file-exists? (:path widget)))
                   (is (dir-exists? (str (parent (:path widget)) "/lib"))
                       "shared lib/ asset directory created next to rendered widget HTML")
                   (let [html (slurp-abs (:path widget))]
                     (is (str/includes? html "id=\"cloview-widget-bridge\"")
                         "bidirectional cloview widget bridge script injected before </body>")
                     (is (str/includes? html "plotly_selected")))))
               (when (and (:htmlwidgets pkgs) (:ggiraph pkgs) (:ggplot2 pkgs))
                 (st/dispatch! store [:app/girafe-widget])
                 (is (wait-for #(contains? #{:ready :failed} (:status (wstate :girafe-bars)))))
                 (let [{:keys [status widget error]} (wstate :girafe-bars)]
                   (is (= :ready status) (str error))
                   (is (= ["girafe_bars" "html" 640 400]
                          [(:widget widget) (:format widget) (:width widget) (:height widget)]))
                   (is (file-exists? (:path widget)))
                   (is (dir-exists? (str (parent (:path widget)) "/lib")))
                   (let [html (slurp-abs (:path widget))]
                     (is (str/includes? html "id=\"cloview-widget-bridge\""))
                     (is (str/includes? html "girafe")))))
               (st/dispatch! store [:app/unknown-widget])
               (is (wait-for #(contains? #{:ready :failed} (:status (wstate :bad-w)))))
               (is (= :failed (:status (wstate :bad-w))))
               (is (str/includes? (str (:error (wstate :bad-w))) "unknown widget 'no_such_widget'"))))
           (testing "malformed params on plot/render and widget/render return -32602 without crashing"
             (doseq [[k method params] [[:p-array "plot/render" {:plot [1 2]}]
                                        [:p-width "plot/render" {:plot "histogram" :width "wide"}]
                                        [:w-num "widget/render" {:widget 42}]
                                        [:w-height "widget/render" {:widget "plotly_bars" :height -5}]
                                        [:w-scalar "widget/render" 9]]]
               (st/dispatch! store [:app/raw k method params])
               (is (wait-for #(some? (get-in (st/db store) [:raw k]))) (str k))
               (is (= -32602 (:code (get-in (st/db store) [:raw k])))
                   (str k " -> " (get-in (st/db store) [:raw k]))))
             (is (= :ready (bridge/status :r)) "worker remains ready"))
           (bridge/stop! :r)
           (is (wait-for #(= :stopped (bridge/status :r))))
           (testing "noisy plots/widgets file does not corrupt stdio protocol and non-htmlwidget returns -32050"
             (let [dir (temp-dir)
                   noisy (str dir "/noisy-plots.R")
                   r-src (str "cat(\"loading my plots\")\n"
                              "print(1:3)\n"
                              "plot_hello <- function(d, o) plot(1:3)\n"
                              "widget_not_a_widget <- function(d, o) list(not = 'a widget')\n")]
               #?(:cljd nil
                  :clj (spit noisy r-src)
                  :cljr (System.IO.File/WriteAllText noisy r-src))
               (bridge/install! {:manifests [(plot-r/manifest {:rscript r
                                                               :backend-script script
                                                               :plot-files [noisy]})]
                                 :vars {:tempDir dir}
                                 :dispatch! (fn [ev] (st/dispatch! store ev))
                                 :on-status [:app/r-status]})
               (st/dispatch! store [:app/raw :hello "plot/render" {:plot "hello" :width 320 :height 240}])
               (is (wait-for #(some? (get-in (st/db store) [:raw :hello]))))
               (is (= [320 240]
                      [(get-in (st/db store) [:raw :hello :width_px])
                       (get-in (st/db store) [:raw :hello :height_px])]))
               (when (get-in (bridge/backend-info :r) [:packages :htmlwidgets])
                 (st/dispatch! store [:app/raw :bad-ret "widget/render" {:widget "not_a_widget"}])
                 (is (wait-for #(some? (get-in (st/db store) [:raw :bad-ret]))))
                 (is (= -32050 (:code (get-in (st/db store) [:raw :bad-ret])))
                     (str (get-in (st/db store) [:raw :bad-ret]))))
               (bridge/stop! :r)
               (is (wait-for #(= :stopped (bridge/status :r)))))))))))
