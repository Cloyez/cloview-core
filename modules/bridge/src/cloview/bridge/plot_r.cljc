;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.bridge.plot-r
  "R-specific companion to `cloview.bridge.plot` for `modules/bridge/backends/r/backend.R`
  (docs/02.Reference/40.plots-webview-stream.md).

    (bridge/install! {:manifests [(plot-r/manifest)]
                      :vars {:appDir app-dir :tempDir tmp-dir}
                      :dispatch! #(st/dispatch! store %)})
    (plot-r/install!)                        ; configures :backend :r + :r/plot & :r/widget aliases

  Apps can dispatch either the universal `:plot/render` / `:widget/render` effects from
  `cloview.bridge.plot` or the R convenience aliases `:r/plot` / `:r/widget`."
  (:require [cloview.bridge.manifest :as manifest]
            [cloview.bridge.plot :as plot]
            [cloview.core.store :as st]))

(defonce ^:private r-cfg (atom {:backend :r}))

(defn manifest
  "Build and validate a `cloview-bridge/1` backend manifest map for `backend.R`.

  Options:
    :id                  backend id string or keyword (default `\"r\"`)
    :name                display name (default `\"R plots\"`)
    :rscript             Rscript command or path (default `\"Rscript\"`)
    :windows-rscript     Windows Rscript command/path (defaults to
                         `\"${appDir}/R/bin/Rscript.exe\"` when `:rscript` is not set)
    :backend-script      path to `backend.R` (default `\"${appDir}/backend/r/backend.R\"`)
    :plot-files          optional vector of R script paths passed to `backend.R`
    :cwd                 working directory (defaults to `\"${appDir}/backend/r\"` when
                         `:backend-script` is omitted, else nil)
    :out-dir             `CLOVIEW_R_OUT` folder (default `\"${tempDir}/cloview-r\"`)
    :env                 extra environment variables merged with `CLOVIEW_R_OUT`
    :start               `\"on-demand\"` (default) or `\"on-launch\"`
    :startup-timeout-ms  default `30000`
    :request-timeout-ms  default `120000`"
  ([] (manifest {}))
  ([{:keys [id name rscript windows-rscript backend-script plot-files cwd out-dir env
            start startup-timeout-ms request-timeout-ms]
     :as opts}]
   (let [bid (if (keyword? id) (clojure.core/name id) (str (or id "r")))
         script (str (or backend-script "${appDir}/backend/r/backend.R"))
         extra (mapv str (or plot-files []))
         default-cmd (into [(str (or rscript "Rscript")) "--vanilla" script] extra)
         win-exe (if (contains? opts :windows-rscript)
                   windows-rscript
                   (when (nil? rscript) "${appDir}/R/bin/Rscript.exe"))
         cmd (cond-> {:default default-cmd}
               win-exe (assoc :windows (into [(str win-exe) "--vanilla" script] extra)))
         eff-cwd (if (contains? opts :cwd)
                   cwd
                   (when (nil? backend-script) "${appDir}/backend/r"))]
     (manifest/normalize
      (cond-> {:manifest_version 1
               :id bid
               :name (str (or name "R plots"))
               :protocol "cloview-bridge/1"
               :command cmd
               :env (merge {"CLOVIEW_R_OUT" (str (or out-dir "${tempDir}/cloview-r"))} env)
               :start (str (or start "on-demand"))
               :startup_timeout_ms (or startup-timeout-ms 30000)
               :request_timeout_ms (or request-timeout-ms 120000)}
        eff-cwd (assoc :cwd (str eff-cwd)))))))

(defn install!
  "Install `cloview.bridge.plot` defaulting to `:backend :r` (or `(:backend opts)`) and
  register R convenience effect aliases `:r/plot` and `:r/widget`."
  ([] (install! {}))
  ([{:keys [backend]}]
   (let [b (or backend :r)]
     (swap! r-cfg assoc :backend b)
     (plot/install! {:backend b})
     (st/reg-fx :r/plot
                (fn [v {:keys [dispatch!]}]
                  (let [rb (:backend @r-cfg)]
                    (doseq [spec (if (map? v) [v] v)]
                      (dispatch! [:plot/start (merge {:backend rb} spec)])))))
     (st/reg-fx :r/widget
                (fn [v {:keys [dispatch!]}]
                  (let [rb (:backend @r-cfg)]
                    (doseq [spec (if (map? v) [v] v)]
                      (dispatch! [:widget/start (merge {:backend rb} spec)])))))
     :installed)))

(defn plot-state
  "The slot of plot `id` in `db` (`[:cloview/plots id]`), or nil."
  [db id]
  (plot/plot-state db id))

(defn widget-state
  "The slot of htmlwidget `id` in `db` (`[:cloview/widgets id]`), or nil."
  [db id]
  (plot/widget-state db id))

(defn request-fx
  "Effects for an R plot `spec` (routing to the configured R `:backend` unless overridden)."
  [db spec]
  (plot/request-fx db (merge {:backend (:backend @r-cfg)} spec)))

(defn widget-request-fx
  "Effects for an R htmlwidget `spec` (routing to the configured R `:backend` unless overridden)."
  [db spec]
  (plot/widget-request-fx db (merge {:backend (:backend @r-cfg)} spec)))

(defn plot-view
  "Static `:ui/image` view of R plot `id` (delegates to `cloview.bridge.plot/plot-view`)."
  ([db id] (plot/plot-view db id {}))
  ([db id opts] (plot/plot-view db id opts)))

(defn interactive-plot-view
  "Tier 1 native interactive overlay view of R plot `id` (delegates to
  `cloview.bridge.plot/interactive-plot-view`)."
  ([db id] (plot/interactive-plot-view db id {}))
  ([db id opts] (plot/interactive-plot-view db id opts)))

(defn widget-view
  "Tier 2 htmlwidget WebView island view of R widget `id` (delegates to
  `cloview.bridge.plot/widget-view`; supports `:fill-width?`, `:style`, `:bridge-data`,
  `:on-message`, `:on-load`, `:on-error`)."
  ([db id] (plot/widget-view db id {}))
  ([db id opts] (plot/widget-view db id opts)))
