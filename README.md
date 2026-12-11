# cloview-core

**Write the app once, in Clojure, as data. Run it as a real native desktop app.**

**English** | [繁體中文](README.zh-Hant.md) | [简体中文](README.zh-Hans.md)

**[Official Manual](https://cloyez.github.io/cloview-core/)** | **[Host Selector & AI Prompt Builder](https://cloyez.github.io/cloview-core/selector.html)** | **[Support Page](https://cloyez.github.io/_sites/cloview/)** | **[Examples (MIT)][cloview-examples]**

cloview is a declarative UI and application layer written in `.cljc`, rendered natively on
desktop without bundling a browser for ordinary controls. This repository, **cloview-core**,
is the framework: host adapters, universal design systems, native internationalization,
high-frequency streaming views, interactive plots, the polyglot bridge to workers in other
languages, offline licensing, and the `bb init` project initializer. Production-style
reference applications and the showcase gallery live in the companion MIT-licensed repository
[cloview-examples].

| Host | Language runtime | Native UI | Module |
|---|---|---|---|
| JVM · JavaFX | Clojure 1.12 | JavaFX, through [cljfx](https://github.com/cljfx/cljfx) (Windows, macOS, Linux) | `modules/javafx` |
| CLR · WPF | ClojureCLR 1.12.6 | WPF on `.NET 10` (Windows 10 / 11) | `modules/wpf` |

**Optional feature-frozen target — Flutter (ClojureDart):** `modules/flutter` covers core
controls, standard host effects, the Mode B desktop bridge, offline licensing,
`bb init --target flutter`, `greeter`, `fitness`, and `quant`, and stays green on `main`;
active desktop feature development focuses on **JVM (JavaFX)** and **CLR (WPF)**. Details and
commands: **[Flutter Baseline Reference](https://cloyez.github.io/cloview-core/pages/ref-flutter/)**
([`docs/02.Reference/60.flutter-baseline.md`](docs/02.Reference/60.flutter-baseline.md)).

## Strategic Desktop Architecture: Why Cloview, and Which Target Host?

Electron, WPF, and JavaFX are not "good versus bad" stacks — they answer **"whose resources pay
for whose efficiency"** differently:

- **Electron (Chromium + Node.js)** trades end-user RAM, disk, and battery for peak Day-1 Web R&D
  velocity, unbounded CSS expressiveness, and Web/Desktop code sharing.
- **WPF (`.NET` / ClojureCLR)** trades macOS and Linux reach for peak Windows native integration,
  sub-second startup, minimal resident memory (`40-120 MB`), and zero-JVM enterprise intranet
  compliance.
- **JavaFX (`JVM` / `cljfx`)** sits in the strategic middle: genuine non-Chromium cross-platform
  reach across Windows, Linux, and macOS (`100-220 MB` RAM) backed by the full JVM compute
  ecosystem.

Before writing code, every desktop builder faces two sequential architectural decisions.

### Decision 1: Chromium (`Electron`) vs. Non-Chromium Native (`Cloview`)

#### Tension 1 — For Developers: Day-1 UI Velocity vs. Where the Engineering Pain Lives

- **Electron's difficulty inflection arrives late, in the "engineering periphery".** Nothing beats
  Web HTML/CSS (`Flexbox`, `Grid`, `Tailwind`), Chrome DevTools, HMR, and LLM first-pass Web UI
  generation on Day 1. The friction compounds as the desktop tool matures: installer packaging and
  OS code signing, asynchronous main/renderer IPC serialization, native C/C++ addon rebuilds
  (`node-gyp` / N-API), frequent Chromium CVE security upgrades, and multi-process memory-leak
  governance.
- **Stock WPF and JavaFX invert that curve — pain concentrates in "UI expression itself".**
  In-process OS, file-system, and compute access is effortless, whereas authoring modern interfaces
  traditionally demands verbose XAML `ControlTemplate` boilerplate or JavaFX `-fx-*` CSS subsets,
  `Skin` overrides, and 60 Hz pulse defaults. **Cloview is built specifically to compress this
  native UI tax**: you write pure `.cljc` hiccup data once, backed by built-in `:fluent` /
  `:gnome` / `:modern` design systems, `120 Hz` frame pacing, and `O(1)` `memo-view` subtree
  fast-paths.

#### Tension 2 — For Users: High-Net-Worth Core Hubs vs. The `40-200 MB` Utility Paradox

- **Users gladly fund RAM for all-day core productivity hubs.** For flagship environments where
  knowledge workers live all day — **Google Antigravity**, **Claude**, **VS Code**, **GitHub
  Desktop**, **RemNote** — spending `300-800+ MB` of RAM is a fair trade, and Chromium's 120 Hz
  GPU compositor feels silky smooth.
- **Yet no user wants 5-8 extra Electron helpers devouring their machine.** Look at a realistic
  power-user desktop baseline today: **Google Antigravity** resident in the background, **2+ heavy
  creative or engineering suites** (Adobe Creative Cloud, Visual Studio / JetBrains), **Chrome
  with 50+ open tabs**, **2+ Electron messengers** (Slack, WeChat, Telegram), plus daily calendar,
  notes, meeting, and office suites. An empty Windows x64 Electron build already starts near
  ~385 MB on disk and ~279 MB of process RAM
  ([benchmark](https://github.com/Elanis/web-to-desktop-framework-comparison)).
- **The counter-intuitive product truth:** for **single-purpose, domain-focused, or intermittent
  utilities**, users hold an unspoken rule — *given the same functional result, do not consume
  200+ MB of disk and 200-500 MB of idle RAM*. Staying inside **`40-200 MB` RAM** keeps your
  product inside the user's **zero-friction comfort and retention zone**.

![Chromium vs Non-Chromium Native Trade-off Matrix](docs/assets/tradeoff-chromium-vs-native-en.svg)

> [!IMPORTANT]
> **Trade-off Verdict 1 — Should You Choose Electron or a Non-Chromium Native Host?**
>
> **Choose Electron without hesitation if ANY of these three hold:**
> 1. You depend heavily on rich Web UI component libraries, consumer-grade Web animations, or
>    shared Web SaaS + Desktop frontend code;
> 2. Your primary team or career accumulation is Web frontend and you have no long-term reason to
>    invest in JVM, C#/.NET, or native Windows stacks;
> 3. You are shipping a short-lived prototype, coursework, or visual showcase with zero end-user
>    retention pressure and recipients insensitive to bundle size (subject only to submission or
>    attachment size limits).
>
> **Confront the memory-budget constraint — and choose a Non-Chromium Native Host — when NONE of
> the three apply:** ask honestly whether your tool's feature scope and brand pull justify a
> `200-500 MB` resident tax on a machine already running Antigravity, Adobe/Visual Studio, 50+
> Chrome tabs, and 2+ Electron IMs — or whether delivering the exact same capability in
> **`40-200 MB`** eliminates user adoption resistance altogether.

---

### Decision 2: Beyond Chromium — `Clojure/JVM · JavaFX` vs. `ClojureCLR · WPF`

Choosing a non-Chromium host accepts bounded UI chrome compared to full Web CSS in exchange for
**reliable domain outcomes, high data density, native responsiveness, and lightweight delivery**.

| Dimension | Electron (Chromium + Node.js) | WPF (`.NET 10` / ClojureCLR) | JavaFX (`JVM 21+` / `cljfx`) |
|---|---|---|---|
| **DX · UI Expression** | Unbounded HTML/CSS (`Flexbox` / `Grid` / Web ecosystems); Chrome DevTools + HMR | Stock XAML templates are heavy; Cloview maps `.cljc` data directly to built-in `.NET 10` Fluent `ThemeMode` + `:design` tokens | Stock `-fx-*` CSS subset is bounded; Cloview maps `.cljc` data to native `Modena` or `:modern` / `:fluent` / `:gnome` |
| **DX · Local OS & Compute Interop** | Main/renderer async IPC + `node-gyp` / N-API native addon friction | Zero-copy in-process `.NET`, Win32, COM/Excel, `System.IO` + Cloview Mode B stdio bridge | Zero-copy in-process JVM / Scicloj ecosystem + Cloview Mode B stdio bridge |
| **DX · AI & Vibe-Coding Ergonomics** | Highest raw Web UI pass rate, but DIY IPC, plot canvases, and desktop periphery | Static tag/event verification (`clj -M:static-check`) + turnkey Mode B, synced plots, `WebView2`, and ES256 licensing | Identical `.cljc` vocabulary (`clj -M:static-check`) + turnkey Mode B, synced plots, `WebView`, and ES256 licensing |
| **UX · Bundle Size & Cold Start** | `150-385 MB` installer; multi-process browser cold start | `5-75 MB` (framework-dependent `.NET` to self-contained); `< 1 s` cold start | `60-130 MB` self-contained `jpackage` image; `1-2.5 s` cold start |
| **UX · Idle / Typical RAM** | `200-500+ MB` baseline (grows across renderer/helper processes) | **`40-120 MB`** (lowest resident footprint on Windows) | **`100-220 MB`** (predictable JVM working set) |
| **UX · Frame Pacing & Text / IME** | Silky 120 Hz Chromium GPU compositor; mature global IME | DirectX / Milcore composition, ClearType sub-pixel text, rock-solid Windows CJK IME | Cloview raises JavaFX pulse to `120 Hz` + `O(1)` `memo-view` + native Canvas plot overlays |
| **Enterprise · Talent & Reuse ROI** | Largest Web talent pool; direct Web SaaS component reuse | Reuses `.NET` / C# corporate libraries + ~85-90% shared Cloview `.cljc` across hosts | Reuses JVM / Scicloj libraries + ~85-90% shared Cloview `.cljc` across Windows/macOS/Linux |
| **Enterprise · Intranet & Audit Posture** | Chromium CVE patch cadence & heavy internal distribution packages | **Zero-JVM native Windows `.NET`** — passes strict no-JVM corporate & finance intranet rules without friction | Pair **BellSoft Liberica Full JDK 21+ LTS** (`GPLv2+CE`, bundled OpenJFX) with `jpackage` for zero endpoint JVM install and zero Oracle commercial audit risk |

#### Three Strategic Forces Across `JavaFX` and `WPF`

1. **Windows Native & "Silent .NET Enterprise / Finance Desks" (`ClojureCLR · WPF`):** delivers
   `40-120 MB` RAM, `< 1 s` cold start, built-in `.NET 9 / .NET 10` Fluent `ThemeMode`, DirectX /
   Milcore responsiveness, and direct `.NET` / Win32 / COM / Excel / `System.IO` interop. Crucially,
   many **corporate, financial, trading, and industrial Windows intranets strictly prohibit
   installing standalone JVMs on employee endpoints** (driven by enterprise IT lock-downs and fear
   of **Oracle commercial Java license audits**). A native `.NET` WPF executable deploys cleanly as
   a zero-JVM Windows citizen.
2. **Cross-Platform Desktop & JVM Compute (`Clojure/JVM · JavaFX`):** runs one codebase across
   **Windows, Linux, and macOS** (`100-220 MB` RAM, `60-130 MB` self-contained `jpackage` bundle)
   with direct in-process access to Java and Scicloj data libraries. **Recommended JDK & Audit
   Posture:** pair JavaFX with **BellSoft Liberica Full JDK (21+ LTS recommended)** — an
   open-source `GPLv2+CE` OpenJDK distribution that bundles matching LTS OpenJFX
   (`javafx.controls`, `javafx.web`, `jdk.jsobject`) out of the box — and ship a self-contained
   `jpackage` runtime image (`bb package:javafx`, paired with the `:liberica-full` zero-EA OpenJFX
   alias and optional `:oracle-jdk` `:ignore` / `:warn` / `:forbid-commercial` / `:forbid` runtime
   guard) so zero system-wide JVM installation or Oracle commercial Java license
   exposure ever touches user machines.
3. **The Vibe-Coding & Turnkey Polyglot Multiplier (Shared by Both):** both hosts share runnable
   production-grade reference apps (`Fitness`, `Quant`, `Analytics`, `Fund`, `NetLedger`),
   maintained composite components, `bb init` templates, and pre-built desktop engineering
   periphery — **Mode B** JSON-RPC 2.0 stdio bridge for existing **R, Python, Go, Scicloj, Java,
   or .NET** workloads, Tier 1 60-120 fps synchronized interactive charts, Tier 2 bidirectional
   `WebView`, offline ES256 licensing, hybrid Markdown+HTML views (`:ui/markdown-view`),
   high-frequency ring-buffer streaming views (`:ui/stream-view`), and workflow/review composites
   (`:cloview/task-steps`, `:cloview/approval-banner`, `:cloview/diff-preview`). In Vibe-Coding
   workflows, you wrap existing algorithms or experimental research scripts directly into a
   responsive native desktop GUI without reinventing IPC, plot canvases, WebViews, or licensing
   from scratch.

![JavaFX vs WPF Strategic Positioning & Scorecard](docs/assets/tradeoff-javafx-vs-wpf-en.svg)

> [!TIP]
> **Trade-off Verdict 2 — Choosing Between `JavaFX` and `WPF` (Without Over-Thinking It)**
>
> - **Need cross-platform desktop (`Windows + Linux + macOS`)** -> **`Clojure/JVM · JavaFX`**
>   (recommended runtime: **BellSoft Liberica Full JDK 21+ LTS** + self-contained `jpackage`).
> - **Windows is enough — especially for "silent .NET internal tools", finance/trading desks,
>   industrial hosts, or strict corporate Windows intranets disallowing JVMs** ->
>   **`ClojureCLR · WPF`**.
> - **OS coverage and visual nuances are secondary** -> pick the runtime ecosystem you already
>   know best (**Java / JVM** vs. **C# / .NET CLR**).
> - **Do not agonize upfront:** spin up a live demo around your real domain logic and inspect both!
>   Because ~85-90% of a Cloview application is pure `.cljc` data, adding or switching the target
>   host (`bb target:add wpf` or `bb target:add javafx`) takes minutes rather than a rewrite.

## Who cloview is for

1. **One-person companies and indie developers** who want a crisp, native desktop product
   without maintaining a web-frontend stack.
2. **Technical professionals, researchers, and learners** building domain workbenches,
   internal utilities, quantitative terminals, or local AI/knowledge tools.
3. **Polyglot domain applications** whose heavy computation or plotting lives in Clojure /
   Scicloj, R, Python, Go, Java, or C#/.NET while the UI must feel fast and native.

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
  workers in any language over JSON-RPC 2.0 stdio
  ([Mode B](https://cloyez.github.io/cloview-core/pages/ref-bridge/)).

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

| Capability Group | Representative Tags & Modules |
|---|---|
| Core Controls & Layouts | `:ui/column`, `:ui/row`, `:ui/grid` (`{:fr w}`), `:ui/wrap`, `:ui/scroll`, `:ui/box`, `:ui/align`, `:ui/spacer`, `:ui/text` (`:selectable?`), `:ui/button` (`:variant`), `:ui/text-input`, `:ui/checkbox`, `:ui/switch`, `:ui/toggle`, `:ui/select`, `:ui/image` (`:on-error`), `:ui/split-view`, `:ui/tabs` / `:ui/tab`, `:ui/modal`, `:ui/native`, desktop `:context-menu` |
| Desktop Extended Controls | `:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`, `:ui/interactive-plot` (Tier 1 60-120 fps Canvas), `:ui/webview` (Tier 2 `window.cloview`), `:ui/markdown-view` (hybrid Markdown+HTML), `:ui/stream-view` + `cloview.core.stream` |
| Design & Navigation Composites | `cloview.core.components` (`card`, `stat-card`, `badge`, `section-header`, `callout`, `chip-group`, `month-grid`, `header-bar`, `view-switcher`, `preference-group`, `action-row`, `locale-switcher`) + `cloview.core.i18n` |
| Workflow, Review & Domain Modules | `:cloview/task-steps`, `:cloview/approval-banner`, `:cloview/diff-preview`, `:cloview/collapsible-drawer`, `cloview.bridge.plot` / `plot-r`, `cloview.licensing` |

> **Full Developer Guides & Reference:** Browse the live **[Official Manual](https://cloyez.github.io/cloview-core/)** — start with
> **[Getting Started](https://cloyez.github.io/cloview-core/pages/guide-start/)**,
> **[Hybrid Mode A & Mode B](https://cloyez.github.io/cloview-core/pages/guide-hybrid/)**,
> **[Themes, i18n & UI Performance](https://cloyez.github.io/cloview-core/pages/guide-ui-ux/)**, and
> **[Components, Themes & Host Effects](https://cloyez.github.io/cloview-core/pages/ref-components/)**.

## Choosing your Target Host, OS and Design System

[![Launch Live Target Selector & AI Prompt Builder](docs/assets/selector-badge.svg)](https://cloyez.github.io/cloview-core/selector.html)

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
  Start --> Mobile{"Optional feature-frozen AOT / mobile target?"}
  Mobile -- "Opt-in only" --> FL["ClojureDart · Flutter (modules/flutter, feature-frozen)"]
```

### Per-host default theme vs opt-in universal design systems

Each Target Host keeps its native toolkit theme by default, while `cloview.core.theme`
provides three active universal design systems (`:fluent`, `:gnome`, `:modern`, each in
`:light` and `:dark`) plus `:apple` reserved as `:planned`:

1. **ClojureCLR · WPF (`modules/wpf`, Windows-only):** enables built-in `.NET 9 / .NET 10`
   `PresentationFramework.Fluent` `ThemeMode` by default (`:fluent? true`; opt out with
   `:fluent? false` or `--no-fluent`), plus opt-in `:design :fluent | :gnome | :modern`.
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
        Opt-in: <code>:modern</code> (GitHub Primer / AtlantaFX), <code>:fluent</code>, <code>:gnome</code> (Adwaita HIG), or custom <code>:stylesheets</code>
      </td>
      <td>Clojure 1.12 + <code>cljfx</code> (JDK 21+ recommended)<br/><strong>Active primary</strong></td>
    </tr>
    <tr>
      <td><strong>ClojureCLR · WPF</strong><br/><sub><code>modules/wpf</code></sub></td>
      <td>Windows 10 / 11</td>
      <td><strong>Built-in WPF Fluent</strong><br/><sub>(<code>ThemeMode</code>; opt-out <code>--no-fluent</code>)</sub></td>
      <td>
        <code>:fluent</code> (default), opt-in <code>:modern</code>, <code>:gnome</code>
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
      <td>Material 3 core control adapters</td>
      <td>Core controls &amp; canonical <code>:style</code> subset (no desktop extended controls)</td>
      <td>Flutter &ge; 3.35 + ClojureDart <code>0.9.20261002</code><br/><strong>Opt-in, feature-frozen</strong></td>
    </tr>
  </tbody>
</table>

### Interactive Selector & AI Prompt Builder

Compare target hosts, preview live `:fluent` / `:gnome` / `:modern` Light & Dark colour tokens,
and generate ready-to-paste `bb init` commands, entry points, and localized AI prompts
(**Workflow 1: Vibe-Coding 4-Question Interview** and **Workflow 2: Power-User Stack Constraint
Block**) in English, Français, Português, Español, 简体中文, and 繁體中文:

- **In browser:** **[Launch Live Target Selector & AI Prompt Builder](https://cloyez.github.io/cloview-core/selector.html)**
- **Offline:** open **[`docs/public/selector.html`](docs/public/selector.html)** directly in any browser (zero external requests)
- **Getting Started & CLI reference:** **[Getting Started Guide](https://cloyez.github.io/cloview-core/pages/guide-start/)**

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
> toolchain setup, BellSoft Liberica Full JDK / `.NET 10` configuration, and self-contained
> desktop packaging, see **[Getting Started](https://cloyez.github.io/cloview-core/pages/guide-start/)**
> and **[Packaging & JDK Compliance](https://cloyez.github.io/cloview-core/pages/guide-packaging/)**.

## Featured Success Stories & Showcase

Runnable reference applications live in **[cloview-examples]** under the **MIT license** —
copying patterns or whole modules into commercial or open-source projects is welcome.

| App | What it shows | Hosts | Where |
|---|---|---|---|
| **Fitness** (flagship Mode A) | 5-tab workout tracker (~90% shared `.cljc`): keyed lists, multi-select filter chips, plan builder, heart-rate import, month calendar, and `:ui/native` anatomy heatmap/charts verified against 37 frozen business oracles | JavaFX, WPF (+ frozen Flutter) | [`apps/fitness`][fitness] (MIT) |
| **Quant** (Mode B + Licensing) | Quantitative simulation desk pairing a single-file Java JSON-RPC 2.0 engine (`$/progress`, `$/stream` Monte Carlo batches, cancellation) with metered 3-use trials and offline ES256 feature unlock (`cloview.licensing`) | JavaFX, WPF (+ frozen Flutter) | [`apps/quant`][quant] (MIT) |
| **Analytics** (Mode B Polyglot) | Live-switchable **R** (`ggplot2` + `plotly`), **Scicloj** (`Kindly` Vega-Lite + Java2D), and **Python 3** workers (`:backend/stop` single-process switching), Tier 1 60-120 fps `:ui/interactive-plot` brushing linked to KPIs & OLS regression, and Tier 2 `:ui/webview` islands | JavaFX, WPF | [`apps/analytics`][analytics] (MIT) |
| **Fund** (Quant Signals & Synced Zoom) | Zero-lookahead 8-step fund/ETF signal engine across **Scicloj**, **R**, and **Python 3**, **3-chart synchronized X-axis date-range zooming** (`:ui/interactive-plot` aligned `coordmap`s + 3-row shared-X `:ui/webview`), multi-source fund/ETF crawlers (Eastmoney/DayFund/`fundgz`/Yahoo/Stooq), and CSV desk | JavaFX, WPF | [`apps/fund`][fund] (MIT) |
| **NetLedger** (Go Mode B + Workflow Composites) | Domain-level edge-cloud network flow ledger pairing a zero-CGO Go 1.22+ `netledgerd` JSON-RPC 2.0 daemon with live `cloview.core.stream` log inspection, workflow task steps, diff review, and native multilingual i18n | JavaFX, WPF | [`apps/netledger`][netledger] (MIT) |
| **Greeter** | Minimal complete app plus a kitchen sink of every canonical tag; CI and Windows harness smoke target | JavaFX, WPF (+ frozen Flutter) | [`examples/greeter`](examples/greeter) (EPL-2.0 OR GPL-2.0-or-later) |

Built something with cloview? Add it to the community gallery in
[`cloview-examples/showcase/`](https://github.com/echojustus/cloview-examples/tree/main/showcase).

## Documentation map

The full trilingual manual is published at **[cloyez.github.io/cloview-core](https://cloyez.github.io/cloview-core/)**
([English](https://cloyez.github.io/cloview-core/) · [繁體中文](https://cloyez.github.io/cloview-core/zh-Hant/) · [简体中文](https://cloyez.github.io/cloview-core/zh-Hans/)),
alongside the 5-language **[Support Page](https://cloyez.github.io/_sites/cloview/)**.

| Guide / Reference | Live Manual | Repository Source |
|---|---|---|
| **Getting Started** (Host selection, prerequisites, `bb init`, running & testing) | [Guide -> Getting Started](https://cloyez.github.io/cloview-core/pages/guide-start/) | [`docs/01.Guide/10.getting-started.md`](docs/01.Guide/10.getting-started.md) |
| **Hybrid Mode A & Mode B** (Same-host vs JSON-RPC 2.0 workers in R, Python, Go, Java, C#) | [Guide -> Hybrid Mode A & B](https://cloyez.github.io/cloview-core/pages/guide-hybrid/) | [`docs/01.Guide/20.hybrid-mode-a-and-b.md`](docs/01.Guide/20.hybrid-mode-a-and-b.md) |
| **Themes, i18n & UI Performance** (`:fluent`/`:gnome`/`:modern`, `cloview.core.i18n`, `memo-view` `O(1)`, 120 Hz) | [Guide -> Themes, i18n & Perf](https://cloyez.github.io/cloview-core/pages/guide-ui-ux/) | [`docs/01.Guide/30.themes-i18n-and-perf.md`](docs/01.Guide/30.themes-i18n-and-perf.md) |
| **Packaging & JDK Compliance** (`jpackage`, `:liberica-full`, `:oracle-jdk` guard, WPF `.NET` delivery) | [Guide -> Packaging & JDK](https://cloyez.github.io/cloview-core/pages/guide-packaging/) | [`docs/01.Guide/40.packaging-and-jdk.md`](docs/01.Guide/40.packaging-and-jdk.md) |
| **Core Architecture** (Store, pure view tree, style normalization, JavaFX `cljfx` vs WPF `HostOps`) | [Ref -> Architecture](https://cloyez.github.io/cloview-core/pages/ref-architecture/) | [`docs/02.Reference/10.architecture.md`](docs/02.Reference/10.architecture.md) |
| **Components, Themes & Host Effects** (All core controls, desktop extended controls, 16 composites, `:fx` effects) | [Ref -> Components](https://cloyez.github.io/cloview-core/pages/ref-components/) | [`docs/02.Reference/20.components.md`](docs/02.Reference/20.components.md) |
| **Polyglot Bridge (`cloview.bridge`)** (`backend-manifest.json`, NDJSON JSON-RPC 2.0, streams, binary frames) | [Ref -> Polyglot Bridge](https://cloyez.github.io/cloview-core/pages/ref-bridge/) | [`docs/02.Reference/30.polyglot-bridge.md`](docs/02.Reference/30.polyglot-bridge.md) |
| **Interactive Plots, WebView & Streaming** (`cloview.bridge.plot`, `coordmap`, `window.cloview`, `cloview.core.stream`) | [Ref -> Plots & Stream](https://cloyez.github.io/cloview-core/pages/ref-plots-stream/) | [`docs/02.Reference/40.plots-webview-stream.md`](docs/02.Reference/40.plots-webview-stream.md) |
| **Offline Licensing (`cloview.licensing`)** (ES256 key format, device codes, metered trials, seller CLI) | [Ref -> Licensing](https://cloyez.github.io/cloview-core/pages/ref-licensing/) | [`docs/02.Reference/50.licensing.md`](docs/02.Reference/50.licensing.md) |
| **Flutter Target Baseline** (Optional feature-frozen ClojureDart host, static check guards, commands) | [Ref -> Flutter Baseline](https://cloyez.github.io/cloview-core/pages/ref-flutter/) | [`docs/02.Reference/60.flutter-baseline.md`](docs/02.Reference/60.flutter-baseline.md) |
| **Target Host Selector & AI Prompt Builder** (Standalone offline & online configurator) | [Host Selector](https://cloyez.github.io/cloview-core/selector.html) | [`docs/public/selector.html`](docs/public/selector.html) |
| **Windows Verification & Historical Archives** (Harness guide and archived engineering decision records) | — | [`VERIFY_ON_WINDOWS.md`](VERIFY_ON_WINDOWS.md) · [`history/README.md`](history/README.md) |

## Repository layout

```
cloview-core/
├── deps.edn  bb.edn          JVM aliases and babashka tasks (bb tasks lists them)
├── modules/
│   ├── core/       .cljc     tree, store, reconcile (HostOps + keyed reconciler + MockHostOps),
│   │                         style, theme, color, components, i18n, stream, plot, order, memo, text
│   ├── fx/         .cljc     effect runners for JVM and CLR (+ frozen Dart), CSV/JSON codec, LAN sync
│   ├── javafx/     .clj      cljfx translation, lifecycles, theme CSS, plot_canvas, webview, markdown, jpackage
│   ├── wpf/        .cljr     WPF HostOps, Dispatcher, GIF, plot_canvas, WebView2, markdown, app shell
│   │   └── host-template/    CloViewHost.csproj + Program.cs ([STAThread] C# host)
│   ├── flutter/    .cljd     Flutter adapters and app shell (opt-in, feature-frozen)
│   ├── bridge/     .cljc     Mode B: protocol, manifest, client, launcher, loopback, plot & plot-r
│   │   └── backends/         reference backends: Java, C#, R (+ Dart)
│   └── licensing/  .cljc     gates, trials, ES256 licence keys, device codes, unlock dialog
│       └── tool/             the seller's key tool (keygen / issue / inspect), JVM only
├── starter/                  bb init: project generator and templates
├── examples/greeter/         minimal smoke app + kitchen sink on JavaFX and WPF (+ frozen Flutter)
├── verify/                   run-windows-checks.ps1, static_check.clj, portable test runner, bb tasks
├── support/                  5-locale static support page generator (cloyez.github.io/_sites/cloview/)
├── docs/                     trilingual clogem-press manual site (site.edn, content/, assets/, public/)
├── history/                  archived engineering decision records, feasibility studies, and topic notes
├── ops/                      operator job tickets, result recorder, CI summary, bootstrap prompts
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
  falls under the same rule.
- **GPL projects: the Secondary License.** The EPL alone is not compatible with the GPL.
  Because of the Exhibit A notice, cloview-core may be distributed under the GPL,
  version 2 or later, when it is combined with GPL-licensed code (EPL-2.0 §3.2 and
  Exhibit A). The Clojure runtimes themselves (Clojure, ClojureCLR, ClojureDart) are
  under EPL-1.0, which the FSF considers incompatible with the GPL, and this notice adds
  no permission to link with them. That kind of permission is what Leiningen's Classpath
  Exception adds.

The example apps and the showcase are in [cloview-examples] under the MIT licence, which
covers that repository's code only, so their code can be copied freely.

---

## Contributing & verification

### Working on cloview itself

```bash
clj -M:test                          # JVM unit tests: portable suites, key tool, starter, cljfx, static_check
clj -M:static-check                  # var/arity, architecture, and cross-host portability checks (5 passes)
clj -M:smoke-javafx                  # off-screen JavaFX smoke -> verify/out/03-jvm-cljfx-smoke.json
clj -M:run-javafx                    # interactive Greeter + kitchen sink on JavaFX
clj -M:license keygen --kid 2026-1   # seller ES256 licence signing keys
bb docs:doctor                       # lint trilingual clogem-press manual site
bb docs:build                        # build manual site into dist-docs/
bb support-page && bb test:support-page
```

With babashka, `bb tasks` also exposes `bb test:clr`, `bb smoke:wpf`, and `bb run:wpf`. On
Windows, run the full desktop verification harness with:

```powershell
powershell -ExecutionPolicy Bypass -File .\verify\run-windows-checks.ps1 -SkipFlutter
```

### Repository rules for maintainers and AI sessions

Claude Code reads [`CLAUDE.md`](CLAUDE.md); operator agents executing job tickets read
[`AGENTS.md`](AGENTS.md). Archived collaboration protocols, historical architectural
decisions, and Windows verification reports live in [`history/README.md`](history/README.md).

- **Portability invariants ([Core Architecture](https://cloyez.github.io/cloview-core/pages/ref-architecture/)):**
  no `compare-and-set!` with literal values (use `swap-vals!`), ordinal string comparison via
  `cloview.core.order`, no `str` on doubles in UI/JSON, ASCII identifier case helpers via
  `cloview.core.text`, and no type hints on value-type `struct` locals in `.cljr`. Shared core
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
[netledger]: https://github.com/echojustus/cloview-examples/tree/main/apps/netledger
