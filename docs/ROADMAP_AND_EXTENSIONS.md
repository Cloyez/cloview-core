# Roadmap and extensions

Where cloview stands after completing V1 parity, what Stage 3 has delivered on desktop,
what Stage 4 pre-allocates for rich document, streaming and agentic desktop workflows, and
what is deliberately left for later. Store packaging (§5) remains **Future / Non-Priority
for V1**: it is documented so the design does not block it, not because V1 needs it.

From Stage 3 onward, **Clojure/JVM (JavaFX)** and **ClojureCLR (WPF)** are cloview's
active primary targets. The **Flutter (ClojureDart)** target is complete across the V1
surface and kept green on `main` as an **opt-in, feature-frozen baseline**
([`docs/FLUTTER_TARGET.md`](FLUTTER_TARGET.md); [`STAGE_2_2_DECISIONS.md`](STAGE_2_2_DECISIONS.md)
item 108).

## 1. V1 and early Stage 3 baseline

| Area | JavaFX (Clojure/JVM) | WPF (ClojureCLR) | Flutter (ClojureDart — opt-in, frozen at V1) |
|---|---|---|---|
| Canonical views, store, reconcile | Verified: tested on Linux and Windows | Verified: tested on Windows (real WPF), and on Linux with stand-ins that are not shipped | Verified: Greeter widget tests passed on Windows (Flutter 3.47.8, 2026-10-25) |
| Reference apps in [cloview-examples](https://github.com/echojustus/cloview-examples) (`fitness`, `quant`, `analytics`, `fund`) | Verified: Fitness 37/37 oracles + GUI smoke; Quant Java backend parity + GUI smoke; Analytics & Fund 3-backend (Scicloj/R/Python) parity + GUI smokes | Verified: Fitness 37/37 oracles + GUI smoke; Quant Java backend parity + GUI smoke; Analytics & Fund 3-backend (Scicloj/R/Python) parity + GUI smokes | Verified: Fitness 47 Dart tests + 37/37 oracles; Quant widget test + Dart-to-Java stdio parity |
| `modules/bridge` (Mode B backends) | Verified: incl. real Java, Scicloj, Python, Dart and R child processes and descendant termination, on Linux and on Windows | Verified: same, on ClojureCLR 1.12.6 and master, and in the real WPF host on Windows | Verified: desktop (`dart:io` `Process.start`, item 105): real Java and Dart child processes, UTF-8 round-trip, oversize line skipping and descendant termination on Windows; mobile throws `:unsupported` |
| `cloview.bridge.plot` + `cloview.bridge.plot-r` (Mode B plots & widgets) | Verified: universal `:plot/render` + `:widget/render` and R `4.3.3` (Linux) / `4.6.1` & `4.6.2` (Windows), incl. Tier 1 `interactive-plot-view` (`:ui/interactive-plot`) and Tier 2 `widget-view` (`:ui/webview` + `plotly` / `ggiraph`) | Verified: same in the real WPF host (`Canvas` overlay + `WebView2` `window.cloview` bridge, with lazy fallback for non-WebView2 `.csproj` hosts) | Verified: effect, coalescing, `:ui/image` file rendering (and `:cljd` fallbacks in `interactive-plot-view` / `widget-view`) and desktop process transport (`plot-test` & `plot-r-test` pass on Dart) |
| `modules/licensing` | Verified: Linux and Windows | Verified: Linux and Windows (real host) | Verified: crypto (`package:crypto` + `pointycastle`, item 106), tokens, trials, gate, dialog and desktop device codes verified on Windows; mobile `machine-id` is `nil` |
| `bb init` project initializer (README, "Start a project") | Verified: generated projects tested (child JVM tests, cljfx entry points; Mode A, Mode B and `bb target:add` verified on Windows, 2026-12-07) | Verified: generated projects tested in the real WPF host on Windows (shared tests, off-screen smoke, C# Mode B backend build and host tests, `bb target:add`, any-depth `bb.edn` item 107) | Verified: generated projects compiled and passed Flutter widget tests on Windows (2026-12-07), and checked statically |

Version baseline to keep in mind:

- **JavaFX.** 17 is an LTS line "until Oct 2026", 21 and 25 are LTS, and 27 went GA in
  Sep 2026 and needs JDK 25 ([Gluon](https://gluonhq.com/products/javafx/), read
  2026-10-25). cloview pins no JavaFX version: `modules/javafx` uses the JavaFX that
  cljfx 1.10.363 brings for the running JDK (`modules/javafx/deps.edn`). On JDK 11 the
  newest LTS line is 17, so new apps should run on **JDK 21 or newer**.
- **.NET 10** is LTS until 14 Nov 2028
  ([policy](https://dotnet.microsoft.com/en-us/platform/support/policy/dotnet-core)).
- **Flutter 3.47** (for the opt-in frozen target; [`docs/FLUTTER_TARGET.md`](FLUTTER_TARGET.md))
  supports Windows 10/11, macOS 12–27 and current Debian/Ubuntu LTS
  ([platforms](https://docs.flutter.dev/reference/supported-platforms)).

## 2. Stage 3 roadmap: desktop-first priorities

### Completed early Stage 3 milestones (closed)

- **CI and Windows harness loops** (items 102–104): `ci.yml` on Linux (with JavaFX smoke
  and ClojureCLR jobs required) and `windows-harness.yml` on `windows-2025` (with real-R
  bridge tests and strict `--require-ok` verdicts) are green in both `cloview-core` and
  `cloview-examples`.
- **Windows `bb init`, Mode B and Dart backend verification** (`verify/bb-init-and-dart-backend`,
  decision 107): generated projects across targets, C# and Dart Mode B backends,
  `bb target:add`, and deep/cross-drive `bb.edn` classpaths verified on Windows.
- **V1 Flutter parity and opt-in freeze** (items 105, 106, 108;
  [`docs/FLUTTER_TARGET.md`](FLUTTER_TARGET.md)): desktop `cloview.bridge.process`,
  `cloview.licensing.crypto` + `device/machine-id`, and `apps/quant` verified on Flutter,
  concluding early ClojureDart work as an opt-in, feature-frozen baseline with automatic
  `verify/static_check.clj` exemption for desktop-only apps omitting `<app>/flutter/`.

### Active Stage 3+ priorities

Active work is organized around five desktop priorities targeting **Clojure/JVM (JavaFX)**
and **ClojureCLR (WPF)**.

#### 2.1 Priority 1 — Clojure/JVM (JavaFX) and ClojureCLR (WPF) core track

Continue steady advancement of the shared `.cljc` core and the two primary desktop hosts:

- **Missing-media fallback on `:ui/image` *(implemented, decision 109)*:** `:on-error` event
  on `:ui/image` dispatches `{:src :error}` once per failed `:src` across JavaFX and WPF
  while clearing any previous image without uncaught UI exceptions.
- **Universal design systems, tokens and composites *(implemented, decisions 109–110)*:**
  - `cloview.core.theme` defines three active universal desktop design systems (`:fluent`,
    `:gnome` Adwaita HIG, and `:modern` Web / GitHub Primer modeled on `AtlantaFX`, each
    with `:light` and `:dark` semantic palettes) plus `:apple` (`Apple HIG`) reserved as
    `:planned` for future macOS / iOS work.
  - `cloview.core.components` provides nine new design-system and GNOME HIG-inspired
    portable building blocks (`card`, `badge`, `stat-card`, `section-header`, `callout`,
    `header-bar`, `view-switcher`, `preference-group`, `action-row`) alongside
    `chip-group` and `month-grid`, built purely from canonical V1 tags (`:cljd`-clean).
  - `cloview.core.style` promotes `:shadow` and `:cursor` into `supported-keys`, and
    `:ui/button` supports `:variant` (`:primary`, `:secondary`, `:subtle`, `:danger`)
    adapting to the active design system.
  - **JavaFX (`modules/javafx`)** keeps its native **`Modena`** stylesheet as the default
    when `:design` is omitted, while supporting explicit opt-in to `:design :fluent |
    :gnome | :modern` (`:theme :light | :dark`, `:fluent? true`, `CLOVIEW_DESIGN`) or
    custom user `:stylesheets` URIs (`cloview.javafx.theme`), with selective `JMetro`
    (`:fluent`) and `AtlantaFX` (`:modern`) style incorporation planned next.
- **Desktop control extensions *(implemented, decisions 109, 111–112)*:**
  `cloview.core.tree/desktop-tags` (`:ui/progress`, `:ui/slider`, `:ui/divider`,
  `:ui/text-area`, `:ui/interactive-plot`, `:ui/webview`) rendered natively on both JavaFX
  and WPF while keeping `v1-tags` frozen for the V1 Flutter baseline.
- **`O(1)` UI responsiveness fast-path & desktop layout safeguards *(implemented,
  [`docs/topics/javafx-ui-responsiveness-fastpath.md`](topics/javafx-ui-responsiveness-fastpath.md))*:**
  three-stage `identical?` subtree memoization (`cloview.core.memo/memo-view`,
  `cljfx/translate-cached` + `lifecycles/wrap-identical-desc`, and WPF
  `reconcile/update-instance` short-circuiting with `:dirty-cells` controlled-input snap-back)
  keeping all `:ui/tab` pages warm without re-normalizing untouched subtrees; synchronous
  FX-thread pulse rendering paired with `-Djavafx.animation.pulse=120`; store synchronous
  drain coalescing and cached frozen WPF `SolidColorBrush`es; zero-allocation Scene CSS
  `.cloview-btn-*` button variants (`0 ms` `:hover` / `:pressed`); JavaFX anti-ellipsis
  `Region/USE_PREF_SIZE` button `:min-width`, all-`{:fr w}` `:percent-width` grid parity
  with WPF `Star` columns, overflow-normalized `~104 px`/notch `:cloview/scroll-pane` wheel
  scrolling, and `:fill-width? true` on `widget-view`.
- **Module distribution coordinates:** support git dependencies with `:deps/root` (and
  evaluate Clojars / NuGet release packaging; open questions 11 and 15) in `bb init` so
  generated desktop projects do not require a sibling `cloview-core` checkout.
- **Owner visual verification and host smokes:** complete the owner's visual inspection of
  running JavaFX and WPF apps (`ops/jobs/20261026-visual-check.md`,
  DEVELOPMENT_WORKFLOW.md §8) and add off-screen JavaFX + WPF smoke checks for the
  licensing unlock modal and R plot views (`license-*`, `r-plot-*`).
- **Desktop vocabulary and runtime extensions:** `:ui/pressable` (open question O3),
  LAN-sync network runners, the `tcp` transport in `modules/bridge` for long-running
  service backends, `:revoked` lists and optional keychain trial mirroring in
  `modules/licensing` (LICENSING.md §12), and bundled portable R assembly tasks
  (R_VISUALIZATION_INTEGRATION.md §9).

#### 2.2 Priority 2 — ClojureCLR WPF visual and control modernization *(baseline landed, decisions 109–110)*

- **Default built-in WPF Fluent `ThemeMode` *(implemented)*:** `CloViewHost` (`Program.cs`)
  and `cloview.wpf.app` (`make-window`, `mount!`, `start!`) enable `.NET 9 / .NET 10`
  `PresentationFramework.Fluent` (`ThemeMode`: `Light` default, plus `Dark` and `System`)
  by default via reflection so `net9.0-windows` and `net10.0-windows` render official
  Fluent controls natively while `net8.0-windows` fallback builds compile cleanly.
- **Opt-in universal design presets & opt-out policy *(implemented)*:** apps on WPF can
  opt into `:design :fluent | :gnome | :modern` (`--design`, `CLOVIEW_DESIGN`) for
  design-specific canvas surfaces, button variants and modal chrome, or opt out to classic
  WPF (`ThemeMode.None`) via `:fluent? false`, `--no-fluent` or `CLOVIEW_WPF_FLUENT=0`
  (**`cloview-core` and `cloview-examples` maintain and tune only the Fluent / design-preset
  baseline; classic non-Fluent WPF visual styles are not maintained**).
- **Scheduled follow-up — deeper Fluent 2 fidelity (`iNKORE.UI.WPF.Modern`):** built-in
  `PresentationFramework.Fluent` modernizes stock WPF controls cleanly without external
  NuGet packages, whereas full high-end WinUI 3 / Fluent 2 fidelity (native pill
  `ToggleSwitch` for `:ui/switch`, Mica/Acrylic window backdrops, and deeper Fluent 2
  control templates) requires custom control styling or integrating
  `iNKORE.UI.WPF.Modern` (`LGPL-2.1-or-later`, dynamically linked), scheduled as the next
  WPF visual refinement stage (`lepoco/wpfui` remains excluded because its custom control
  hierarchy diverges from stock WPF `HostOps` properties).

#### 2.3 Priority 3 — Avalonia 12 architectural evaluation

Conduct a structured architectural evaluation of whether to introduce an opt-in
`modules/avalonia` target on ClojureCLR, assessed across four explicit dimensions before
committing to implementation:

1. **Necessity:** evaluate what cross-platform ClojureCLR desktop delivery (Windows, Linux
   and macOS on .NET 10) unlocks relative to cloview's existing cross-platform JVM
   (`modules/javafx`) + Windows CLR (`modules/wpf`) pairing.
2. **Technical feasibility:** verify code-only bootstrapping (`AppBuilder.Configure` +
   `FluentTheme` in C# / ClojureCLR with zero XAML/AXAML compilation), controlled
   `TextBox` caret and CJK IME composition invariants, headless off-screen testing
   (`Avalonia.Headless`), and native/WebView embedding options.
3. **Existing code reuse and architectural unity:** confirm that an Avalonia adapter can
   implement `cloview.core.reconcile/HostOps` directly in `.cljr` while reusing
   `cloview.core.*`, `cloview.fx.*`, `cloview.bridge.*` and `cloview.licensing.*`
   unchanged.
4. **Dependency and codebase cleanliness:** measure NuGet package footprint, ClojureCLR
   assembly resolution in `CloViewHost` (or a dedicated `CloViewAvaloniaHost`), and strict
   module isolation under `modules/avalonia` so `modules/core` and `modules/wpf` carry
   zero Avalonia coupling.

#### 2.4 Priority 4 — Interactive Mode B & R visualization (`cloview.bridge.plot` + `cloview.bridge.plot-r`) *(implemented, decisions 111–112)*

Deliver interactive desktop data exploration across language-agnostic Mode B workers
(`cloview.bridge.plot` for Scicloj, R, Python, Julia, etc.) and the R companion module
(`cloview.bridge.plot-r`, [`docs/R_VISUALIZATION_INTEGRATION.md`](R_VISUALIZATION_INTEGRATION.md))
in two complementary tiers:

- **Tier 1 — Native interactive plot overlay (`interactive-plot-view`, zero browser
  engine) *(implemented, decision 111)*:**
  - `modules/bridge/backends/r/backend.R` (`ggplot2::ggplot_build` + `ggplot_gtable` +
    `grid::deviceLoc`, plus base-R `par("usr")` / `par("plt")` fallback) and `plots.R`
    (`plot_category_bars`, `plot_weight_trend`, `plot_histogram`) export panel logical-pixel
    bounds, data domains, discrete/date/datetime/continuous axis ticks and bar/point hit
    boxes (`coordmap`, capped at 400 items) alongside the rendered PNG/SVG.
  - `cloview.core.plot` provides a 100% pure `.cljc` (`:cljd`-clean) coordinate transform,
    hit-testing, Howard Hinnant date formatting, adaptive integer-math number formatting,
    `:x` / `:y` / `:xy` range-brushing and persisted `:selection` reconstruction model,
    paired with `:ui/interactive-plot` in `cloview.core.tree/desktop-tags`.
  - `cloview.javafx.plot-canvas`, `cloview.wpf.plot-canvas` and
    `cloview.bridge.plot/interactive-plot-view` deliver 60–120 fps range brushing with
    live dynamic axis readout badges and summary pills, zero-store-traffic local Canvas
    hover crosshairs and snapped tooltips, bar/point click selection, and persisted
    selection highlighting across JavaFX and WPF without loading a browser engine or
    coupling the desktop host modules to `modules/bridge`.
- **Tier 2 — Rich `htmlwidgets` & HTML/JS islands via native/toolkit WebView
  (`widget-view`, `:ui/webview`) *(implemented, decision 112)*:**
  - `cloview.core.tree/desktop-tags` adds `:ui/webview`, backed on JavaFX by
    `cloview.javafx.webview` (`javafx.scene.web.WebView` with strong JNI GC bridge retention
    and pre-`SUCCEEDED` inline-script message queueing) and on WPF by `cloview.wpf.webview`
    (`Microsoft.Web.WebView2` `1.0.2903.40`, lazily loaded via reflection so older consumer
    `.csproj` hosts without `WebView2` build and degrade cleanly), sharing a 100% identical
    bidirectional `window.cloview` (`postMessage` / `onHostData` / `hostData`) JS contract.
  - `modules/bridge/backends/r/backend.R` adds `"widget/render"` and `"widget/list"` using
    `htmlwidgets::saveWidget(..., selfcontained = FALSE, libdir = "lib")` (no `pandoc`
    required) with an injected `<script id="cloview-widget-bridge">` wiring `plotly`
    (`widget_plotly_bars`) and `ggiraph` (`widget_girafe_bars`) selections and inbound
    `:bridge-data` commands; `cloview.bridge.plot` provides language-agnostic `:plot/render`
    and `:widget/render` state/coalescing/views while `cloview.bridge.plot-r` provides
    `plot-r/manifest` and `:r/plot` / `:r/widget` convenience aliases.

#### 2.5 Priority 5 — Polyglot Mode B reference applications and gallery-wide UI/UX overhaul (`cloview-examples`) *(implemented)*

- **Polyglot Mode B visualization & quantitative reference applications *(implemented)*:**
  shipped two desktop-first Mode B workbenches in `cloview-examples` targeting JavaFX and
  WPF (omitting `flutter/` and verified across both Clojure/JVM and ClojureCLR):
  - **`apps/analytics` (Polyglot Analytics Workbench):** live runtime switching (`:backend/stop`
    single-process discipline) across **R** (`ggplot2` + `plotly` / `ggiraph`), **Scicloj**
    (`Kindly` Vega-Lite + headless Java2D), and **Python 3** (zero-`pip` stdlib), pairing Tier 1
    `:ui/interactive-plot` brushing with linked KPI cards, OLS regression, and Tier 2
    `:ui/webview` HTML widget islands.
  - **`apps/fund` (Fund Signal & 3-Chart Synchronized Zoom Desk):** zero-lookahead 8-step
    quantitative fund/ETF signal pipeline across **Scicloj**, **R**, and **Python 3**,
    **synchronized 3-chart X-axis date-range zooming** across stacked Tier 1
    `:ui/interactive-plot` charts (aligned `[68, W-20]` pixel margins + epoch-day `date`
    `coordmap`s) and Tier 2 3-row shared-X `:ui/webview` subplots (`:fill-width? true`), plus
    domestic CN (Eastmoney, DayFund, `1234567` `fundgz`) and global (Yahoo Finance v8, Stooq)
    crawlers and CSV import/export (walkthrough in [`docs/DEVELOPER_MANUAL.md`](DEVELOPER_MANUAL.md) Part 1).
- **Gallery-wide UI/UX overhaul *(implemented)*:** upgraded visual hierarchy, typography,
  surface cards, spacing rhythm, semantic colour tokens, Scene CSS button variants, and
  `memo-view` tab/pane responsiveness across `apps/fitness` (preserving all frozen
  `benchmarks/fitness-baseline/` and `clogem/` files untouched), `apps/quant`,
  `apps/analytics`, and `apps/fund` across `:fluent`, `:gnome`, and `:modern` Light and Dark
  modes on both JavaFX and WPF.

### Future desktop host track (scheduled after active Stage 3 desktop & R milestones)

#### 2.6 Cross-platform GTK 4 + GNOME (`Libadwaita`) via JDK Panama FFM (`modules/gtk`)

*Timing gate:* begins **only after** completing the active Stage 3 desktop core track
(§2.1–§2.2), Avalonia 12 evaluation (§2.3), two-tier interactive R visualization (§2.4),
and the dedicated R example application + gallery UI/UX polish in `cloview-examples`
(§2.5) ([`STAGE_2_2_DECISIONS.md`](STAGE_2_2_DECISIONS.md) item 110).

- **Architecture and code reuse:** build an opt-in `modules/gtk` host on **JDK 22+ /
  JDK 25 LTS** using Project Panama's Foreign Function & Memory API via
  [`java-gi`](https://java-gi.org/) GObject-Introspection bindings to **GTK 4**,
  **`Libadwaita`** and **Cairo**. Because GTK 4 widgets are mutable imperative objects,
  `modules/gtk` implements `cloview.core.reconcile/HostOps` directly in Clojure/JVM —
  reusing `cloview.core.*`, `cloview.fx.*`, `cloview.bridge.*` and `cloview.licensing.*`
  unchanged without adding a C/JNI build step.
- **Design-system default and non-HIG caveat:** `modules/gtk` defaults to and best
  supports **GNOME `HIG`** (`:design :gnome`, native `Libadwaita` `AdwApplication`,
  `AdwHeaderBar`, `AdwViewSwitcher`, `AdwPreferencesGroup`, `AdwActionRow`). Users on
  Linux, macOS or Windows who prefer another visual language will be able to switch to
  `:design :fluent` or `:design :modern` (GTK 4 CSS provider overrides), **with the
  explicit caveat that non-HIG themes on GTK / Libadwaita are best-effort within
  Libadwaita's widget architecture and may require app-level manual refinement**.
- **Staged three-OS rollout:**
  1. **Stage A — Windows spike first:** validate `HostOps` reconciliation, GTK main-loop
     dispatcher coalescing, Cairo `:ui/native` drawing, CJK IME composition and controlled
     entry/text-view caret preservation, and off-screen headless smoke checks against
     native GTK 4 / `Libadwaita` DLLs on Windows.
  2. **Stage B — Linux stabilization:** verify and harden on Linux (local WSL2 Ubuntu and
     native Linux GNOME across Wayland and X11), establishing `modules/gtk` as the
     reference `:gnome` host and a high-craft Linux host for `:modern`.
  3. **Stage C — macOS standalone debugging and polish:** dedicated Mac hardware testing
     for the GTK 4 Quartz/macOS backend, HiDPI scaling, keyboard shortcuts and app-bundle
     packaging.

## 3. Stage 4 roadmap: Rich Document, High-Frequency Streaming & Agentic Desktop Components

Stage 4 extends the JavaFX (`modules/javafx`) and ClojureCLR WPF (`modules/wpf`) desktop core
for knowledge workbenches, local/cloud hybrid AI assistants, and rich technical reporting
without turning ordinary desktop UI into a browser app. Full prop schemas and contracts are
pre-allocated in **[`docs/COMPONENTS.md` §6](COMPONENTS.md#6-stage-4-pre-allocated-advanced-components-planned-placeholders--design-contracts)**,
and the flagship end-to-end reference application (**`apps/nexus` — Local Research & Workspace
Knowledge Agent**) is specified in **`cloview-examples/docs/ROADMAP.md`**:

1. **`:ui/markdown-view` / `:cloview/markdown-view` (Theme-Synchronized Hybrid Markdown + HTML
   High-Fidelity Viewer):**
   WebView-backed document island rendering Markdown — including mixed Markdown + embedded
   raw HTML tool/LLM outputs and local `README.md` / technical specifications — with
   `cloview.core.theme/palette` injected as `:root` CSS variables (`:fluent` / `:gnome` /
   `:modern` Light & Dark), offline ES2018 Markdown parsing, syntax-highlighted code blocks,
   GFM tables and alerts, offline KaTeX math formulas, allowlist HTML sanitization, and
   clickable inline citation anchors (`[doc:id]`, `[ext:arxiv]`) dispatching back to
   `cloview.core.store` over `window.cloview.postMessage`.
2. **`:ui/stream-view` + `cloview.core.stream` (Control-Plane / Data-Plane Decoupled
   High-Frequency Stream View):**
   Splits `cloview.core.store` (Control Plane: run state, step status, active `:stream-id`)
   from high-frequency token and subprocess log chunks (Data Plane: `cloview.core.stream`).
   Views pass only an immutable `:stream-id` while chunks flow through a monotonic `:seq`
   ring/rope registry with atomic `(snapshot stream-id)` + `seq > N` delta subscription (zero
   dropped or duplicated characters across tab/step switches), 30-60 Hz batch coalescing, and
   `close-and-evict!` cleanup across two host modes:
   - `:format :plain | :log`: zero-WebView native tail-append (`TextBox.AppendText` on WPF,
     `TextArea.appendText` on JavaFX);
   - `:format :markdown`: persistent offline WebView shell with **block-frozen incremental DOM
     rendering** (preserving text selection in completed blocks), zero-compile
     `CoreWebView2.PostWebMessageAsString` delta push on WPF, and `< 24 px` Smart
     Follow-Bottom.
3. **`:cloview/task-steps` / `:ui/task-tracker` (Collapsible Multi-State Step & Progress
   Indicator):**
   Collapsible workflow tracker (`Worked for 13m > 2/5 steps`) with accessible non-color-only
   states (`:done`, `:in-progress`, `:awaiting-approval`, `:paused`, `:pending`, `:failed`,
   `:skipped`), per-step duration/token telemetry, and click-to-inspect step selection binding
   the detail pane to each step's `:stream-id` or archived report.
4. **`:cloview/approval-banner` (`hitl-gate-card` — Airspace-Safe Inline Human-in-the-Loop
   Gate):**
   Native inline confirmation card (never using `:ui/modal`, avoiding Windows WPF `WebView2`
   HWND airspace occlusion) for approving sandbox script runs, file writes outside `scratch/`,
   and Cloud Frontier LLM token budgets.
5. **Converged ClojureFX (`AtlantaFX` / `JMetro`) & `iNKORE.UI.WPF.Modern` Desktop Controls:**
   Harmonized cross-host desktop controls pairing JavaFX `AtlantaFX` (`:modern`) / `JMetro`
   (`:fluent`) styling with WinUI-grade `iNKORE.UI.WPF.Modern` templates on ClojureCLR WPF:
   `:cloview/collapsible-drawer` / `:ui/expander`, `:ui/number-input` (`Spinner` /
   `NumberBox`), `:ui/tree-view`, `:ui/file-drop-zone`, `:cloview/breadcrumb-bar`,
   `:cloview/command-palette`, `:cloview/diff-preview`, `:cloview/citation-chip`, and native
   pill `ToggleSwitch` rendering for `:ui/switch`.

## 4. Extensions considered and not planned for V1

| Idea | Status | Why |
|---|---|---|
| GTK 4 + GNOME (`Libadwaita`) via JDK Panama FFM (`modules/gtk`) | scheduled post-R (§2.6, decision 110) | Clean `HostOps` fit on JDK 22+/25 (`java-gi`); staged Windows spike -> Linux WSL2/Wayland/X11 -> macOS hardware after §§2.1–2.5 complete. |
| Apple HIG (`:apple`) design system | reserved / planned (decision 110) | Reserved in `cloview.core.theme/design-systems` (`{:status :planned :targets [:macos :ios]}`) until `:fluent`, `:gnome`, `:modern` and `modules/gtk` mature. |
| Avalonia 12 as an opt-in CLR target | Stage 3 evaluation (§2.3) | Under active four-angle architectural evaluation (necessity, code-only feasibility, `HostOps` reuse, dependency cleanliness). WPF remains the primary Windows CLR target. |
| WinUI 3 as the CLR target | deferred | WPF on `net10.0-windows` needs no XAML compiler toolchain and is receiving built-in Fluent improvements (§2.2). Revisit only if WPF becomes a platform liability. |
| WinForms | rejected | no layout model close to the canonical vocabulary (docs/research/02) |
| A web (ClojureScript/DOM) host | not planned | cloview is native-first. The shared `.cljc` would compile, and a DOM adapter would be another host, but it would compete with mature ClojureScript UI libraries. |
| New Flutter / mobile-specific capabilities | frozen at V1 ([`docs/FLUTTER_TARGET.md`](FLUTTER_TARGET.md)) | Early ClojureDart / Flutter parity is complete and preserved on `main` as an opt-in frozen baseline (decision 108); Stage 3+ focuses on JVM (JavaFX) and CLR (WPF) desktop targets. |
| Embedding R in-process | not planned | See R_VISUALIZATION_INTEGRATION.md §2 (UI isolation, GPL linking, per-host bindings). |

## 5. Future / Non-Priority for V1: store packaging

V1 apps are distributed directly: a zip, an installer, a DMG or an AppImage built with
each toolkit's own tools:

- **JavaFX:** `jpackage`;
- **WPF:** `dotnet publish`;
- **Flutter *(opt-in frozen baseline)*:** `flutter build`.

Store submission adds a sandbox, signing and review on top. Nothing in the V1 design
blocks it. The licensing module already separates direct builds from store builds
(LICENSING.md §8), and all file access goes through effects, which is what a sandbox
needs.

Facts below were checked on 2026-10-25; store policies change, so re-check them before
a submission.

### 5.1 Microsoft Store

- **Formats.** MSIX (`.msix`, `.msixbundle`); Microsoft recommends `.msixupload`, which
  bundles the packages with symbols. The Store re-signs MSIX packages, so no own
  certificate is needed
  ([packaging](https://learn.microsoft.com/en-us/windows/msix/package/packaging-uwp-apps),
  [distribution paths](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/choose-distribution-path)).
- **Plain `.msi`/`.exe` installers** are also allowed for non-game apps
  ([Store Policies §10.2.9](https://learn.microsoft.com/windows/uwp/publish/store-policies),
  v7.20). The requirements:
  - a versioned HTTPS URL whose binary never changes;
  - a silent, standalone install;
  - every PE file signed with a certificate from a Microsoft Trusted Root Program CA;
  - updates handled by the publisher.
- **Commerce.** Non-game PC apps "may either use a secure third-party purchase API or the
  Microsoft Store in-product purchase API" (§10.8.1, v7.20, read 2026-10-25). The policy
  does not mention licence keys. Our reading is that a sale through your own shop,
  unlocked with a key, counts as such a third-party purchase; on that reading this is the
  one store where `modules/licensing` applies as is.
- **Per target:**

  | Target | Route |
  |---|---|
  | WPF | [Windows Application Packaging Project](https://learn.microsoft.com/en-in/windows/msix/desktop/vs-package-overview) or [MakeAppx](https://learn.microsoft.com/en-gb/windows/win32/appxpkg/make-appx-package--makeappx-exe-) + SignTool |
  | JavaFX | `jpackage` to MSI (needs WiX), then the [MSIX Packaging Tool](https://learn.microsoft.com/windows/msix/mpt-overview); or submit the signed MSI under §10.2.9 |
  | Flutter *(opt-in)* | [`msix` 3.18.0](https://pub.dev/packages/msix): `dart run msix:create`, with `store: true` signed by the Store |

- **Registration.** Individual developer registration has been free since 10 Sep 2025
  ([Windows blog](https://blogs.windows.com/windowsdeveloper/2025/09/10/free-developer-registration-for-individual-developers-on-microsoft-store/)).

### 5.2 Apple

- **Mac App Store (Guideline 2.4.5).**
  - Apps are sandboxed and "packaged and submitted using technologies provided in Xcode;
    no third-party installers allowed".
  - They may not "require license keys, or implement their own copy protection", and
    they update only through the store
    ([guidelines](https://developer.apple.com/app-store/review/guidelines/)).
  - Features are unlocked with in-app purchase (3.1.1).
- **Package and upload.** Build a signed `.pkg` with `productbuild` + `productsign` (Mac
  Installer Distribution certificate). Upload with Xcode, Transporter, altool or the App
  Store Connect API
  ([upload builds](https://developer.apple.com/help/app-store-connect/manage-builds/upload-builds)).
- **Outside the store** (the V1 route for macOS):
  - Developer ID signing, Hardened Runtime and a secure timestamp, then notarization with
    `notarytool`; altool notarization ended 1 Nov 2023
    ([notarization](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution));
  - own licence keys are fine there.
- **JavaFX on the Mac App Store** is risky:
  - `jpackage --mac-app-store` exists since JDK 17
    ([man page](https://docs.oracle.com/en/java/javase/17/docs/specs/man/jpackage.html)).
    JDK 21's jpackage rejects a Mac App Store runtime that contains `bin/` and asks for
    jlink's `--strip-native-commands` (seen in JDK 21.0.12's jpackage resources).
    Background: [JDK-8286122](https://bugs.openjdk.org/browse/JDK-8286122), "App bundle
    cannot upload to Mac App Store due to info.plist embedded in java exe".
  - Apple rejected an app that bundled JavaFX's `libjfxwebkit` for a non-public symbol
    ([openjfx-dev](https://mail.openjdk.org/pipermail/openjfx-dev/2024-June/047388.html)).
  - jpackage cannot add a TestFlight provisioning profile
    ([JDK-8274346](https://bugs.openjdk.org/browse/JDK-8274346)).
- **Opt-in Flutter builds** (macOS / iOS): see
  [Flutter macOS release](https://docs.flutter.dev/deployment/macos) and
  [Flutter iOS](https://docs.flutter.dev/deployment/ios) if using the frozen Flutter
  baseline.

### 5.3 Linux

- **Flathub.**
  - Apps are built from source with no network during the build, with validated MetaInfo
    and a desktop file.
  - Static permissions stay minimal, and where a portal exists "using the portal becomes
    mandatory"
    ([requirements](https://docs.flathub.org/docs/for-app-authors/requirements)).
  - A file picked through the file-chooser portal is accessible without filesystem
    permissions
    ([Flatpak](https://docs.flatpak.org/en/latest/sandbox-permissions.html)).
  - JavaFX precedent: Cryptomator ships on Flathub with JavaFX
    ([Flathub](https://flathub.org/apps/org.cryptomator.Cryptomator)).
  - Unverified: whether JavaFX's `FileChooser` uses the portal.
- **Snap.** Strict confinement is the default, with access through interfaces; classic
  confinement needs Store approval
  ([Snapcraft](https://snapcraft.io/docs/explanation/security/classic-confinement/index.html)).
- **For cloview,** the `:file/pick` effect (and any future save dialog) should go through
  the portal on Flatpak. Today it uses the toolkit dialogs.

### 5.4 Google Play (opt-in frozen Flutter target)

- **Billing.** Play Billing is required for unlocking "new features not available in the
  free version", except through enrolled programs
  ([policy](https://support.google.com/googleplay/android-developer/answer/9858738)).
  New service fees roll out by region through 30 Sep 2027
  ([fees](https://support.google.com/googleplay/android-developer/answer/16954621)).
- **Outside Play.** Developer verification applies from 30 Sep 2026 in Brazil,
  Indonesia, Singapore and Thailand, and globally in 2027
  ([Android](https://developer.android.com/developer-verification)).

### 5.5 What cloview would add (Stage 4+)

- `bb package:<target>` tasks that wrap `jpackage` and `dotnet publish` + MSIX.
- A `:package` section in `cloview.edn` (app id, publisher, icons, entitlements).
- A store build flag that swaps licence keys for the store's purchase provider.

None of this changes the views, the store or the effects.
