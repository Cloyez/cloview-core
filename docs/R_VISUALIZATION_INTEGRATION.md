# R visualization in cloview views

Status: **implemented and tested (Approach A2 + Stage 3 Tier 1 native interactive overlay + Tier 2 `htmlwidgets` WebView islands, decisions 111–112).**

- `cloview.bridge.plot` provides the language-agnostic Mode B visualization client for any
  decoupled worker (Scicloj, R, Python, Julia, C#, Java, etc.) speaking `"plot/render"` and
  `"widget/render"` over `cloview-bridge/1`: `:plot/render` (`[:cloview/plots id]`),
  `:widget/render` (`[:cloview/widgets id]`), `plot-view` (static `:ui/image`),
  `interactive-plot-view` (Tier 1 60–120 fps native desktop overlay via
  `:ui/interactive-plot`), and `widget-view` (Tier 2 HTML/JS widget island via
  `:ui/webview` + unified bidirectional `window.cloview` JS bridge).
- `cloview.bridge.plot-r` is the R-specific companion module wrapping `cloview.bridge.plot`
  for `modules/bridge/backends/r/backend.R`: `plot-r/manifest` builds a validated
  `cloview-bridge/1` `Rscript --vanilla` manifest map, and `plot-r/install!` configures
  `:backend :r` together with `:r/plot` and `:r/widget` convenience effect aliases.
- `cloview.core.plot` provides the 100% pure `.cljc` coordinate transform, hit-testing,
  Howard Hinnant ISO date formatting, adaptive fixed-point axis formatting, range-brushing
  and persisted `:selection` reconstruction engine (`cloview.javafx.plot-canvas` and
  `cloview.wpf.plot-canvas` render `:ui/interactive-plot` on JavaFX and WPF with zero
  browser engine and zero coupling to `modules/bridge`).
- `cloview.javafx.webview` (`javafx.scene.web.WebView`) and `cloview.wpf.webview`
  (`Microsoft.Web.WebView2` `1.0.2903.40`, loaded lazily via reflection with a graceful
  `Border > TextBlock` + `:on-error` fallback for older `.csproj` hosts without `WebView2`)
  render `:ui/webview` with an identical `window.cloview` bidirectional JS contract.
- `modules/bridge/backends/r/backend.R` is the R worker: `"plot/render"` exports rendered
  PNG/SVG files together with logical-pixel `coordmap` metadata, while `"widget/render"` and
  `"widget/list"` serialize interactive CRAN `htmlwidgets` (`plotly`, `ggiraph`, etc.) via
  `htmlwidgets::saveWidget(..., selfcontained = FALSE, libdir = "lib")` (requiring no
  `pandoc`) and inject `<script id="cloview-widget-bridge">` to forward widget selection and
  click events to Clojure and handle inbound `:bridge-data` commands.
- `plot_test.cljc` covers the language-agnostic `:plot/render` and `:widget/render` effects,
  single-in-flight coalescing, error handling, `plot-view`, `interactive-plot-view` and
  `widget-view` across JVM, ClojureCLR and ClojureDart; `plot_r_test.cljc` verifies
  `plot-r/manifest`, `:r/plot` / `:r/widget` aliases, and the **real** `backend.R` through
  cloview's launcher across Tier 1 (`plot_category_bars`, `plot_weight_trend`,
  `plot_histogram`, `plot_hello`) and Tier 2 (`widget_plotly_bars`, `widget_girafe_bars`).
- Passed on Linux with R 4.3.3 (Ubuntu 24.04 packages: jsonlite 1.8.8, ggplot2 3.4.4,
  ragg 1.2.7, svglite 2.1.3) and on Windows with R 4.6.1 (GitHub `windows-2025` runner)
  and local R 4.6.2 (`jsonlite` 2.0.0, `ggplot2` 4.0.5, `ragg` 1.5.2, `svglite` 2.2.2,
  `htmlwidgets`, `plotly`, `ggiraph`) on both Clojure/JVM and ClojureCLR.
- Not yet run: macOS, and a bundled portable R.
- Facts were checked on 2026-10-25. The current R release is 4.6.1 (2026-06-24); 4.6.2 is
  due 2026-10-29 ([r-project.org](https://www.r-project.org/)).

## 1. The question

Some cloview apps (statistics tools, lab utilities, quant calculators) want R's plotting:
ggplot2, patchwork and the CRAN ecosystem, inside a native window. The plot must:

- appear in an ordinary view;
- stay crisp on HiDPI screens;
- update when the data or the window size changes;
- never freeze the UI;
- ship with the app, without assuming the user installed R.

## 2. Options

| | A1: Rscript per plot | **A2: long-lived R worker (bridge backend)** | B1: embed libR in-process | B2: Rserve | B3: webR (WebAssembly) |
|---|---|---|---|---|---|
| How | spawn `Rscript plot.R` for each figure | one `Rscript backend.R` speaking the cloview bridge protocol on stdio | RInside (C++), rJava/JRI (JVM), R.NET (.NET) | R as a TCP server, client libraries | R compiled to Wasm, in a JS engine |
| Startup per plot | full R start plus package loads, every time (§7) | once per session; then a request per plot | once | once per connection | once; a large download or bundle |
| Per-plot cost (§7) | ~0.5–0.7 s with ggplot2 | ~0.1–0.2 s | lowest | low | slower than native R |
| UI isolation | a crash ends one plot | a crash ends the worker; the launcher restarts it | **a crash or a hang takes the app down**; "Embedded R is designed to be run in the main thread" ([R-exts §8.1.5](https://cran.r-project.org/doc/manuals/r-release/R-exts.html)) | separate process | separate engine |
| Host coverage | any host that starts processes | the same; reuses the bridge's lifecycle, timeouts, restarts, logs | a binding per host: JRI is JVM only; R.NET 1.9.0 is MIT, last updated Oct 2020, and its page says "on Linux only 3.5.y is supported" ([NuGet](https://www.nuget.org/packages/R.NET/), read 2026-10-25); no Dart FFI binding found | Java client (LGPL); the .NET client was last updated 2015; no Dart client. On Windows: "no concurrent connections", no sessions ([Rserve on Windows](https://rforge.net/Rserve/rserve-win.html)) | needs a Wasm-capable JS engine. JavaFX WebView is built with WebAssembly off ([OptionsJava.cmake](https://github.com/openjdk/jfx/blob/master/modules/javafx.web/src/main/native/Source/cmake/OptionsJava.cmake)); `webview_flutter` has no Windows/Linux ([pub.dev](https://pub.dev/packages/webview_flutter)); in practice a Node.js sidecar |
| Licence boundary (§6) | separate program | separate program | one program with GPL R ("linked together in a shared address space") | separate program; Rserve is GPL-2 | webR binaries are GPL-3 |
| Effort in cloview | small | **small: a backend script plus ~150 lines of `.cljc`** | large, per host | medium; a client per host | large |

Also rejected:

- **Compiling R code to a native library.** It is not possible for ggplot2 pipelines:
  ggplot2 and patchwork are pure R, and R's compiler produces byte code for R's own VM
  ([compiler](https://stat.ethz.ch/R-manual/R-devel/library/compiler/html/compile.html)).
- **Alternative R runtimes.** FastR is in maintenance mode
  ([GraalVM docs](https://docs.oracle.com/en/graalvm/jdk/23/docs/reference-manual/r)) and
  Renjin's last stable release was in 2019.
- **Standalone Rmath.** It covers distribution functions and the RNG only: no graphics
  ([R-admin §9](https://cran.r-project.org/doc/manuals/r-release/R-admin.html)).

## 3. Recommendation: A2, R as a bridge backend

R becomes one more Mode B backend (docs/POLYGLOT_BACKEND_ARCHITECTURE.md): a long-lived
`Rscript --vanilla backend.R` that reads JSON-RPC lines from stdin and answers on
stdout. Every hard part already exists in `modules/bridge`:

- start on demand;
- the `$/initialize` handshake, with a startup timeout;
- request timeouts;
- crash detection with restart backoff;
- `$/shutdown` and EOF on exit, so the worker never outlives the GUI;
- stderr forwarded to the app's log.

This choice has three effects:

- **The UI thread never touches R.** A plot is an asynchronous effect whose result is a
  file path.
- **Startup is paid once.** R plus ggplot2 starts in ~0.6 s; later plots take ~0.1–0.2 s
  (§7).
- **The process boundary is the licence boundary** that the FSF FAQ describes for
  "pipes, sockets and command-line arguments" (§6).

Approach A1 (a fresh `Rscript` per plot) is the fallback for apps that plot rarely: the
same `backend.R` can serve one request and exit. B1 is worth revisiting only for an app
that needs R in a hot loop and runs on one host.

## 4. The contract

### In the app (`cloview.bridge.plot` + `cloview.bridge.plot-r`)

`cloview.bridge.plot` is language-agnostic (any Mode B backend in Scicloj, R, Python, Julia,
etc. can serve `"plot/render"` and `"widget/render"`). For R apps, `cloview.bridge.plot-r`
adds `plot-r/manifest` and the `:r/plot` / `:r/widget` convenience effect aliases:

```clojure
(require '[cloview.bridge :as bridge]
         '[cloview.bridge.plot :as plot]
         '[cloview.bridge.plot-r :as plot-r])

(bridge/install! {:manifests [(plot-r/manifest)]
                  :vars {:appDir app-dir :tempDir (System/getProperty "java.io.tmpdir")}
                  :dispatch! #(st/dispatch! store %)})
(plot-r/install!)                                  ; configures :backend :r + :r/plot & :r/widget

;; Tier 1 event handler (:plot/render or R alias :r/plot)
(fn [{:keys [db]} _]
  {:r/plot {:id :weight-trend
            :plot "weight_trend"                   ; R function plot_weight_trend
            :data {:date (mapv :date (:entries db)) ; columns
                   :kg (mapv :kg (:entries db))}
            :options {:colour "#3367D6"}
            :width 640 :height 360                 ; logical px
            :scale 2}})                            ; 1280x720 px PNG (the default scale)

;; Tier 2 htmlwidget event handler (:widget/render or R alias :r/widget)
(fn [{:keys [db]} _]
  {:r/widget {:id :sales-plotly
              :widget "plotly_bars"                ; R function widget_plotly_bars
              :data {:cat ["Q1" "Q2" "Q3" "Q4"]
                     :val [120 210 220 180]}
              :options {:dragmode "select"}
              :width 640 :height 400}})

;; static view (any host)
(plot/plot-view db :weight-trend {})

;; Tier 1 native interactive overlay (60-120 fps Canvas on JavaFX & WPF; :ui/image fallback on :cljd)
(plot/interactive-plot-view db :weight-trend
                            {:brush :x                     ; :x (default), :y, :xy, or :none
                             :selection (:trend-brush db)  ; persisted brush / {:x-labels [...]} / {:x-range [...]}
                             :design :fluent
                             :on-brush [:trend/brushed]    ; brush map on release, nil on clear
                             :on-click [:trend/clicked]})  ; {:panel :x :y :x-label :y-label :item}

;; Tier 2 htmlwidget WebView island (JavaFX WebView & WPF WebView2; text note fallback on :cljd)
(plot/widget-view db :sales-plotly
                  {:bridge-data (:widget-cmd db)           ; e.g. {:clear_selection true}
                   :on-message [:sales/widget-event]})     ; (:on-select alias also accepted)
```

| Key (`:plot/render` / `:r/plot`) | Default | Meaning |
|---|---|---|
| `:id` | required | keyword; the plot's slot under `[:cloview/plots id]` |
| `:plot` | required | name of a worker plot function (`plot_<name>` in R) |
| `:data` | `{}` | columns, `{name [values…]}`; JSON `null` becomes `NA` |
| `:options` | `{}` | passed to the plot function as a list/map |
| `:width` `:height` | 640 × 400 | logical pixels: the size the view shows |
| `:scale` | 2 | device pixel ratio of the rendered PNG |
| `:format` | `"png"` | or `"svg"` |
| `:backend` | configured default | optional per-request backend id override |
| `:timeout-ms` | manifest's `request_timeout_ms` | per request |

| Key (`:widget/render` / `:r/widget`) | Default | Meaning |
|---|---|---|
| `:id` | required | keyword; the widget's slot under `[:cloview/widgets id]` |
| `:widget` | required | name of a worker widget function (`widget_<name>` in R) |
| `:data` | `{}` | columns, `{name [values…]}` |
| `:options` | `{}` | passed to the widget function as a list/map |
| `:width` `:height` | 640 × 400 | logical pixels of the `:ui/webview` island |
| `:background` | `"white"` | HTML page background colour |
| `:backend` | configured default | optional per-request backend id override |
| `:timeout-ms` | manifest's `request_timeout_ms` | per request |

Slot state (`[:cloview/plots id]` and `[:cloview/widgets id]`):

```clojure
;; [:cloview/plots id]
{:status :rendering|:ready|:failed
 :seq n
 :spec spec
 :pending spec
 :image {:path :width :height :width-px :height-px :format :ms :coordmap}
 :error "..."}

;; [:cloview/widgets id]
{:status :rendering|:ready|:failed
 :seq n
 :spec spec
 :pending spec
 :widget {:path :widget :width :height :format :ms}
 :error "..."}
```

**One request per slot is in flight at a time.** A `:plot/render` or `:widget/render` for a
slot that is still rendering replaces the waiting `:pending` request, which is sent when the
current render ends.

- **Coalescing.** A resize that asks for twenty sizes renders at most two; the test
  suite asserts this for both plot and widget slots. It matters more than cancellation: R
  handles requests one by one, so a cancelled request that has already been read would still
  be drawn.
- **No flicker.** The previous image or HTML widget stays mounted, with a small
  "Updating the plot..." / "Updating the widget..." note, until the new one arrives.

Once a plot has an image, `plot-view` returns a `:ui/column` that holds a canonical
`:ui/image` (`:src {:file path}`, `:fit :contain`, at the logical size) and, while a
newer image renders or after a failed update, a one-line note. Before the first image
it returns a one-line `:ui/text`. Default test ids are `plot-<id>` / `plot-<id>-note` for
plots and `widget-<id>` / `widget-<id>-note` for widgets (overridable via `:test-id`). Use
`request-fx` or `widget-request-fx` to return the effects directly from a handler.

### Tier 1 native interactive overlay (`interactive-plot-view`, `:ui/interactive-plot`, `cloview.core.plot`)

For interactive desktop exploration without bundling a browser engine (decision 111),
`interactive-plot-view` emits `:ui/interactive-plot` (`cloview.core.tree/desktop-tags`)
with `:src {:file (:path image)}` and `:coordmap (:coordmap image)`:

- **R `coordmap` extraction (`backend.R`):** for `ggplot` figures, `backend.R` builds the
  plot with `ggplot2::ggplot_build` and `ggplot2::ggplot_gtable`, draws on the 96-dpi-basis
  device, and queries `grid::deviceLoc` on each `^panel(\.|-|$)` viewport to obtain exact
  logical-pixel panel bounds (`0..width` left-to-right, `0..height` top-to-bottom), paired
  with `panel_params` data `:domain`, axis `:kind` (`"discrete"`, `"date"`, `"datetime"`,
  `"continuous"`), major `:ticks`, and up to 400 interactive `:items` (`"bar"` hit boxes
  from `geom_col` / `geom_bar` / `geom_histogram` / `geom_rect`, and deduplicated
  `"point"` vertices from `geom_point` / `geom_line`). Base-R plots fall back to
  `graphics::par("usr")` and `graphics::par("plt")`; exotic grobs or multi-plot patchworks
  degrade cleanly inside `tryCatch` to `coordmap = NULL`.
- **Pure `.cljc` coordinate & brush engine (`cloview.core.plot`):** 100% host-free and
  `:cljd`-clean (`find-panel`, `data->px`, `px->data`, `format-axis-value` with Howard
  Hinnant civil-from-days ISO dates and integer-arithmetic fixed-point numbers, `pick-item`,
  `hover-info`, `compute-brush` for `:x` / `:y` / `:xy` modes, and `selection->brush` to
  keep persisted selections aligned across resizes).
- **60–120 fps JavaFX & WPF Canvas overlays (`cloview.javafx.plot-canvas`,
  `cloview.wpf.plot-canvas`):** hover crosshairs, live X/Y axis readout pills, hovered
  bar/point highlights and snapped tooltip cards repaint 100% locally on the overlay
  `Canvas` with zero store traffic when `:on-hover` is omitted. Dragging draws a live
  accent range overlay, highlights matched bars/points, renders non-overlapping dynamic
  axis range badges plus a floating summary pill (for example
  `"Q2 .. Q3 (2 bars, sum 430)"`), and dispatches `:on-brush` on release (or `nil` when
  cleared via double-click, secondary-click, `Escape`, or clicking empty space).

### Tier 2 `htmlwidgets` & WebView islands (`widget-view`, `:ui/webview`, `window.cloview`)

When an application wants full interactive CRAN `htmlwidgets` (`plotly` box/lasso zoom and
multi-trace hover, `ggiraph` interactive SVG geometries, `echarts4r`, `dygraphs`, `DT`,
`leaflet`, or Scicloj / Python Vega-Lite & Plotly bundles; decision 112), `widget-view`
mounts `:ui/webview` (`cloview.core.tree/desktop-tags`):

- **Dual-host `:ui/webview` implementation:**
  - **JavaFX (`cloview.javafx.cljfx`, `cloview.javafx.webview`):** `cljfx.clj` stays 100%
    pure data (unit-tested without JavaFX on the classpath), emitting `:cloview/webview`.
    `webview.clj` wraps `javafx.scene.web.WebView` in a `StackPane`, retains a strong
    reference to the `CloViewJsBridge` instance on both the `StackPane` and `WebView`
    properties maps (preventing JVM GC from collecting OpenJFX WebKit's weak JNI
    `JSObject.setMember` reference), guards `:on-load`, `:on-error` and `:on-message` with
    the active `:load-token` across `:src` transitions, enforces strict
    `:init-script` -> `:bridge-data` -> `:on-load` ordering on `Worker$State/SUCCEEDED`
    (routing `:init-script` exceptions to `:on-error`), and injects a pre-`SUCCEEDED` queue
    shim for inline `{:html ...}` scripts so synchronous `window.cloview.postMessage(...)`
    calls during HTML parsing are queued and flushed on `Worker$State/SUCCEEDED`. (Note on
    OpenJFX WebKit vs WebView2 pre-init timing: `inject-queue-shim` covers `{:html ...}` and
    Cloview's `"widget/render"` HTML files embed their own bridge script, whereas custom
    external `{:file ...}` or `{:url ...}` pages on JavaFX should invoke `window.cloview`
    after `DOMContentLoaded` / `load` or on the `cloview:host-data` event.)
  - **WPF (`cloview.wpf.webview`, `CloViewHost.csproj`):** embeds
    `Microsoft.Web.WebView2` (`1.0.2903.40`) inside `Border > Grid`, isolating its
    `UserDataFolder` per application (`cloview.wpf.webview/resolve-user-data-dir`:
    `CLOVIEW_WEBVIEW2_USER_DATA_DIR` override, else
    `%TEMP%/cloview-webview2/<app-slug>-<hash8>` with automatic one-shot per-PID `-p<pid>`
    fallback retry if `CoreWebView2Environment.CreateAsync` encounters a directory/options
    lock), and registering the `window.cloview` bootstrap via
    `CoreWebView2.AddScriptToExecuteOnDocumentCreatedAsync` before initial navigation.
    `NavigationStarting` / `NavigationCompleted` correlate each navigation by `NavigationId`
    and suppress superseded `OperationCanceled` aborts during rapid `:src` switches,
    `:on-message` is guarded by `:load-token`, and `:init-script` runs inside an `(0,eval)`
    result envelope over `ExecuteScriptAsync` before `:page-loaded?` unlocks `:bridge-data`
    delivery and `:on-load` (routing JS syntax or runtime errors to `:on-error`).
    `cloview.wpf.hostops` resolves `cloview.wpf.webview` lazily and `webview.cljr` reflects
    over `Microsoft.Web.WebView2.*` dynamically with `try/catch` + async fault handling so
    existing consumer `.csproj` hosts generated without `Microsoft.Web.WebView2` (or
    machines without the Evergreen runtime) compile, load, and degrade gracefully to a
    fallback `Border > TextBlock` + `:on-error` event.
- **Unified bidirectional `window.cloview` JS contract (identical on JavaFX and WPF):**
  - **JS -> Clojure:** `window.cloview.postMessage(payload)` serializes any JSON value,
    crosses the native host bridge, decodes via `cloview.fx.codec/read-json`
    (`{:keywordize? true}`), and dispatches `:on-message` on the UI thread.
  - **Clojure -> JS:** setting or updating `:bridge-data` delivers Clojure data via
    `cloview.fx.codec/write-json` to `window.cloview.hostData`, invokes all listeners
    registered with `window.cloview.onHostData(fn)` (immediately replaying the latest
    `hostData` to late subscribers), calls `window.cloview._onHostData` if defined, and
    dispatches `CustomEvent('cloview:host-data', {detail: data})`.
- **R `"widget/render"` without `pandoc` (`backend.R` + `plots.R`):**
  - `backend.R` loads every `widget_<name>` function alongside `plot_<name>`, calls
    `htmlwidgets::saveWidget(w, file = path, selfcontained = FALSE, libdir = "lib")` inside
    `CLOVIEW_R_OUT` (writing shared JS/CSS dependencies once into `CLOVIEW_R_OUT/lib/` so
    `pandoc` is never required and `WebView2`'s 2 MB `NavigateToString` limit is bypassed via
    file URI navigation), and injects `<script id="cloview-widget-bridge">` before `</body>`.
  - Out of the box, the injected bridge hooks **Plotly** (`plotly_selected`, `plotly_click`,
    `plotly_deselect`, plus inbound `{clear_selection: true}` via `Plotly.restyle`) and
    **ggiraph** (`.girafe` SVG `[data-id]` click/lasso selection, enabling standalone
    selection when `only_shiny` was left at `ggiraph`'s Shiny-only default, plus inbound
    `{selected: [...]}` / `{clear_selection: true}` class syncing).

### Tier 1 vs Tier 2 comparison

| Dimension | Tier 1: `interactive-plot-view` (`:ui/interactive-plot`) | Tier 2: `widget-view` (`:ui/webview`) |
|---|---|---|
| Rendering pipeline | R `ragg`/`svglite` PNG/SVG + JSON `coordmap` + native JavaFX/WPF `Canvas` overlay | R `htmlwidgets::saveWidget(..., selfcontained = FALSE)` + desktop WebView (`WebKit` / `WebView2`) |
| Hover & brush latency | 60–120 fps native `Canvas` repaint (zero browser engine, zero store traffic on hover) | Browser DOM / SVG / WebGL frame loop inside WebView |
| Host runtime footprint | Zero browser process or WebView memory | Loads JavaFX `javafx.web` or Edge `msedgewebview2.exe` child processes when mounted |
| Supported R packages | `ggplot2` (`geom_col`, `geom_bar`, `geom_histogram`, `geom_line`, `geom_point`, facets) & base R | `plotly`, `ggiraph`, `echarts4r`, `dygraphs`, `leaflet`, `DT`, and custom HTML/JS bundles |
| External tools required | R + `jsonlite` (`ggplot2`/`ragg` recommended) | R + `jsonlite` + `htmlwidgets` + target widget package (**no `pandoc` required**) |
| Clojure <-> chart link | `:selection`, `:on-brush`, `:on-click`, `:on-hover` | `:bridge-data` (`window.cloview.onHostData`) <-> `:on-message` (`window.cloview.postMessage`) |
| Best fit | Fast linked brushing, crosshairs, dynamic axis readouts, low-memory native dashboards | Multi-trace WebGL/SVG zoom, rich widget toolbars, interactive tables/maps, existing `htmlwidgets` |

### In R (`backend.R` + your `plots.R`)

```r
plot_weight_trend <- function(data, options) {      # data: a data.frame of the columns
  data$date <- as.Date(data$date)
  ggplot2::ggplot(data, ggplot2::aes(date, kg)) + ggplot2::geom_line()   # returned ggplots are printed
}

widget_plotly_bars <- function(data, options) {     # returns an htmlwidget
  plotly::plot_ly(data, x = ~cat, y = ~val, customdata = ~cat, type = "bar")
}
```

`Rscript --vanilla backend.R [plots.R …]` loads every `plot_*` and `widget_*` function from
the files it is given (default: `plots.R` next to it).

| Method | Params → result |
|---|---|
| `$/initialize` | → `{protocol, name: "cloview-r", version, methods: ["plot/render", "plot/list", "widget/render", "widget/list"], r: R.version.string, packages: {ggplot2, ragg, svglite, htmlwidgets, plotly, ggiraph}}` |
| `plot/render` | `{plot, data, options, width, height, scale, format, tag}` → `{path, width_px, height_px, format, ms, coordmap}`, or error -32602 (unknown plot, with the list of plots) or -32050 (the R error message) |
| `plot/list` | → sorted plot names |
| `widget/render` | `{widget, data, options, width, height, background, tag}` → `{path, widget, format: "html", width, height, ms}`, or error -32602 (unknown widget, with the list of widgets), -32051 (`htmlwidgets` missing), or -32050 (R error / non-`htmlwidget` return value) |
| `widget/list` | → sorted widget names |
| `$/ping`, `$/shutdown` | standard |

How the worker behaves:

- **Exact pixels.** PNG uses `ragg::agg_png(width = w·s, height = h·s, units = "px",
  res = 96·s)`, which gives exact pixel sizes with text sized as on a 96-dpi screen
  ([agg_png](https://ragg.r-lib.org/reference/agg_png.html)). Verified: a 640 × 360
  request at scale 2 yields a 1280 × 720 PNG. Without ragg it falls back to
  `grDevices::png(type = "cairo")`.
- **SVG** uses svglite, or falls back to `grDevices::svg`.
- **Clean stdout.** Console output produced while a plot is drawn is captured and
  written to stderr, and warnings go to stderr, so stdout carries only protocol lines.
- **Output files** go to `$CLOVIEW_R_OUT` (the manifest sets `${tempDir}/cloview-r`). Each
  file name is new, so image widgets never show a cached old image, and the worker
  keeps the last two files per plot.

## 5. Shipping R with an app

| OS | Route | Size | Notes |
|---|---|---|---|
| Windows | CRAN installer with `/CURRENTUSER /VERYSILENT /DIR=…`, or a portable R folder | installer ~80 MB; installs "up to 175MB" ([rw-FAQ](https://cran.r-project.org/bin/windows/base/rw-FAQ.html)); [portable-r](https://github.com/portable-r/portable-r-windows) zip ≈104 MB | "A basic R installation is relocatable", so an `R/` folder inside the app works (the manifest's Windows command points there) |
| macOS | bundle `R.framework`; the CRAN .pkg hardcodes `/Library/Frameworks` paths that must be rewritten (`@rpath`), then re-signed and notarized | [portable-r macOS](https://github.com/portable-r/portable-r-macos) 83–86 MB, signed and notarized | jamovi puts `R.framework` inside its app bundle ([Makefile](https://github.com/jamovi/jamovi/blob/main/engine/Makefile)); JASP patches the .pkg ([guide](https://github.com/jasp-stats/jasp-desktop/blob/master/Docs/development/jasp-build-guide-macos.md)) |
| Linux | Posit [r-builds](https://github.com/rstudio/r-builds) portable tarballs (manylinux, glibc ≥ 2.34; experimental), conda-pack, or the distribution's R as a declared dependency | — | jamovi on Flathub is 436 MiB ([Flathub](https://flathub.org/apps/org.jamovi.jamovi)) |

- **Packages.** ggplot2, patchwork, ragg, svglite and jsonlite pull in 24 non-base
  packages, about 45 MB of Windows binaries for R 4.6. Budget **~220 MB** installed for
  R plus a plotting stack, the same order as an empty Electron app (about 385 MB on
  Windows in the benchmark the README cites). R suits apps whose users want R's
  statistics, not decoration charts. For simple charts use `:ui/native` canvases
  or the host's chart widgets.
- **Bring-your-own R.** Pointing the manifest at the user's `Rscript` is fine for
  technical audiences. Report missing packages from `$/initialize`'s `packages` map in
  the UI.
- **Pin the versions.** Use a CRAN snapshot date (as jamovi does with R 4.5.0) so plots
  look the same on every machine.

## 6. Licensing

| Component | Licence |
|---|---|
| R | GPL-2 \| GPL-3; headers for third-party front ends are not LGPL ([COPYRIGHTS](https://svn.r-project.org/R/trunk/doc/COPYRIGHTS)) |
| ggplot2 4.0.3, patchwork 1.3.2, ragg 1.5.2, jsonlite 2.0.0, htmlwidgets, plotly | MIT |
| **svglite 2.2.2**, **ggiraph** | **GPL-2 \| GPL-3** (`svglite`), **GPL-3** (`ggiraph`) |
| Rserve | GPL-2 (with an OpenSSL exception) |
| webR | GPL-3 |

- **R Core's view.** The R FAQ §2.11 says the GPL "only restricts distribution of R or
  of other programs containing code from R"
  ([R FAQ](https://cran.r-project.org/doc/FAQ/R-FAQ.html)).
- **The FSF's view.** The FSF treats "pipes, sockets and command-line arguments" as
  communication between separate programs, and modules "linked together in a shared
  address space" as one program. Nonfree and GPL programs may be shipped together when
  they "communicate at arms length"
  ([GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html#MereAggregation)).
- **What A2 means for your app.** It keeps R in its own process behind a line protocol,
  so your app is a separate program. You still distribute R itself, so ship its licence
  text and offer its source as the GPL requires.
- **Get a lawyer.** The subprocess-versus-linking line is the FSF's interpretation; no
  court has ruled on it, and R Core has no statement about it specifically. Get a legal
  review before a commercial release.

## 7. Performance (measured 2026-10-25, 2-vCPU Xeon @ 2.1 GHz, Linux, R 4.3.3)

| Step | Time |
|---|---|
| `Rscript --vanilla -e 'q()'` | 133–144 ms |
| `Rscript … library(ggplot2); library(ragg)` | 506–569 ms |
| spawn → `$/initialize` answered (loads ggplot2, ragg, svglite) | 625 ms |
| `plot/render`, 300-point line, 1280 × 720 PNG, round trip | 115–192 ms (first render the slowest) |
| same as SVG | 97 ms |

The only published comparison found is from 2014: Rscript ≈144 ms per launch versus
littler ≈26 ms ([Eddelbuettel](https://dirk.eddelbuettel.com/blog/2014/09/02)). That
agrees with the first row. Approach A1 would pay ~0.5–0.7 s for every plot, while A2 pays
it once.

## 8. Verification

- **`cloview.core.plot-test`, portable** (JVM, ClojureCLR): affine `data->px` / `px->data`
  inverses, discrete/date/datetime/continuous axis formatting without host float formatting,
  bar and point hit-testing, `:x` / `:y` / `:xy` range brushing with clamping and summary
  pills, and `selection->brush` reconstruction from `:x-labels`, `:x-range`, `:y-range` and
  ISO date strings.
- **`cloview.bridge.plot-test`, portable** (JVM, ClojureCLR, ClojureDart):
  - language-agnostic `:plot/render` and `:widget/render` effects and slot state under
    `[:cloview/plots id]` and `[:cloview/widgets id]`;
  - single-in-flight coalescing on both plot and widget slots (700/800/900 requested while
    700 renders executes 700 and 900, never 800, keeping the previous image/coordmap or HTML
    widget mounted during updates);
  - `plot-view`, `interactive-plot-view`, and `widget-view` (`:on-message` / `:on-select`,
    `:bridge-data`, `:init-script`, `:on-load`, `:on-error`), with zero structural problems;
  - error transitions and invalid spec rejection.
- **`cloview.bridge.plot-r-test`, portable + real R** (needs `Rscript` on `PATH` for the
  live subprocess assertions; skipped otherwise):
  - validates `plot-r/manifest`, the shipped `backend-manifest.json`, and `:r/plot` /
    `:r/widget` convenience aliases;
  - starts the repository's `backend.R` on demand through the bridge launcher and verifies
    `$/initialize` methods (`plot/render`, `plot/list`, `widget/render`, `widget/list`) and
    package flags (`ggplot2`, `ragg`, `svglite`, `htmlwidgets`, `plotly`, `ggiraph`);
  - verifies Tier 1 rendered PNG dimensions and real `coordmap` geometry across discrete bar
    charts (`plot_category_bars`), date line+point charts (`plot_weight_trend`), continuous
    histograms (`plot_histogram`), and base-R plots (`plot_hello`);
  - verifies Tier 2 `"widget/list"` and `"widget/render"` for both `"plotly_bars"` and
    `"girafe_bars"` (asserting the `.html` bundle and shared `lib/` directory exist on disk
    and `<script id="cloview-widget-bridge">` is injected), plus `-32602` / `-32050` error
    handling and orderly shutdown. Passed on Windows with R 4.6.2 on both JVM and ClojureCLR.
- **Off-screen JavaFX and WPF smokes (`bb smoke:javafx`, `bb smoke:wpf`):** mount both
  `:ui/interactive-plot` (verifying crosshair cursor, zero-store-traffic local Canvas hover
  tooltips and axis pills, bar click events, `:x`-range brushing with dynamic axis badges
  and summary pills, persisted `:selection` updates, and brush clearing) and `:ui/webview`
  (verifying live `:on-load`, JS `window.cloview.postMessage` -> Clojure `:on-message`
  delivery, Clojure `:bridge-data` -> JS `window.cloview.onHostData` -> JS `postMessage`
  round-trip acknowledgement, rapid `:src` A -> B switching without bogus `:on-error` or
  stale messages, strict `:init-script` -> `:bridge-data` -> `:on-load` ordering,
  `:init-script` error -> `:on-error` reporting, app-scoped WebView2 `resolve-user-data-dir`
  isolation on WPF, missing-file `:on-error` reporting, and clean disposal on unmount).
- **Encoding finding.** The first version opened stdin with `encoding = "UTF-8"`. In a
  non-UTF-8 locale (LANG unset, as a GUI app on macOS or a minimal container may start
  the worker), R converted each line to the native encoding. It stopped at the first
  non-ASCII character, and the worker then saw end of input and exited.
  The fix makes the worker independent of the locale:
  - it reads bytes marked as UTF-8 (`readLines(…, encoding = "UTF-8")` on an unconverted
    connection);
  - it writes with `useBytes = TRUE`;
  - it switches `LC_CTYPE` to a UTF-8 locale when one exists.
- **Robustness findings (pre-packaging review).** A `plot/render` whose `plot` was an
  array, an object or a number made the worker exit without answering, and a plots file
  that printed while loading corrupted the `$/initialize` reply, so the worker never
  became ready. Now parameters are checked (-32602), an unexpected R error inside a
  request is answered (-32603) instead of ending the worker, and output while plots load
  goes to stderr. The real-R test covers both: five malformed calls come back as -32602
  with the worker still `:ready`, and a plots file that prints at load time still serves
  its plot.
- **Raw-pipe run of `backend.R`.** It answered initialize, list, PNG, SVG, unknown plot,
  R error, parse error, `$/cancel` (ignored), ping and shutdown, then exited 0. R's
  warnings stayed on stderr and no stray `Rplots.pdf` was created.

## 9. Stage 3

1. Run the real-R test on macOS, and with a bundled portable R (the manifest's Windows
   command). Windows with an installed R 4.6.1 and ggplot2 4.0.3 passed on 2026-10-26.
2. Add a `bb` task that assembles a portable R plus a CRAN snapshot into
   `backend/r/R` for a target.
3. Flutter: the bridge's Dart process transport (`dart:io` `Process.start`) landed on
   2026-12-07 (topic `bridge/cljd-process-transport`), so `:plot/render` / `:r/plot` works
   on Flutter desktop as well (`plot_test.cljc` and `plot_r_test.cljc` run on Dart and start
   `backend.R` whenever `Rscript` is on `PATH`).
4. Optional extras: `plot/render` with `"format": "pdf"` for exports, and a `plot/data`
   method for plots that compute their own data.
5. If a single-host app ever needs R in a hot loop, evaluate B1 (JRI on the JVM) behind
   the same `:r/plot` contract.
