# Cloview Developer Manual

Comprehensive hands-on guide to building native desktop applications with **Cloview** across
**JavaFX (`Clojure/JVM`)** and **WPF (`ClojureCLR`)**, combining pure `.cljc` frontend views
and state management with in-process (Mode A) or polyglot subprocess (Mode B) backends.

For per-component properties, events, and Stage 4 pre-allocated component contracts, keep the
companion **[Component Catalog (`docs/COMPONENTS.md`)](COMPONENTS.md)** open alongside this
manual.

---

## Part 1 — Flagship Mode B Polyglot Case Studies (`cloview-examples`)

The fastest way to master Mode B polyglot desktop development is to inspect and run the two
Stage 3+ polyglot workbenches in the MIT-licensed companion repository
[`cloview-examples`](https://github.com/echojustus/cloview-examples) (cloned next to
`cloview-core` at `../cloview-examples`):

1. **`apps/analytics` — Polyglot Analytics Workbench**: one shared `.cljc` UI (`analytics.core`)
   switching live across **R** (`ggplot2` + `plotly` / `ggiraph`, default), **Scicloj**
   (`org.scicloj/kindly` `4-beta13` Vega-Lite + headless Java2D), and **Python 3** (zero-`pip`
   standard library), connecting Tier 1 `:ui/interactive-plot` range brushing to KPI cards and
   an ordinary least-squares regression plot alongside a Tier 2 `:ui/webview` widget island.
2. **`apps/fund` — Fund Signal & 3-Chart Synchronized Zoom Desk**: institutional quantitative
   fund/ETF terminal (`fund.core`, `fund.quant`, `fund.crawler`) running a zero-lookahead
   8-step signal pipeline (`cumW` expanding percentile, `EMA_20`/`EMA_60`, rolling volatility
   gate, `M_CONFIRM`, `HOLD_MIN`), domestic CN (Eastmoney, DayFund, `1234567` `fundgz`) and
   international (Yahoo Finance v8, Stooq) crawlers, CSV import/export, and **synchronized
   3-chart X-axis date-range zooming** across **Scicloj** (default), **R**, and **Python 3**.

### 1.1 Exact Commands: Unit Tests, Off-Screen GUI Smokes & Interactive Windows

Run all commands below from the `cloview-examples` root directory:

```bash
# ---------------------------------------------------------------------------
# 1. Headless Unit Tests + Live 3-Backend (Scicloj, R, Python) Subprocess Parity
# ---------------------------------------------------------------------------
bb analytics:test               # Clojure/JVM (or: clj -M:analytics-test)
bb fund:test                    # Clojure/JVM (or: clj -M:fund-test)

bb analytics:test:clr           # ClojureCLR on Windows (.NET 10 CloViewHost)
bb fund:test:clr                # ClojureCLR on Windows (.NET 10 CloViewHost)

# ---------------------------------------------------------------------------
# 2. Off-Screen Desktop GUI Smokes (Tier 1 Canvas Brush + Tier 2 WebView Bridge)
# ---------------------------------------------------------------------------
bb smoke:analytics:javafx       # Headless/off-screen JavaFX verification
bb smoke:fund:javafx

bb smoke:analytics:wpf          # Off-screen Windows WPF verification
bb smoke:fund:wpf

# ---------------------------------------------------------------------------
# 3. Interactive Desktop Windows — JavaFX (Clojure/JVM) & WPF (ClojureCLR)
# ---------------------------------------------------------------------------
bb run:analytics:javafx                       # JavaFX, default --backend r
bb run:analytics:javafx --backend scicloj     # JavaFX, Scicloj Kindly + Java2D worker
bb run:analytics:javafx --backend python      # JavaFX, zero-pip Python 3 worker

bb run:analytics:wpf                          # Windows WPF, default --backend r
bb run:analytics:wpf --backend scicloj
bb run:analytics:wpf --backend python

bb run:fund:javafx                            # JavaFX, default --backend scicloj
bb run:fund:javafx --backend r                # JavaFX, R ragg/grid + curl worker
bb run:fund:javafx --backend python           # JavaFX, Python 3 stdlib worker

bb run:fund:wpf                               # Windows WPF, default --backend scicloj
bb run:fund:wpf --backend r
bb run:fund:wpf --backend python
```

### 1.2 Startup & Live Runtime Backend Switching (`:backend/stop` Single-Process Discipline)

Both applications support selecting the active engine either at process launch or live at
runtime without restarting the desktop window:

- **At launch**: pass `--backend scicloj|r|python` on the command line (works with `bb run:*`
  and `clj -M:run-fund-javafx --backend r`), or set the environment variable
  `CLOVIEW_BACKEND=scicloj` (`r` or `python`).
- **Live inside the GUI**: all three manifests (`:scicloj`, `:r`, `:python`) are installed
  with `"start": "on-demand"` so zero idle engines spawn at startup. When the user clicks
  another engine pill in the header bar, the `:events-fx` handler explicitly stops the
  previous subprocess before issuing requests to the newly selected backend, guaranteeing
  that **at most one worker process** occupies memory at any time:

```clojure
:fund/select-backend
(fn [{:keys [db]} [_ target-raw]]
  (let [target (parse-backend target-raw)           ; :scicloj | :r | :python
        prev   (:active-backend db :scicloj)]
    (if (= target prev)
      {:db db}
      (let [db' (-> db
                    (assoc :active-backend target)
                    reset-inflight-slots)]
        {:db            db'
         :backend/stop  {:backend prev}             ; sends $/shutdown + EOF to previous worker
         :backend/call  (analyze-call-spec db')     ; auto-spawns `target` on demand
         :plot/render   [(nav-plot-spec db')
                         (pct-plot-spec db')
                         (vol-plot-spec db')]
         :widget/render (widget-3panel-spec db')}))))
```

### 1.3 Deep Dive: Synchronized 3-Chart X-Axis Date-Range Zooming (`apps/fund`)

Quantitative desks require multiple stacked time-series panels — Net Asset Value + EMAs +
buy/sell markers (`fund_nav`), expanding return percentile (`fund_pct`), and annualized
volatility vs threshold (`fund_vol`) — to stay horizontally locked down to the exact pixel and
trading date. `apps/fund` implements this across both visualization tiers:

1. **Zero-lookahead slicing rule**: every backend computes the 8-step quantitative indicators
   over the **entire** historical series first, and slices to `[zoom_start, zoom_end]` only at
   the final projection and plotting step. Zooming into a 3-month window never alters `EMA_60`
   warm-up values or expanding percentiles.
2. **Tier 1 Native `:ui/interactive-plot` alignment (`coordmap` + fixed horizontal margins)**:
   - All three `plot/render` specs (`fund_nav`, `fund_pct`, `fund_vol`) use identical logical
     widths and identical horizontal plot-panel margins (`left = 68.0 px`,
     `right = width - 20.0 px`), so every trading date `t` lands on the exact same horizontal
     pixel column across all three stacked charts.
   - Each worker exports X-axis coordinates in integer **epoch days since `1970-01-01`** with
     `axes.x.kind = "date"`. `cloview.core.plot` converts pixel drag positions to ISO dates
     via Howard Hinnant's `days->iso-date` at 60-120 fps on the native JavaFX/WPF `Canvas`,
     displaying live `"2025-11-03 .. 2026-04-17"` drag badges with zero Clojure store traffic
     until mouse release.
   - Each chart binds `:on-brush` (`[:fund/on-brush :nav-plot]` / conceptually `[:fund/brush-x]`).
     On release, the store normalizes `[zoom-start, zoom-end]`, pushes the prior range onto
     `:zoom-stack` (for one-click **Zoom Back**), re-renders all three Tier 1 plot slots in one
     batched `:plot/render` vector, recomputes window KPIs (`Synced Window Return`,
     `Window Max Drawdown`), and updates `:widget-bridge-data`.
3. **Tier 2 `:ui/webview` 3-Row Shared-X Subplot (`:fill-width? true`)**:
   - `(plot/widget-view widgets-db :fund-3panel {:fill-width? true :style {:height 560} ...})`
     omits fixed pixel `:width` so the WebView stretches 100% full-width inside the card.
   - The offline HTML bundle renders a 3-row (`55% / 22% / 23%`) shared-X SVG/Canvas subplot
     with a single full-height vertical crosshair (`setVLine`) reading out `NAV`, `EMA`, `p`,
     `vol`, and `signal_final` simultaneously across all three panels.
   - Brushing horizontally inside Tier 2 calls
     `window.cloview.postMessage({kind: "zoom", start: s, end: e})`, zooming Tier 1 and the
     store; conversely, clicking `1M` / `3M` / `6M` / `YTD` / `1Y` / `All` or brushing Tier 1
     pushes `{:zoom_start s :zoom_end e :seq n}` via `:bridge-data` into
     `window.cloview.onHostData`.

---

## Part 2 — Polyglot Hybrid Desktop Development Guide (Mode A & Mode B)

### 2.1 Choosing Mode A (Same-Host `.cljc`) vs Mode B (`cloview-bridge/1`)

| Criterion | Mode A: Same-Host `.cljc` (Default) | Mode B: Decoupled Subprocess (`modules/bridge`) |
|---|---|---|
| Execution boundary | In-process on Clojure/JVM or ClojureCLR | Separate child process over newline-delimited JSON-RPC 2.0 (`stdin` / `stdout`) |
| Latency & packaging | Zero IPC overhead; single runtime | ~1 ms local pipe call; ships worker binary/script alongside GUI |
| Fault & UI isolation | Shares heap and process with GUI | Worker crash or 100% CPU loop never freezes UI; optional `on-crash` auto-restart |
| Ecosystem access | Pure `.cljc` + host effect runners (`:http`, `:storage/*`, `:file/*`) | Any language ecosystem: Scicloj/JVM, R (`ggplot2`/CRAN), Python, Java, C#/.NET |
| License boundary | Same program | Separate program over stdio pipes (important when invoking external GPL tools such as R) |

Views, store state, and pure event handlers are **identical** in both modes. You can prototype
a Mode B protocol in pure `.cljc` using `cloview.bridge.loopback` and swap in a Python, R, C#,
or Java binary later without changing a single view line.

### 2.2 `backend-manifest.json`, `cloview.bridge` Effects & Loopback Testing

Every Mode B worker is declared by a `backend-manifest.json` (or constructed as a map and
validated with `cloview.bridge.manifest/normalize`):

```json
{
  "manifest_version": 1,
  "id": "engine",
  "name": "Analytics Worker",
  "protocol": "cloview-bridge/1",
  "command": {
    "windows": ["${appDir}/backend/engine.exe"],
    "default": ["python3", "-u", "${appDir}/backend/backend.py"]
  },
  "cwd": "${appDir}/backend",
  "env": {"PYTHONUTF8": "1"},
  "start": "on-demand",
  "startup_timeout_ms": 15000,
  "request_timeout_ms": 60000,
  "shutdown_timeout_ms": 3000,
  "restart": {"policy": "on-crash", "max_restarts": 3, "window_ms": 60000}
}
```

> **Direct execution rule**: `command` is launched directly via `ProcessBuilder` (JVM) or
> `ProcessStartInfo.ArgumentList` (CLR) — **never through a shell** — eliminating shell
> injection and quoting bugs. Placeholders `${appDir}`, `${dataDir}`, `${tempDir}`, and
> `${platform}` are resolved from `:vars` passed to `bridge/install!`.

Install `cloview.bridge` in your host entry point:

```clojure
(bridge/install! {:manifests [engine-manifest]
                  :vars {:appDir app-dir :dataDir data-dir :tempDir tmp-dir}
                  :dispatch! #(st/dispatch! store %)
                  :on-status [:app/backend-status]
                  :on-log (fn [id {:keys [level message]}] ...)})
```

Handlers interact with workers strictly through data effects:

- **`:backend/call`**: `{:backend :engine :method "data/summarize" :params {...} :id :req-1 :on-success [:data/done] :on-failure [:data/failed] :on-progress [:data/progress]}` (a vector of call maps is also accepted).
- **`:backend/stream`**: like `:backend/call`, plus `:on-item [:scan/chunk]` invoked for every
  `{"jsonrpc":"2.0","method":"$/stream","params":{"id":...,"item":...}}` notification emitted
  by the worker before its final `result`.
- **`:backend/cancel`**: `{:backend :engine :id :req-1}` — immediately dispatches `:on-failure`
  with `{:reason :cancelled :code -32001}` and sends `{"method":"$/cancel"}` to the worker.
- **`:backend/start` / `:backend/stop`**: `{:backend :engine}` — explicit lifecycle control;
  on exit or stop, Cloview sends `$/shutdown`, closes `stdin`, and terminates the entire OS
  descendant tree (`ProcessHandle.descendants` on JVM, `Process.Kill(true)` on .NET) if the
  worker outlives `shutdown_timeout_ms`.

**Deterministic Headless Testing with `cloview.bridge.loopback`**:
Pass `:transport-fn (loopback/transport-fn contract-fn)` to `bridge/install!` in unit tests
and CI GUI smokes. Every request and response still serializes and deserializes through real
`cloview-bridge/1` JSON lines, verifying wire contracts in milliseconds without external
interpreters:

```clojure
(defn backend-contract [{:keys [method params]} {:keys [respond! fail! notify!]}]
  (case method
    "sim/run"
    (do (notify! "$/progress" {:value 0.5})
        (notify! "$/stream"   {:item {:batch 1 :p50 104200}})
        (respond! {:batches 1 :ok true}))
    (fail! -32601 (str "Unknown method: " method))))
```

### 2.3 Writing Mode B Workers Across Languages & File Automation Trade-Offs

Every `cloview-bridge/1` worker obeys four invariants:
1. Answer `$/initialize` first with `{"protocol":"cloview-bridge/1","name":"...","version":"...","methods":[...]}`.
2. Write **only** single-line UTF-8 JSON-RPC messages to `stdout` (redirect library banners,
   warnings, and diagnostics to `stderr`).
3. Answer each request `id` once with `result` or `error`.
4. Exit cleanly on `$/shutdown` **and** when `stdin` reaches `EOF` (so no orphan worker ever
   survives a killed GUI).

Per-language implementation patterns in `cloview-core` and `cloview-examples`:

- **Clojure / Scicloj (`apps/analytics/backend/scicloj`, `apps/fund/backend/scicloj`)**:
  standard Clojure CLI worker (`clojure -M -m ...`) reading `(*in*)` line-by-line, building
  `org.scicloj/kindly` (`4-beta13`) `kind/vega-lite` specifications, rasterizing 2x anti-aliased
  PNGs + `coordmap` via headless Java2D (`-Djava.awt.headless=true`), and writing offline HTML
  subplots.
- **R (`modules/bridge/backends/r/backend.R`, `apps/fund/backend/r/backend.R`)**: launched via
  `Rscript --vanilla backend.R plots.R`. Opens binary UTF-8 `stdin`/`stdout` pipes (immune to
  non-UTF-8 OS locales), diverts accidental `print()` / warnings to `stderr`, renders crisp 2x
  `ragg::agg_png` figures with `ggplot2` `grid::deviceLoc` `coordmap` extraction, and exports
  CRAN `htmlwidgets` (`selfcontained = FALSE`, **no `pandoc` required**) with injected
  `window.cloview` bridge scripts.
- **Python 3 (`apps/analytics/backend/python/backend.py`, `apps/fund/backend/python/backend.py`)**:
  launched with `python -u` and `PYTHONUTF8=1`; reads `sys.stdin`, flushes single-line
  `json.dumps(...)` to `sys.stdout`, and works either with zero-`pip` stdlib or scientific
  stacks (`numpy`, `polars`, `matplotlib`, `plotly`).
- **Java (`modules/bridge/backends/java/Backend.java`, `apps/quant/backend/QuantBackend.java`)**:
  zero-dependency single-file `java QuantBackend.java` (JDK 11+ source launch or compiled JAR)
  with concurrent request cancellation (`ConcurrentHashMap<Object, AtomicBoolean>`).
- **ClojureCLR / C# / .NET 10 (`modules/bridge/backends/csharp/`, Stage 4 `apps/nexus` CLR worker)**:
  compiled `.exe` or ClojureCLR worker using `System.Text.Json`, `System.Net.Http.HttpClient`
  (async SSE model streaming), and `Microsoft.Data.Sqlite`.

**Choosing `.NET System.IO` vs Hosted PowerShell Runspaces vs `bb` (`Babashka`) for Local File & Script Automation**:

| Approach | Throughput & Footprint | Cross-Platform | When to Use in Mode B Backends |
|---|---|---|---|
| **Native `.NET System.IO`** (`Directory.EnumerateFiles` + `EnumerationOptions`, `FileSystemWatcher`) | Highest throughput, zero child-process startup, kernel-driven `ReadDirectoryChangesW` / `inotify` events | Windows, Linux, macOS on `.NET 10` | **Primary choice** inside ClojureCLR / C# backends for recursive workspace indexing, SHA-256 hashing, atomic file moves, and `inbox/` folder watching. |
| **`bb` (`Babashka` + `babashka.fs`)** | ~15-25 ms startup, pure Clojure data pipelines | Windows, Linux, macOS | **Primary choice** for user-extensible skill scripts, repository automation tasks, and portable CLI helpers shared between JVM and CLR developers. |
| **In-Process `Microsoft.PowerShell.SDK` Runspace** (`InitialSessionState.CreateRestricted`) | ~150-300 ms initial runspace warm-up; avoids `pwsh.exe` spawn per call | Windows-centric (PowerShell 7+ cross-platform optional) | Use **only** when a Windows-specific administrative cmdlet, COM/WMI object, or enterprise IT policy script is explicitly required — never for ordinary file enumeration where `System.IO` is 10-50x faster and simpler to jail. |

### 2.4 Language-Neutral `cloview.bridge.plot` vs R-Specific `cloview.bridge.plot-r`

- **Use `cloview.bridge.plot` for polyglot or non-R workers** (`Scicloj`, `Python`, `Julia`,
  `Java`, `C#`, or multi-backend switchers like `apps/analytics` and `apps/fund`):
  - `(plot/install! {:backend :scicloj})` registers `:plot/render` and `:widget/render`;
  - each spec can override `:backend` per call (`{:id :nav-plot :backend (:active-backend db) :plot "fund_nav" ...}`);
  - render with `(plot/plot-view db :id opts)`, `(plot/interactive-plot-view db :id opts)`,
    and `(plot/widget-view db :id {:fill-width? true ...})`.
- **Use `cloview.bridge.plot-r` when targeting `backend.R` directly**:
  - `(plot-r/manifest {:plot-files ["${appDir}/backend/r/plots.R"]})` builds a validated
    `cloview-bridge/1` `Rscript --vanilla` manifest (defaulting Windows bundled portable R to
    `${appDir}/R/bin/Rscript.exe` when `:rscript` is omitted, or pass `:rscript "Rscript"`
    for system R);
  - `(plot-r/install!)` installs `cloview.bridge.plot` with `:backend :r` and adds the
    convenience effect aliases `:r/plot` and `:r/widget`.

### 2.5 Integrating Offline Feature Trials & ES256 Keys (`cloview.licensing`)

`modules/licensing` gates Pro workflows with tamper-sealed metered trials and offline ECDSA
P-256 (`ES256`) `CLV1...` license keys — no activation server required (see
[`LICENSING.md`](LICENSING.md) for full details and App Store policy notes):

```clojure
;; 1. Seller generates keypair & issues a key offline (JVM tool):
;;    clj -M:license keygen --kid 2026-1
;;    clj -M:license issue --private-key ... --product "quant" --features "pro/stress"

;; 2. Configure once at startup & load persisted trial/token state:
(licensing/install! {:product "quant"
                     :public-keys {"2026-1" "BJ3...base64url-65-byte-point..."}
                     :trial-secret "quant-trial-v1"})
(st/dispatch! store [:licensing/init])

;; 3. Wrap any :events-fx handler (3 free uses, then prompts for CLV1... key and auto-resumes):
:pro/stress-test
(licensing/wrap-gated-event :pro/stress {:mode :trial-count :max-uses 3}
  (fn [{:keys [db]} [_ portfolio]]
    {:backend/call {:method "quant/stress" :params portfolio :on-success [:pro/stress-done]}}))

;; 4. Render trial badge + unlock modal in your view (note WebView2 airspace rule if using :ui/webview):
[:ui/row {:gap 8 :align :center}
 [:ui/button {:label "Run Pro Stress Test" :variant :primary :on-press [:pro/stress-test (:portfolio db)]}]
 (licensing-ui/trial-badge db :pro/stress {:mode :trial-count :max-uses 3})
 (licensing/modal db {:product-name "Quant Desk Pro"})]
```

---

## Part 3 — Application Architecture, Design Systems, Component Overview & UI Responsiveness

### 3.1 Store, Pure Handlers (`register!`), Built-In Effects & Host Entry Points

Every Cloview application keeps **85-90%+ of its code** in `shared/src/<app>/core.cljc`:

1. **Single immutable store (`cloview.core.store/create-store`)**:
   ```clojure
   (def initial-db {:query "" :items [] :design :modern :theme-mode :light})
   (defonce store (st/create-store {:db initial-db}))
   ```
   `st/dispatch!` runs synchronously on the UI thread (marshalling background callbacks via
   the host's executor) and coalesces chained `:dispatch` / `:dispatch-n` events before
   flushing `:app-db` watchers once.

2. **Data-driven handler registration (`register!`)**:
   Keep event handlers, subscriptions, and composite registrations inside an explicit
   `register!` function (never bare top-level side effects) so unit tests can reset state
   cleanly and run `st/handle` purely without a GUI:
   ```clojure
   (def handlers
     {:events-db {:app/set-query (fn [db [_ q]] (assoc db :query q))
                  :app/loaded    (fn [db [_ items]] (assoc db :items items :loading? false))}
      :events-fx {:app/reload    (fn [{:keys [db]} _]
                                   {:db (assoc db :loading? true)
                                    :storage/get {:key :items
                                                  :on-loaded [:app/loaded]
                                                  :on-failure [:app/load-failed]}})}
      :subs      {:filtered-items (fn [db] (filter-items (:items db) (:query db)))}})

   (defn register! []
     (components/register!)
     (st/register-handlers! handlers))
   ```

3. **Built-in cross-host `:fx` effects** (installed automatically by `app/start!`):

   | Effect Key | Module | Purpose |
   |---|---|---|
   | `:db`, `:fx`, `:dispatch`, `:dispatch-n` | `cloview.core.store` | Built-in state update and synchronous event chaining |
   | `:clipboard/copy`, `:clipboard/read` (+ `:clipboard` cofx) | `cloview.fx.clipboard` | Native OS clipboard read/write (JavaFX `Clipboard` & WPF STA `Clipboard`) with headless memory fallback |
   | `:storage/get`, `:storage/put`, `:storage/delete` | `cloview.fx.storage` | Atomic EDN key-value persistence with backup & corruption recovery |
   | `:file/pick`, `:file/read-text`, `:file/write-text`, `:file/copy`, `:file/list` | `cloview.fx.file` + host `app` | Native OS open-file dialog + UTF-8 file I/O |
   | `:http` | `cloview.fx.http` | Asynchronous HTTP/HTTPS requests (`JVM` `HttpClient` / `.NET` `HttpClient`) |
   | `:dispatch-later`, `:timer/interval`, `:timer/cancel` | `cloview.fx.timer` | Delayed dispatches and cancellable repeating timers |
   | `:backend/*`, `:plot/render`, `:widget/render` | `modules/bridge` (opt-in) | Mode B polyglot subprocess RPC, streaming, plots, and HTML widgets |

4. **Thin host entry points (`<app>/javafx/` & `<app>/wpf/`)**:
   Each target entry point is ~40-70 lines: call `(core/register!)`, install optional Mode B
   or licensing modules, and call `(app/start! {:store core/store :view core/root :title "..." :width 1240 :height 820 :design :modern :theme :light})`. Both JavaFX and WPF automatically
   track `:design` / `:cloview/design`, `:theme-mode` / `:cloview/theme`, `:locale` /
   `:cloview/locale` (binding `cloview.core.i18n/*locale*`), and `:title-fn` / `:cloview/title`
   inside `db` when switched live at runtime!

> **CRITICAL — The Single-Primary-Target Daily Development Rule**:
> Pick **one** primary GUI host when starting a project (`javafx` for cross-platform
> Windows/Linux/macOS, or `wpf` for Windows-only `.NET 10`) and run **only** that target
> during daily development (`bb test` + `bb dev`). Adding extra GUI targets during daily
> iteration multiplies toolchains and build times for zero gain because `shared/` is already
> verified by `bb test` and `static_check.clj`. Add the second desktop target (`bb target:add wpf`
> or `bb target:add javafx`) only at release/milestone verification time.

### 3.2 Host Default Themes vs Universal Design Systems (`:fluent`, `:gnome`, `:modern`)

- **ClojureCLR · WPF (`modules/wpf`)**: enables `.NET 9 / .NET 10` built-in
  `PresentationFramework.Fluent` (`ThemeMode`: `Light`, `Dark`, `System`) out of the box
  (`:fluent? true`; opt out to unmaintained classic WPF with `:fluent? false` or
  `--no-fluent`). Passing `:design :fluent | :gnome | :modern` synchronizes window canvas
  surfaces, cards, modal chrome, and button variants (`iNKORE.UI.WPF.Modern` integration is
  scheduled in Stage 4 for deeper WinUI 3 control templates).
- **Clojure/JVM · JavaFX (`modules/javafx`)**: defaults to native **`Modena`** when `:design`
  is omitted (applying zero unrequested CSS overrides beyond lightweight `.cloview-btn-*`
  variant classes). Opt into `:design :fluent | :gnome | :modern` (`:theme :light | :dark`) to
  load Cloview's content-addressed Scene stylesheets (`${java.io.tmpdir}/cloview-jfx-css/`),
  or pass `:stylesheets ["file:///.../custom.css"]`.
- **Planned JDK Panama · GTK 4 (`modules/gtk`)**: scheduled after current Stage 3/4 desktop
  milestones; defaults to GNOME `HIG` (`:design :gnome`, native `Libadwaita`), with `:fluent`
  and `:modern` available as best-effort GTK 4 CSS overrides.

### 3.3 Component Tier Summary (Full Reference in [`docs/COMPONENTS.md`](COMPONENTS.md))

| Tier | Scope & Hosts | Tags / Vars | Reference |
|---|---|---|---|
| **Canonical Layout (`v1-tags`)** | JavaFX, WPF (+ frozen Flutter) | `:ui/column`, `:ui/row`, `:ui/grid` (`{:fr w}`), `:ui/wrap`, `:ui/scroll`, `:ui/box`, `:ui/align`, `:ui/spacer` | [`COMPONENTS.md` §2](COMPONENTS.md#2-canonical-layout-containers-v1-tags-all-hosts) |
| **Canonical Controls & Shell (`v1-tags`)** | JavaFX, WPF (+ frozen Flutter) | `:ui/text`, `:ui/button` (`:variant`), `:ui/text-input`, `:ui/checkbox`, `:ui/switch`, `:ui/toggle`, `:ui/select`, `:ui/image` (`:on-error`), `:ui/split-view`, `:ui/tabs`/`:ui/tab`, `:ui/modal`, `:ui/native` | [`COMPONENTS.md` §3](COMPONENTS.md#3-canonical-controls-shell-composites--native-escape-hatch-v1-tags-all-hosts) |
| **Desktop Extended (`desktop-tags`)** | JavaFX, WPF | `:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`, `:ui/interactive-plot` (Tier 1 60-120 fps Canvas), `:ui/webview` (Tier 2 `window.cloview`) | [`COMPONENTS.md` §4](COMPONENTS.md#4-desktop-extended-primitives-desktop-tags-javafx--clojureclr-wpf) |
| **Design, Plot & Licensing Composites** | Pure `.cljc` | `card`, `section-header`, `badge`, `stat-card`, `callout`, `chip-group`, `month-grid`, `header-bar`, `view-switcher`, `preference-group`, `action-row`; `plot-view`, `interactive-plot-view`, `widget-view`; `license-modal`, `trial-badge`; `memo-last`, `memo-view` | [`COMPONENTS.md` §5](COMPONENTS.md#5-portable-design-system-plot--licensing-composites) |
| **Stage 4 Pre-Allocated Contracts** | JavaFX, WPF *(Planned)* | `:ui/markdown-view` (hybrid Markdown+HTML), `:ui/stream-view` + `cloview.core.stream` (Control/Data plane split), `:cloview/task-steps`, `:cloview/approval-banner`, converged `AtlantaFX`/`JMetro` + `iNKORE.UI.WPF.Modern` controls (`:ui/expander`, `:ui/number-input`, `:ui/tree-view`, `:ui/file-drop-zone`, etc.) | [`COMPONENTS.md` §6](COMPONENTS.md#6-stage-4-pre-allocated-advanced-components-planned-placeholders--design-contracts) |

### 3.4 UI Responsiveness Fast-Path Cookbook

Follow these five rules to keep multi-tab desktop workbenches locked at 60-120 fps with
sub-millisecond keystroke and tab-switch latency:

1. **Wrap independent panes and every `:ui/tab` body in slice-keyed `memo/memo-view`**:
   Pass **only** the narrow `db` slices that subtree reads — never the whole `db` map! Keep
   all `:ui/tab` children mounted inside `:ui/tabs` rather than conditionally dropping hidden
   tabs: hidden tabs stay warm in memory (no WebView reload or scroll jump on tab switch) while
   `memo-view` returns the exact `identical?` node pointer so `tree/normalize`, JavaFX
   `translate-cached` + `wrap-identical-desc`, and WPF `reconcile/update-instance` skip
   untouched tabs and sidebars in `O(1)`.
2. **Use `:variant` on `:ui/button` instead of inline hover/background maps**:
   `:variant :primary | :secondary | :subtle | :danger` uses Scene-level `.cloview-btn-*` CSS
   classes on JavaFX (and cached frozen `SolidColorBrush`es on WPF) for `0 ms` native `:hover`
   and `:pressed` visual feedback without inline CSS clobbering.
3. **Never stack `:ui/modal` above an active `:ui/webview` (WPF HWND Airspace)**:
   On Windows WPF, `WebView2` owns a Win32 child `HWND` that always paints on top of WPF
   overlay vector layers. Use inline cards/banners (`:cloview/callout` or Stage 4
   `:cloview/approval-banner`) for confirmations and alerts inside WebView-bearing screens.
4. **Pass `:shadow :none` on dense WPF card lists (`> 10` items)**:
   WPF renders `DropShadowEffect` through an off-screen bitmap shader pass per element;
   setting `:shadow :none` on repeated list/ledger `:cloview/card` items keeps scrolling crisp
   while crisp `1 px` `:border-subtle` hairlines preserve visual hierarchy.
5. **Enable `120 Hz` JavaFX pulses & synchronous FX-thread rendering**:
   `cloview.javafx.app/create-renderer` advances `lifecycle/root` synchronously on the current
   JavaFX pulse (zero extra `Platform/runLater` frame delay). Pair JavaFX `:run` aliases in
   `deps.edn` with `:jvm-opts ["-Djavafx.animation.pulse=120"]` (generated automatically by
   `bb init`) for smooth high-refresh-rate brushing and scrolling.

### 3.5 Native Multi-Language (`cloview.core.i18n`), System Clipboard & Copy / Context-Menu UX

1. **Multi-Language (`cloview.core.i18n` + `:cloview/locale-switcher`)**:
   - Define translations once in `shared/` with `(i18n/make-catalog ...)` (supporting both
     entry-major `{:hdr/run {:en "Run" :zh-Hant "執行" :zh-Hans "运行"}}` and locale-major
     `{:en {:hdr/run "Run"} ...}` maps) and create a view translator `(def tr* (i18n/tr catalog))`.
   - Call `(i18n/register!)` (or merge `(i18n/handlers)`) in your shared `register!` function
     to enable `[:cloview/set-locale loc]` and subscription `:cloview/locale`, then drop
     `[:cloview/locale-switcher {:selected (:cloview/locale db :en) :test-id "lang"}]` into
     your header bar (using neutral self-named script labels `English` / `繁體中文` / `简体中文`).
   - Both `cloview.javafx.app` and `cloview.wpf.app` bind `i18n/*locale*` around every render
     pass, automatically invalidating `memo/memo-view` subtrees, localizing Cloview's own
     built-in composites (`chip-group`, `month-grid`, `task-steps`, `approval-banner`,
     `diff-preview`, `collapsible-drawer`), and updating window titles via `:title-fn` or
     `(:cloview/title db)`.
2. **System Clipboard (`cloview.fx.clipboard`)**:
   - Return `{:clipboard/copy {:text domain :on-success [:app/copied]}}` (or `{:clipboard/copy domain}`)
     and `{:clipboard/read {:on-success [:app/pasted]}}` from `:events-fx` handlers, or inject
     `(st/inject-cofx :clipboard)`.
3. **Selectable `:ui/text` & Right-Click `:context-menu`**:
   - Set `:selectable? true` on `:ui/text` for identifiers, FQDNs, hashes, or paths that users
     drag-select and copy with `Ctrl+C` without visible input borders or dead horizontal padding.
   - Attach `:context-menu [{:key :copy :label (tr* :menu/copy) :on-press [:app/copy id]} {:divider? true} ...]`
     to any desktop control or layout/card container (`:ui/text`, `:ui/button`, `:ui/column`,
     `:ui/row`, `:cloview/card`, `:cloview/stat-card`, `:cloview/callout`).

---

## Part 4 — Manual Module Dependencies (Without `bb init`), Portability Rules, Toolchains & AI Prompt Builder Reference

### 4.1 Using Cloview Modules Without `bb init`

`bb init` is recommended for new projects, but you can wire `cloview-core` modules directly
into any Clojure/JVM or ClojureCLR project:

- **Clojure/JVM (JavaFX) — Local Checkout or Git `:deps/root`**:
  `modules/javafx` transitively brings `modules/core`, `modules/fx`, and `cljfx`. Add optional
  `modules/bridge` and `modules/licensing` alongside it (when using Git coordinates with
  multiple modules from the same monorepo, give each module a distinct qualified lib symbol):

  ```clojure
  ;; Local sibling checkout (deps.edn):
  {:paths ["shared/src" "javafx/src"]
   :deps  {org.clojure/clojure {:mvn/version "1.12.0"}
           cloview/javafx      {:local/root "../cloview-core/modules/javafx"}
           cloview/bridge      {:local/root "../cloview-core/modules/bridge"}
           cloview/licensing   {:local/root "../cloview-core/modules/licensing"}}
   :aliases {:run {:jvm-opts ["-Djavafx.animation.pulse=120"]
                   :main-opts ["-m" "your.app.javafx.main"]}}}

  ;; Git dependency coordinates with :deps/root (JVM):
  {:deps {cloview/javafx {:git/url "https://github.com/echojustus/cloview-core.git"
                          :git/sha "<commit-sha>"
                          :deps/root "modules/javafx"}
          cloview/bridge {:git/url "https://github.com/echojustus/cloview-core.git"
                          :git/sha "<commit-sha>"
                          :deps/root "modules/bridge"}}}
  ```
  *(Note: Git `:deps/root` is JVM-only today; ClojureCLR `cljr` resolves relative `:deps/root`
  paths against the working directory — use a local checkout for WPF builds.)*

- **ClojureCLR (Windows WPF `CloViewHost`)**:
  1. Copy `modules/wpf/host-template/` (`CloViewHost.csproj` + `[STAThread]` `Program.cs`) into
     `wpf/host/`.
  2. Build once with `dotnet build wpf/host/CloViewHost.csproj -c Release` (restores NuGet
     `Clojure` `1.12.6` and `Microsoft.Web.WebView2` `1.0.2903.40` on `net10.0-windows`).
  3. Set `CLOJURE_LOAD_PATH` to include `shared/src`, `wpf/src`, and the `src` folders of
     `modules/core`, `modules/fx`, `modules/wpf` (plus `modules/bridge` / `modules/licensing`
     if used), or stage sources the way `bb wpf:sync` does.
  4. Launch `CloViewHost.exe --ns your.app.wpf.main` (exposing `start!`, `run-headless-smoke!`,
     and `run-tests!`).

### 4.2 `.cljc` & `.cljr` Portability Checklist

Enforced automatically across every file by `clojure -M:static-check`:

1. **No `compare-and-set!` with literal booleans/numbers**: ClojureCLR `1.12.6` compares
   `compare-and-set!` expected values by object reference, and boxed `false`/`true` literals
   are distinct instances. Always use `swap!` or `swap-vals!`.
2. **Never format floating-point numbers with `(str double-val)` in UI text or JSON keys**:
   ClojureCLR drops trailing `.0` and uses OS culture decimal separators (`,` in `fr-FR` /
   `de-DE`). Use integer/tenths arithmetic or fixed-point integer helpers.
3. **Ordinal string comparison & ASCII case helpers**: use `cloview.core.order` (`compare-str`,
   `sort-by-str`) instead of culture-sensitive `(compare a b)` on strings, and
   `cloview.core.text` (`ascii-lower`, `ascii-upper`) for protocol/identifier casing (Turkish
   `I` safety).
4. **No type hints on value-type (`struct`) locals in `.cljr`**: hinting a local holding a
   .NET `struct` (`Thickness`, `CornerRadius`, `Rect`, `Color`, `GridLength`) emits invalid
   IL in ClojureCLR; leave struct locals unhinted or hint only reference types (`^UIElement`).
5. **Explicit `register!` startup functions**: keep top-level namespaces free of side effects.
   *(Apps without a `flutter/` directory are automatically exempt from frozen ClojureDart symbol
   restrictions in `static_check.clj`.)*

### 4.3 Toolchain Requirements

| Host / Tool | Requirement |
|---|---|
| **JVM (JavaFX)** | JDK 11+ and Clojure CLI (`1.12`). **BellSoft Liberica Full JDK 21+ LTS recommended.** Cloview pins no JavaFX version — `modules/javafx` uses `cljfx 1.10.363` (add `:liberica-full` on Liberica Full / Zulu FX to exclude Maven `org.openjfx` EA jars), includes an optional `:oracle-jdk` runtime audit guard (`:ignore` default, or `:warn` / `:forbid-commercial` / `:forbid` via `-Dcloview.javafx.oracle-jdk=...` / `CLOVIEW_JAVAFX_ORACLE_JDK`), and ships `bb package:javafx` (`cloview.javafx.package`) wrapping JDK 17+ `jpackage` to produce self-contained private-runtime bundles requiring zero endpoint JVM installation. |
| **WPF (ClojureCLR)** | Windows 10 / 11 with **.NET 10 SDK** (`.NET 9` or `.NET 8` fallback supported); NuGet restores `Clojure 1.12.6` and `Microsoft.Web.WebView2 1.0.2903.40` automatically. |
| **Babashka (`bb`)** | Recommended task runner (`bb init`, `bb dev`, `bb test`, `bb test:clr`, `bb smoke:wpf`, `bb target:add`). Without `bb`, `clojure -M:init` and `clojure -M:test` work directly on the JVM. |
| **Mode B R / Python / Scicloj** *(optional)* | **R 4.3+ / 4.6+** (`jsonlite`, `ggplot2`, `ragg`, `svglite`, `htmlwidgets`, `plotly`, `ggiraph`); **Python 3.8+** (`stdlib` only for reference backends); **Clojure CLI** for Scicloj Kindly workers. |
| **Flutter *(opt-in frozen V1)*** | Flutter `>= 3.35` + ClojureDart `0.9.20261002` (see [`FLUTTER_TARGET.md`](FLUTTER_TARGET.md)). |

### 4.4 AI Prompt Builder Reference (Workflows 1 & 2 + Stack Presets A-D)

For interactive 5-locale (`en`, `fr`, `zh-CN`, `zh-HK`, `zh-TW`) filtering, token swatches,
and one-click copying, open **[`docs/selector.html`](selector.html)** offline or launch the
**[Live Target Selector & AI Prompt Builder](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)**.

#### Workflow 1 — Vibe-Coding Guided Init Prompt (AI Interviews You First)

```text
You are building a native desktop app with Cloview (checkout at ../cloview-core; read
../cloview-core/CLAUDE.md, ../cloview-core/docs/DEVELOPER_MANUAL.md, and
../cloview-core/docs/COMPONENTS.md first).

My app idea:
<DESCRIBE YOUR ROUGH APP IDEA HERE>

Before scaffolding or writing code, ask me 4 concise multiple-choice questions and wait
for my answers:
1. OS Compatibility:
   (A) Windows-only  (B) Windows + Linux  (C) Windows + Linux + macOS
2. Primary Target Host:
   (A) ClojureCLR / WPF (Windows-native .NET 10, built-in WPF Fluent ThemeMode default)
   (B) Clojure/JVM / JavaFX (cross-platform Windows/Linux/macOS, native Modena default)
   Note trade-offs briefly; Flutter is an opt-in feature-frozen V1 baseline and JDK Panama
   GTK 4 / GNOME (Libadwaita) is a planned post-R roadmap host.
3. Design System & Colour Mode:
   (A) Host Native Default (built-in WPF Fluent on ClojureCLR; stock Modena on JavaFX)
   (B) :fluent (Windows 11 Fluent 2)
   (C) :gnome (GNOME HIG / Adwaita + :cloview/header-bar, :cloview/view-switcher,
       :cloview/preference-group, :cloview/action-row)
   (D) :modern (high-density Web / GitHub Primer modeled on AtlantaFX)
   Plus colour mode :light or :dark (noting per-host defaults and caveats).
4. Business Logic Mode & Extras:
   (A) Mode A — same-host pure .cljc in-process (--logic same-host)
   (B) Mode B — decoupled JSON-RPC 2.0 backend over cloview.bridge (--logic backend
       --backend java|csharp, or interactive plots/widgets in Scicloj / R / Python via
       cloview.bridge.plot & cloview.bridge.plot-r)
   Plus whether to enable offline ES256 feature trials/keys (--with licensing).

After I answer:
- Run the matching `bb init ../<app-name> ...` command from ../cloview-core.
- Develop on ONLY that one primary target day-to-day (never configure multiple GUI targets
  during daily iteration).
- Put state, pure event/subscription handlers (`register!`), data effects, and views in
  `shared/src/<ns>/core.cljc` using canonical tags (`cloview.core.tree/all-tags`),
  `cloview.core.theme`, `cloview.core.components` (`components/register!`), and slice-keyed
  `cloview.core.memo/memo-view` for tabs and independent panes.
- Configure `(app/start! ...)` in the primary target entry point with my chosen `:design`
  and `:theme`.
- Follow Cloview portability & UI rules (no `compare-and-set!` with literals, no `str` on
  doubles in UI/JSON, ordinal sorting via `cloview.core.order`, never stack `:ui/modal` over
  `:ui/webview`, `:shadow :none` on >10-item WPF card lists).
- Run `bb test` and `clojure -M ../cloview-core/verify/static_check.clj --core ../cloview-core --app .`
  until 0 failures and 0 static-check problems remain.
```

#### Workflow 2 — Power-User Direct Stack Constraint Block (Prepend or Append)

```text
[Cloview Architecture & Stack Constraint Block]
- Checkout: ../cloview-core (follow CLAUDE.md, docs/DEVELOPER_MANUAL.md, docs/COMPONENTS.md)
- OS Scope: <Windows-only | Windows + Linux + macOS | Linux-first>
- Primary Target Host: <javafx | wpf> (develop & run ONLY this primary target day-to-day)
- Design System & Mode: <Host Native Default | :design :fluent | :design :gnome | :design :modern>, :theme <:light | :dark>
- Logic Mode: <Mode A (--logic same-host, pure .cljc) | Mode B (--logic backend --backend java|csharp + cloview.bridge)>
- Optional Modules: <none | --with licensing | :bridge + cloview.bridge.plot (:plot/render, :widget/render) / cloview.bridge.plot-r (:r/plot, :r/widget)>
- Init Command: bb init ../<app-name> --target <javafx|wpf> [--logic backend --backend <java|csharp>] [--with licensing]
- Implementation Rules:
  1. Keep >=85% of code in `shared/src/<ns>/core.cljc` (single immutable store, pure
     `:events-db`/`:events-fx`/`:subs` registered in `register!`, side effects as data maps).
  2. Build views from canonical tags (`cloview.core.tree/all-tags`: V1 tags + desktop
     `:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`, `:ui/interactive-plot`,
     `:ui/webview`), `cloview.core.theme`, `cloview.core.components` (`(components/register!)`),
     and slice-keyed `cloview.core.memo/memo-view`.
  3. Attach `:test-id` to interactive controls, key dynamic siblings with `:key`, use
     `:variant` on `:ui/button`, and never place `:ui/modal` over `:ui/webview`.
  4. Verify headless unit tests (`bb test`, plus `bb test:clr` / `bb smoke:wpf` on WPF) and
     static analysis (`clojure -M ../cloview-core/verify/static_check.clj --core ../cloview-core --app .`)
     with 0 errors.
[/Cloview Architecture & Stack Constraint Block]
```

#### Pre-Combined Stack Presets A-D

**Preset A — Windows Native · ClojureCLR / WPF · Built-in Fluent · Mode A (`.cljc`)**:

```text
[Cloview Architecture & Stack Constraint Block]
- Checkout: ../cloview-core (read CLAUDE.md, docs/DEVELOPER_MANUAL.md, docs/COMPONENTS.md)
- OS Scope: Windows 10 / 11 (.NET 10 CloViewHost)
- Primary Target Host: wpf (develop ONLY on WPF day-to-day; do not add javafx/flutter)
- Design System & Mode: Host Default built-in WPF Fluent ThemeMode (:theme :light; no --no-fluent), paired with cloview.core.theme (:fluent) tokens & cloview.core.components
- Logic Mode: Mode A (--logic same-host, in-process .cljc state/events/effects)
- Init Command: bb init ../<app-name> --target wpf
- Entry Point: (app/start! {:store core/store :view core/root :title "<Title>" :theme :light})
- Rules: Pure handlers in `register!`, canonical tags + `desktop-tags`, `(components/register!)`, slice-keyed `memo/memo-view`, `:shadow :none` on >10-item WPF card lists, no type hints on struct locals in `.cljr`, no `compare-and-set!` with literals, no `str` on doubles. Verify with `bb test`, `bb test:clr`, `bb smoke:wpf`, and `static_check.clj` (0 problems).
[/Cloview Architecture & Stack Constraint Block]
```

**Preset B — Cross-Platform Desktop · Clojure/JVM JavaFX · Modern GitHub (`:modern`) · Mode A**:

```text
[Cloview Architecture & Stack Constraint Block]
- Checkout: ../cloview-core (read CLAUDE.md, docs/DEVELOPER_MANUAL.md, docs/COMPONENTS.md)
- OS Scope: Windows + Linux + macOS (JDK 21+ recommended, -Djavafx.animation.pulse=120)
- Primary Target Host: javafx (develop ONLY on JavaFX day-to-day)
- Design System & Mode: Opt-in :design :modern (Web / GitHub Primer aesthetic modeled on AtlantaFX), :theme :light (support live toggling :dark via (:theme-mode db))
- Logic Mode: Mode A (--logic same-host, in-process .cljc state/events/effects)
- Init Command: bb init ../<app-name> --target javafx
- Entry Point: (app/start! {:store core/store :view core/root :title "<Title>" :design :modern :theme :light})
- Rules: Pure handlers in `register!`, canonical tags + `desktop-tags`, `cloview.core.theme`, `(components/register!)` (`card`, `stat-card`, `badge`, `section-header`, `callout`), Scene CSS `:variant` buttons, slice-keyed `memo/memo-view`, `:test-id` on controls. Verify with `bb test` and `static_check.clj` (0 problems).
[/Cloview Architecture & Stack Constraint Block]
```

**Preset C — Polyglot Quant / Scientific Workbench · JavaFX (or WPF) · Mode B (`Scicloj` / `R` / `Python` / `Java`) + Plots & Licensing**:

```text
[Cloview Architecture & Stack Constraint Block]
- Checkout: ../cloview-core (read CLAUDE.md, docs/DEVELOPER_MANUAL.md, docs/COMPONENTS.md, docs/POLYGLOT_BACKEND_ARCHITECTURE.md, docs/R_VISUALIZATION_INTEGRATION.md, docs/LICENSING.md)
- OS Scope: Cross-platform desktop (javafx; or --target wpf for Windows-only)
- Primary Target Host: javafx (single primary target during development)
- Design System & Mode: :design :modern (high-density GitHub Primer), :theme :dark (or :light)
- Logic Mode: Mode B (--logic backend --backend java --with licensing), using cloview.bridge (:backend/call, :backend/stream, :backend/stop), cloview.bridge.plot (:plot/render, :widget/render, interactive-plot-view -> :ui/interactive-plot, widget-view {:fill-width? true} -> :ui/webview) and/or cloview.bridge.plot-r (plot-r/manifest, :r/plot, :r/widget), plus cloview.licensing/wrap-gated-event
- Init Command: bb init ../<app-name> --target javafx --logic backend --backend java --with licensing
- Entry Point: (app/start! {:store core/store :view core/root :title "<Title>" :width 1240 :height 840 :design :modern :theme :dark})
- Rules: Keep deterministic loopback backend contract in `shared/` for fast headless unit tests (`cloview.bridge.loopback`), wrap tabs in `memo/memo-view`, never stack `:ui/modal` above an active `:ui/webview` (use inline `:cloview/callout` banners over WebView2), and verify with `bb test` + `static_check.clj` (0 problems).
[/Cloview Architecture & Stack Constraint Block]
```

**Preset D — Linux / GNOME HIG Desktop · Clojure/JVM JavaFX · `:design :gnome` + HIG Composites**:

```text
[Cloview Architecture & Stack Constraint Block]
- Checkout: ../cloview-core (read CLAUDE.md, docs/DEVELOPER_MANUAL.md, docs/COMPONENTS.md)
- OS Scope: Linux + Windows + macOS (portable .cljc ready for future JDK Panama modules/gtk)
- Primary Target Host: javafx (develop ONLY on JavaFX day-to-day)
- Design System & Mode: Opt-in :design :gnome (GNOME HIG / Adwaita #3584E4 accent, 12px card radii, generous spacing), :theme :light (or :dark)
- Logic Mode: Mode A (--logic same-host, pure .cljc)
- Init Command: bb init ../<app-name> --target javafx
- Entry Point: (app/start! {:store core/store :view core/root :title "<Title>" :design :gnome :theme :light})
- Rules: Call `(components/register!)` and structure the shell with `:cloview/header-bar`, `:cloview/view-switcher`, `:cloview/preference-group`, and `:cloview/action-row` using pure canonical tags (no host interop in `shared/`). Verify with `bb test` and `static_check.clj` (0 problems).
[/Cloview Architecture & Stack Constraint Block]
```
