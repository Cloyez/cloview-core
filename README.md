# cloview-core

**Write the app once, in Clojure, as data. Run it as a real native desktop app.**

cloview is a declarative UI and application layer written in `.cljc`, rendered natively on
desktop without bundling a browser for ordinary controls. This repository, **cloview-core**,
is the framework: host adapters, universal design systems, the polyglot bridge to workers in
other languages, offline licensing, and the `bb init` project initializer. Production-style
reference applications and the showcase gallery live in the companion MIT-licensed repository
[cloview-examples].

| Host | Language runtime | Native UI | Module |
|---|---|---|---|
| JVM · JavaFX | Clojure 1.12 | JavaFX, through [cljfx](https://github.com/cljfx/cljfx) (Windows, macOS, Linux) | `modules/javafx` |
| CLR · WPF | ClojureCLR 1.12.6 | WPF on `.NET 10` (Windows 10 / 11) | `modules/wpf` |

**Opt-in, feature-frozen target — Flutter (ClojureDart):** `modules/flutter` preserves full V1
parity (`core`, `fx`, desktop `bridge`, `licensing`, `bb init --target flutter`, `greeter`,
`fitness`, and `quant`) and stays green on `main`, while Stage 3+ development targets
**JVM (JavaFX)** and **CLR (WPF)**. Details and commands: [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md).

## The problem

Small teams and solo developers building a **desktop tool** hit two walls:

- **Native toolkits are deep, separate investments.** JavaFX brings FXML, CSS dialects, and its
  scene graph; WPF brings XAML and dependency properties on Windows only. Skills learned on
  one toolkit transfer poorly when platform requirements shift.
- **Electron moves the cost into footprint and stack complexity.** An empty Windows x64
  Electron build ships ~385 MB on disk and ~279 MB of process RAM
  ([benchmark](https://github.com/Elanis/web-to-desktop-framework-comparison)), plus a full
  JS bundler, frontend state stack, and main/renderer IPC layer.

## Who cloview is for

1. **One-person companies and indie developers** who want a crisp, native desktop product
   without maintaining a web-frontend stack.
2. **Technical professionals, researchers, and learners** building domain workbenches,
   internal utilities, quantitative terminals, or local AI/knowledge tools.
3. **Polyglot domain applications** whose heavy computation or plotting lives in Clojure /
   Scicloj, R, Python, Java, or C#/.NET while the UI must feel fast and native.

## Philosophy

- **One declarative frontend, native execution.** Views are pure `.cljc` functions returning
  hiccup data; each host renders real native controls.
- **An escape hatch, not a cage.** `:ui/native`, `:ui/interactive-plot` (60-120 fps Canvas
  overlays), and `:ui/webview` (bidirectional `window.cloview` islands) drop down cleanly when
  specialized rendering is needed.
- **Pragmatic semantic equivalence.** Identical state, layout rules (`effective-grow`), and
  events across hosts, using native fonts and toolkit ergonomics rather than pixel cloning.
- **AI-native verification.** Tags (`cloview.core.tree/all-tags`), events, and effects are
  inspectable data checked statically by `clj -M:static-check` before a window ever opens.
- **Your logic, where it fits.** Keep logic in `.cljc` in-process (Mode A), or drive decoupled
  workers in any language over JSON-RPC 2.0 stdio ([Mode B](docs/POLYGLOT_BACKEND_ARCHITECTURE.md)).

## Quick tour

```clojure
(def store (st/create-store {:db {:name "" :greeting nil}}))

(def handlers
  {:events-db {:app/set-name (fn [db [_ s]] (assoc db :name s))
               :app/greet    (fn [db _] (assoc db :greeting (str "Hello, " (:name db) "!")))}})

(defn register! [] (components/register!) (st/register-handlers! handlers))

(defn root [db]
  [:ui/column {:gap 8 :style {:padding 16}}
   [:ui/text-input {:value (:name db) :placeholder "Your name" :on-change [:app/set-name]}]
   [:ui/button {:label "Greet" :variant :primary :disabled? (empty? (:name db)) :on-press [:app/greet]}]
   (when-some [g (:greeting db)] [:ui/text {:key :greeting :test-id "greeting" :text g}])])
```

| Tier | Representative Tags & Modules |
|---|---|
| Layout (`v1-tags`) | `:ui/column`, `:ui/row`, `:ui/grid` (`{:fr w}`), `:ui/wrap`, `:ui/scroll`, `:ui/box`, `:ui/align`, `:ui/spacer` |
| Controls & Shell (`v1-tags`) | `:ui/text`, `:ui/button` (`:variant`), `:ui/text-input`, `:ui/checkbox`, `:ui/switch`, `:ui/toggle`, `:ui/select`, `:ui/image` (`:on-error`), `:ui/split-view`, `:ui/tabs` / `:ui/tab`, `:ui/modal`, `:ui/native` |
| Desktop Extended (`desktop-tags`) | `:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`, `:ui/interactive-plot` (Tier 1 60-120 fps Canvas), `:ui/webview` (Tier 2 `window.cloview`) |
| Design, Plot & Licensing Composites | `cloview.core.components` (`card`, `stat-card`, `badge`, `callout`, `chip-group`, `month-grid`, `header-bar`, `view-switcher`, `preference-group`, `action-row`), `cloview.bridge.plot` / `plot-r`, `cloview.licensing` |
| Stage 4 Pre-Allocated *(Planned)* | `:ui/markdown-view` (hybrid Markdown+HTML), `:ui/stream-view` + `cloview.core.stream`, `:cloview/task-steps`, `:cloview/approval-banner`, converged `AtlantaFX`/`JMetro` + `iNKORE.UI.WPF.Modern` controls |

> **Full Developer Guides:** See **[`docs/DEVELOPER_MANUAL.md`](docs/DEVELOPER_MANUAL.md)** for
> architecture, built-in `:fx` effects, Mode B polyglot guides (`Scicloj`, `R`, `Python`,
> `Java`, `.NET`), 3-chart synchronized zoom, and `memo-view` `O(1)` responsiveness patterns,
> and **[`docs/COMPONENTS.md`](docs/COMPONENTS.md)** for the complete component reference.

## Choosing your Target Host, OS and Design System

[![Launch Live Target Selector & AI Prompt Builder](docs/assets/selector-badge.svg)](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)

```mermaid
flowchart TD
  Start["What platforms and visual style do you need?"] --> WinOnly{"Windows-only desktop?"}
  WinOnly -- "Yes (.NET 10 / Windows 11)" --> WPF["ClojureCLR · WPF (modules/wpf)
Default: built-in WPF Fluent ThemeMode
Advanced: :design :fluent / :gnome / :modern"]
  WinOnly -- "No: Windows + Linux + macOS" --> CrossLook{"Preferred cross-platform UI?"}
  CrossLook -- "Stock cross-platform or Web / GitHub Primer" --> JFX["Clojure/JVM · JavaFX (modules/javafx)
Default: native JavaFX Modena
Opt-in: :design :modern / :fluent / :gnome or :stylesheets"]
  CrossLook -- "Linux / GNOME HIG first" --> HIG["JavaFX today (:design :gnome + HIG composites)
Future reference host: JDK Panama · GTK 4 / Libadwaita (modules/gtk)"]
  Start --> Mobile{"Frozen V1 AOT / mobile baseline?"}
  Mobile -- "Opt-in only" --> FL["ClojureDart · Flutter (modules/flutter, frozen at V1)"]
```

### Per-host default theme vs opt-in universal design systems

Each Target Host keeps its native toolkit theme by default, while `cloview.core.theme`
provides three active universal design systems (`:fluent`, `:gnome`, `:modern`, each in
`:light` and `:dark`) plus `:apple` reserved as `:planned`:

1. **ClojureCLR · WPF (`modules/wpf`, Windows-only):** enables built-in `.NET 9 / .NET 10`
   `PresentationFramework.Fluent` `ThemeMode` by default (`:fluent? true`; opt out with
   `:fluent? false` or `--no-fluent`), plus opt-in `:design :fluent | :gnome | :modern`
   (`iNKORE.UI.WPF.Modern` templates scheduled in Stage 4).
2. **Clojure/JVM · JavaFX (`modules/javafx`, Windows / Linux / macOS):** defaults to stock
   JavaFX **`Modena`** with zero unrequested CSS overrides; opt into
   `:design :fluent | :gnome | :modern` (`:theme :light | :dark`) or custom `:stylesheets`.
3. **JDK Panama · GTK 4 + GNOME (`Libadwaita`, `modules/gtk` — planned):** future reference
   `:gnome` HIG host (non-HIG themes on Libadwaita are best-effort). Today, `:design :gnome`
   and Cloview's HIG composites run portably on JavaFX and WPF.
4. **Apple HIG (`:apple` — reserved / planned):** reserved in `cloview.core.theme/design-systems`
   for future dedicated macOS / iOS work.

### Target Host × OS × Design System matrix

<table>
  <thead>
    <tr>
      <th>Target Host</th>
      <th>Supported OSes</th>
      <th>Out-of-the-Box Default</th>
      <th>Universal Design Systems (<code>:design</code>)</th>
      <th>Underlying Stack &amp; Status</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><strong>Clojure/JVM · JavaFX</strong><br/><sub><code>modules/javafx</code></sub></td>
      <td>Windows, Linux, macOS</td>
      <td><strong>Native <code>Modena</code></strong><br/><sub>(no CSS override unless requested)</sub></td>
      <td>
        Opt-in: <code>:modern</code> (GitHub Primer / AtlantaFX), <code>:fluent</code> (planned JMetro ref), <code>:gnome</code> (Adwaita HIG), or custom <code>:stylesheets</code>
      </td>
      <td>Clojure 1.12 + <code>cljfx</code> (JDK 21+ recommended)<br/><strong>Active primary</strong></td>
    </tr>
    <tr>
      <td><strong>ClojureCLR · WPF</strong><br/><sub><code>modules/wpf</code></sub></td>
      <td>Windows 10 / 11</td>
      <td><strong>Built-in WPF Fluent</strong><br/><sub>(<code>ThemeMode</code>; opt-out <code>--no-fluent</code>)</sub></td>
      <td>
        <code>:fluent</code> (default; <code>iNKORE.UI.WPF.Modern</code> scheduled in Stage 4), opt-in <code>:modern</code>, <code>:gnome</code>
      </td>
      <td>ClojureCLR 1.12.6 + <code>CloViewHost</code> (<code>.NET 10</code>, 9/8 fallback)<br/><strong>Active primary</strong></td>
    </tr>
    <tr>
      <td><strong>JDK Panama · GTK 4 / GNOME</strong><br/><sub><code>modules/gtk</code></sub></td>
      <td>Linux, Windows, macOS<br/><sub>(staged: Win -&gt; Linux -&gt; macOS)</sub></td>
      <td><strong>GNOME <code>HIG</code></strong><br/><sub>(native <code>Libadwaita</code>)</sub></td>
      <td>
        <code>:gnome</code> (reference host); <code>:modern</code> &amp; <code>:fluent</code> best-effort (may need manual app refinement)
      </td>
      <td>JDK 22+/25 Panama FFM (<code>java-gi</code>) + <code>HostOps</code><br/><strong>Planned</strong></td>
    </tr>
    <tr>
      <td><strong>ClojureDart · Flutter</strong><br/><sub><code>modules/flutter</code></sub></td>
      <td>Windows, Linux, macOS, Android, iOS</td>
      <td>Material 3 V1 adapters</td>
      <td>V1 canonical <code>:style</code> subset only (no Stage 3+ <code>desktop-tags</code>)</td>
      <td>Flutter &ge; 3.35 + ClojureDart <code>0.9.20261002</code><br/><strong>Opt-in, frozen at V1</strong></td>
    </tr>
  </tbody>
</table>

### Interactive Selector & AI Prompt Builder

Compare target hosts, preview live `:fluent` / `:gnome` / `:modern` Light & Dark colour tokens,
and generate ready-to-paste `bb init` commands, entry points, and localized AI prompts
(**Workflow 1: Vibe-Coding 4-Question Interview** and **Workflow 2: Power-User Stack Constraint
Block**) in English, Français, 简体中文, 繁體中文(香港), and 繁體中文(台灣):

- **In browser:** **[Launch Live Target Selector & AI Prompt Builder](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)**
- **Offline:** open **[`docs/selector.html`](docs/selector.html)** directly in any browser (zero external requests)
- **Copy-pasteable Markdown prompts & Presets A-D:** **[`docs/DEVELOPER_MANUAL.md` Part 4](docs/DEVELOPER_MANUAL.md#44-ai-prompt-builder-reference-workflows-1--2--stack-presets-a-d)**

## Start a project

<a id="requirements"></a>
From a `cloview-core` checkout with [babashka](https://babashka.org) (or `clojure -M:init` without babashka):

```bash
bb init ../notes-app                                   # JavaFX, Mode A .cljc (defaults)
bb init ../notes-app --target wpf                      # WPF (ClojureCLR) as primary target
bb init ../engine-app --logic backend --backend java   # Mode B: GUI + Java backend (or csharp)
bb init ../pro-app --with licensing                    # adds offline ES256 modules/licensing

cd ../notes-app
bb test            # fast headless shared tests on the JVM
bb dev             # launch interactive window on your primary target
bb target:add wpf  # add a second desktop target later when preparing a release
```

| Generated Path | Content |
|---|---|
| `cloview.edn` | Project manifest: app name, `:targets {:primary ... :enabled [...]}`, logic mode, modules |
| `shared/` | 85-90%+ of the app: immutable store, pure handlers (`register!`), effects, views, and tests |
| `javafx/` or `wpf/` | Thin host entry point (only the chosen primary target at first; `wpf/host` holds `CloViewHost`) |
| `backend/` | Mode B only: `backend-manifest.json` and a working `cloview-bridge/1` backend |
| `bb.edn`, `bb/` | Project tasks (`bb tasks` lists all tasks; yours to customize) |

> **Single-Primary-Target Tip:** Develop and iterate on **one** primary GUI target (`javafx` or
> `wpf`) day-to-day; enable a second target with `bb target:add` only at release time. For
> manual `:local/root` / `:git/url` `:deps/root` coordinates, `CloViewHost` setup without
> `bb init`, and full JDK / .NET 10 / R / Python toolchain requirements, see
> **[`docs/DEVELOPER_MANUAL.md` Part 4](docs/DEVELOPER_MANUAL.md#part-4--manual-module-dependencies-without-bb-init-portability-rules-toolchains--ai-prompt-builder-reference)**.

## Featured Success Stories & Showcase

Runnable reference applications live in **[cloview-examples]** under the **MIT license** —
copying patterns or whole modules into commercial or open-source projects is welcome.

| App | What it shows | Hosts | Where |
|---|---|---|---|
| **Fitness** (flagship Mode A) | 5-tab workout tracker (~90% shared `.cljc`): keyed lists, multi-select filter chips, plan builder, heart-rate import, month calendar, and `:ui/native` anatomy heatmap/charts verified against 37 frozen business oracles | JavaFX, WPF (+ frozen Flutter) | [`apps/fitness`][fitness] (MIT) |
| **Quant** (Mode B + Licensing) | Quantitative simulation desk pairing a single-file Java JSON-RPC 2.0 engine (`$/progress`, `$/stream` Monte Carlo batches, cancellation) with metered 3-use trials and offline ES256 feature unlock (`cloview.licensing`) | JavaFX, WPF (+ frozen Flutter) | [`apps/quant`][quant] (MIT) |
| **Analytics** (Mode B Polyglot) | Live-switchable **R** (`ggplot2` + `plotly`), **Scicloj** (`Kindly` Vega-Lite + Java2D), and **Python 3** workers (`:backend/stop` single-process switching), Tier 1 60-120 fps `:ui/interactive-plot` brushing linked to KPIs & OLS regression, and Tier 2 `:ui/webview` islands | JavaFX, WPF | [`apps/analytics`][analytics] (MIT) |
| **Fund** (Quant Signals & Synced Zoom) | Zero-lookahead 8-step fund/ETF signal engine across **Scicloj**, **R**, and **Python 3**, **3-chart synchronized X-axis date-range zooming** (`:ui/interactive-plot` aligned `coordmap`s + 3-row shared-X `:ui/webview`), CN (Eastmoney/DayFund/`fundgz`) & Global (Yahoo/Stooq) crawlers, and CSV desk | JavaFX, WPF | [`apps/fund`][fund] (MIT) |
| **Greeter** | Minimal complete app plus a kitchen sink of every canonical tag; CI and Windows harness smoke target | JavaFX, WPF (+ frozen Flutter) | [`examples/greeter`](examples/greeter) (EPL-2.0 OR GPL-2.0-or-later) |

Built something with cloview? Add it to the community gallery in
[`cloview-examples/showcase/`](https://github.com/echojustus/cloview-examples/tree/main/showcase).

## Documentation map

| Document | What it covers |
|---|---|
| **[`docs/DEVELOPER_MANUAL.md`](docs/DEVELOPER_MANUAL.md)** | **Start here:** `apps/analytics` & `apps/fund` walkthroughs, Mode A & Mode B polyglot guide, store/effects architecture, `memo-view` responsiveness cookbook, manual deps, requirements, and AI Prompt Builder presets |
| **[`docs/COMPONENTS.md`](docs/COMPONENTS.md)** | **Component reference:** every layout container, control, desktop primitive (`:ui/interactive-plot`, `:ui/webview`), design/plot/licensing composite, and Stage 4 pre-allocated component contract |
| [`docs/selector.html`](docs/selector.html) | Standalone 5-locale (`en`, `fr`, `zh-CN`, `zh-HK`, `zh-TW`) Target Host × OS × Design System configurator & AI Prompt Builder ([live preview](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)) |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | Core architecture, reconciler design, vocabulary invariants, portability rules, and verification structure |
| [`docs/POLYGLOT_BACKEND_ARCHITECTURE.md`](docs/POLYGLOT_BACKEND_ARCHITECTURE.md) | Mode A vs Mode B, `cloview-bridge/1` JSON-RPC 2.0 wire specification, manifests, and process lifecycle |
| [`docs/R_VISUALIZATION_INTEGRATION.md`](docs/R_VISUALIZATION_INTEGRATION.md) | Mode B & R visualization (`cloview.bridge.plot`, `cloview.bridge.plot-r`), Tier 1 `coordmap` overlays, Tier 2 `htmlwidgets`, and portable R packaging |
| [`docs/LICENSING.md`](docs/LICENSING.md) | Feature gates, tamper-sealed metered trials, offline ES256 keys, device codes, and store rules |
| [`docs/ROADMAP_AND_EXTENSIONS.md`](docs/ROADMAP_AND_EXTENSIONS.md) | Shipped Stage 3 baseline, Stage 4 rich-document/streaming/agentic component roadmap, host evaluations, and store packaging |
| [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md) | Opt-in, feature-frozen V1 Flutter (ClojureDart) target: scope, rationale, and commands |
| [`docs/STAGE_2_2_DECISIONS.md`](docs/STAGE_2_2_DECISIONS.md) | Architectural decision log across Stages 2-2, 2-2b, and Stage 3+ |
| [`docs/STAGE_2_1_DESIGN.md`](docs/STAGE_2_1_DESIGN.md) | `CloViewHost` C# bootstrap, `HostOps` headless reconciler, and controlled text input invariants |
| [`docs/DEVELOPMENT_WORKFLOW.md`](docs/DEVELOPMENT_WORKFLOW.md) | Collaboration workflow across CI, operator agents, Claude Code, and repository maintainers |
| [`VERIFY_ON_WINDOWS.md`](VERIFY_ON_WINDOWS.md) | Running the Windows desktop + polyglot verification harness (`docs/WINDOWS_VERIFICATION_REPORT.md`) |

## Repository layout

```
cloview-core/
├── deps.edn  bb.edn          JVM aliases and babashka tasks (bb tasks lists them)
├── modules/
│   ├── core/       .cljc     tree, store, reconcile (HostOps + keyed reconciler + MockHostOps),
│   │                         style, theme, color, components, plot, order, memo, text
│   ├── fx/         .cljc     effect runners for JVM and CLR (+ frozen Dart), CSV/JSON codec
│   ├── javafx/     .clj      cljfx translation, lifecycles, theme CSS, plot_canvas, webview, app shell
│   ├── wpf/        .cljr     WPF HostOps, Dispatcher, GIF, plot_canvas, WebView2, app shell
│   │   └── host-template/    CloViewHost.csproj + Program.cs ([STAThread] C# host)
│   ├── flutter/    .cljd     Flutter adapters and app shell (opt-in, feature-frozen; docs/FLUTTER_TARGET.md)
│   ├── bridge/     .cljc     Mode B: protocol, manifest, client, launcher, loopback, plot & plot-r
│   │   └── backends/         reference backends: Java, C#, R (+ Dart)
│   └── licensing/  .cljc     gates, trials, ES256 licence keys, device codes, unlock dialog
│       └── tool/             the seller's key tool (keygen / issue / inspect), JVM only
├── starter/                  bb init: project generator and templates
├── examples/greeter/         minimal smoke app + kitchen sink on JavaFX and WPF (+ frozen Flutter)
├── verify/                   run-windows-checks.ps1, static_check.clj, portable test runner, bb tasks
├── ops/                      operator job tickets, result recorder, CI summary, bootstrap prompts
├── docs/                     manuals, component catalog, architecture, contracts, topic records
├── CLAUDE.md  AGENTS.md      instructions for Claude Code (developer) and operator agents
├── LICENSE                   EPL-2.0, with GPL-2.0-or-later as a Secondary License
└── VERIFY_ON_WINDOWS.md
```

## License

© 2026 EchoJustus (Jiapeng Ji)

The whole of cloview-core is licensed under the [Eclipse Public License 2.0](LICENSE),
with the **GNU General Public License, version 2 or (at your option) any later version,
as a Secondary License**. In SPDX terms: `EPL-2.0 OR GPL-2.0-or-later`. The filled-in
Exhibit A at the end of [`LICENSE`](LICENSE) designates the secondary licence; its notice
reads:

> "This Source Code may also be made available under the following Secondary Licenses
> when the conditions for such availability set forth in the Eclipse Public License,
> v. 2.0 are satisfied: GNU General Public License as published by the Free Software
> Foundation, either version 2 of the License, or (at your option) any later version."

The framework's Clojure, PowerShell and Python sources also carry the line
`SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later`. The files that `bb init` copies
into new projects (the starter templates, the WPF host template and the reference
backends) are under the same licence without a per-file line. The arrangement follows
the Clojure ecosystem's pattern: Leiningen writes an EPL-2.0 Exhibit A notice naming
GPL-2.0-or-later into every new project. Leiningen's notice also adds the GNU Classpath
Exception; this one does not (see the GPL route below).

Two routes, in short (a summary, not legal advice):

- **Commercial and closed-source applications: EPL-2.0, the default.** The EPL is a weak
  copyleft at the file level: your own files can stay closed and use any licence. When
  you distribute your app, cloview-core's files, with any changes you made to them, must
  stay available as source under the EPL, and your app must say where to get it (EPL-2.0
  §3.1). Each contributor also grants an express patent licence. One caveat: a file that
  `bb init` generated from a template is a modified copy of cloview-core's file, so it
  falls under the same rule (open question 15 in the decision record).
- **GPL projects: the Secondary License.** The EPL alone is not compatible with the GPL.
  Because of the Exhibit A notice, cloview-core may be distributed under the GPL,
  version 2 or later, when it is combined with GPL-licensed code (EPL-2.0 §3.2 and
  Exhibit A). The Clojure runtimes themselves (Clojure, ClojureCLR, ClojureDart) are
  under EPL-1.0, which the FSF considers incompatible with the GPL, and this notice adds
  no permission to link with them. That kind of permission is what Leiningen's Classpath
  Exception adds (open question 16 in the decision record).

The example apps and the showcase are in [cloview-examples] under the MIT licence, which
covers that repository's code only, so their code can be copied freely.

---

## Project status, roadmap & maintainer / AI notes

### Current Stage 3 -> Stage 4 verification & shipped capabilities

- **Status:** Stage 3 desktop core verified across Linux CI and Windows 11, advancing into
  Stage 4 rich-document, high-frequency streaming, and agentic desktop components (APIs may
  still evolve prior to the first tagged public release).
- **Verified desktop hosts (`JavaFX` on Clojure/JVM & `WPF` on ClojureCLR):**
  - Portable unit suites, off-screen JavaFX & WPF GUI smokes, `Fitness` (37/37 business
    oracles), `Quant` (Java Mode B + ES256 licensing), `Analytics` (R / Scicloj / Python live
    switching + Tier 1 & Tier 2 interactive plots), and `Fund` (zero-lookahead quant oracle +
    3-chart synchronized X-axis zoom + CN/Global crawlers);
  - Frozen V1 Flutter (`modules/flutter`): `greeter`, `fitness` (47 Dart tests + 37 oracles),
    and `quant` verified on Windows ([`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md)).
- **Shipped capabilities:** `bb init` starter & `bb target:add`; universal design systems
  (`:fluent`, `:gnome`, `:modern` in `:light`/`:dark`); `modules/bridge` (`cloview-bridge/1`);
  language-agnostic Mode B visualization (`cloview.bridge.plot`) + R companion
  (`cloview.bridge.plot-r`) across `:ui/interactive-plot` (60-120 fps native Canvas) and
  `:ui/webview` (`window.cloview`); `O(1)` `cloview.core.memo/memo-view` subtree fast-path,
  `120 Hz` JavaFX pulse, and Scene CSS `.cloview-btn-*` button variants; and offline ES256
  `modules/licensing`.
- **Next roadmap tracks ([`docs/ROADMAP_AND_EXTENSIONS.md`](docs/ROADMAP_AND_EXTENSIONS.md)):**
  Stage 4 pre-allocated components (`:ui/markdown-view`, `:ui/stream-view` +
  `cloview.core.stream`, `:cloview/task-steps`, `:cloview/approval-banner`, converged
  `AtlantaFX`/`JMetro` + `iNKORE.UI.WPF.Modern` controls) paired with `apps/nexus` in
  `cloview-examples`, Avalonia 12 architectural evaluation, and post-Stage-4 JDK Panama
  GTK 4 / `Libadwaita` (`modules/gtk`).

### Working on cloview itself

```bash
clj -M:test                          # JVM unit tests: portable suites, key tool, starter, cljfx, static_check
clj -M:static-check                  # var/arity, architecture, and cross-host portability checks (5 passes)
clj -M:smoke-javafx                  # off-screen JavaFX smoke -> verify/out/03-jvm-cljfx-smoke.json
clj -M:run-javafx                    # interactive Greeter + kitchen sink on JavaFX
clj -M:license keygen --kid 2026-1   # seller ES256 licence signing keys (docs/LICENSING.md §9)
```

With babashka, `bb tasks` also exposes `bb test:clr`, `bb smoke:wpf`, and `bb run:wpf`. On
Windows, run the full desktop verification harness with:

```powershell
powershell -ExecutionPolicy Bypass -File .\verify\run-windows-checks.ps1 -SkipFlutter
```

### Repository rules for maintainers and AI sessions

Claude Code reads [`CLAUDE.md`](CLAUDE.md); operator agents executing job tickets read
[`AGENTS.md`](AGENTS.md). Collaboration and commit-delivery rules (sessions leave edits clean
on disk and never commit or push directly): [`docs/DEVELOPMENT_WORKFLOW.md`](docs/DEVELOPMENT_WORKFLOW.md),
[`docs/DELIVERY_DESIGN.md`](docs/DELIVERY_DESIGN.md), and [`docs/COLLABORATION.md`](docs/COLLABORATION.md).

- **Portability invariants (`docs/ARCHITECTURE.md` §6, `docs/DEVELOPER_MANUAL.md` §4.2):**
  no `compare-and-set!` with literal values (use `swap-vals!`), ordinal string comparison via
  `cloview.core.order`, no `str` on doubles in UI/JSON, ASCII identifier case helpers via
  `cloview.core.text`, and no type hints on value-type `struct` locals in `.cljr`. Frozen V1
  modules (`core`, `fx`, `flutter`, `bridge`, `licensing`), `starter/templates`, and
  `examples/greeter` additionally obey ClojureDart symbol/reader-conditional checks
  (`verify/cljd/cljd-publics.edn`).
- **Required green checks:** `clj -M:test`, `clj -M:static-check`, and `clj -M:smoke-javafx`
  (plus `bb test:clr` and `bb smoke:wpf` on Windows, and `cloview-examples` suites when
  touching public module APIs).
- **Deliberate license boundary:** `cloview-core` is `EPL-2.0 OR GPL-2.0-or-later`;
  `cloview-examples` is `MIT`. Never copy EPL/GPL headers into `cloview-examples` or
  harmonize the two licenses.

[cloview-examples]: https://github.com/echojustus/cloview-examples
[fitness]: https://github.com/echojustus/cloview-examples/tree/main/apps/fitness
[quant]: https://github.com/echojustus/cloview-examples/tree/main/apps/quant
[analytics]: https://github.com/echojustus/cloview-examples/tree/main/apps/analytics
[fund]: https://github.com/echojustus/cloview-examples/tree/main/apps/fund
