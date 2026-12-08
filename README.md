# cloview-core

**Write the app once, in Clojure, as data. Run it as a real native desktop app.**

cloview is one declarative UI and application layer written in `.cljc`, rendered
natively on desktop without bundling a browser. This repository, **cloview-core**, is the
framework: the host adapters, the bridge to backends in other languages, licensing, the
project initializer and a minimal smoke example. The example apps and the showcase gallery
are in the companion repository [cloview-examples] (MIT-licensed).

| Host | Language runtime | Native UI | Module |
|---|---|---|---|
| JVM | Clojure 1.12 | JavaFX, through [cljfx](https://github.com/cljfx/cljfx) (Windows, macOS, Linux) | `modules/javafx` |
| CLR | ClojureCLR | WPF (Windows) | `modules/wpf` |

**Opt-in, feature-frozen target — Flutter (ClojureDart):** `modules/flutter` provides full
V1 parity (`core`, `fx`, desktop `bridge`, `licensing`, `bb init --target flutter`,
`greeter`, `fitness` and `quant`) and stays green on `main`, while active Stage 3+
development focuses on JVM (JavaFX) and CLR (WPF). Early ClojureDart / Flutter work
concludes here because ClojureDart diverges substantially from Clojure/JVM and ClojureCLR
in language semantics, macro host-pass evaluation and standard-library coverage, and
Flutter's AOT Dart transpilation and SDK toolchain differ markedly from the JVM and CLR
desktop workflow. Details, requirements and commands:
[`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md).

> **Status: early Stage 3, before the first public release.**
>
> - **Primary desktop hosts pass every check on Linux CI and Windows:**
>   - JavaFX (Clojure/JVM) and WPF (ClojureCLR): portable unit tests, off-screen GUI
>     smokes, the 37 business oracles of the fitness benchmark, the Quant Mode B + ES256
>     licensing parity suite, plus the bridge, R plot, licensing and initializer suites;
>   - Flutter (`modules/flutter`, opt-in V1 baseline): `greeter`, `fitness` (47 Dart tests
>     + 37 oracles) and `quant` compile and pass on Windows (see
>     [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md)).
> - **Shipped in V1 / Stage 2-2b:**
>   - a project initializer (`bb init`);
>   - decoupled backends in any language (`modules/bridge`);
>   - R plots (`cloview.bridge.rplot`);
>   - offline licensing (`modules/licensing`);
>   - the split into this repository and [cloview-examples].
> - APIs may still change. See the [roadmap](docs/ROADMAP_AND_EXTENSIONS.md).

## The problem

Small teams and solo developers who need a **desktop tool** hit two walls.

**Native toolkits are each a deep, separate investment.**

- **JavaFX** means FXML, its own CSS dialect and the scene graph.
- **WPF** means XAML and dependency properties, and it runs on Windows only. Microsoft
  now recommends WinUI 3 for new general-purpose Windows apps, while keeping WPF
  supported and receiving feature, performance, accessibility and Fluent-style
  improvements
  ([Windows developer FAQ](https://learn.microsoft.com/en-us/windows/apps/get-started/windows-developer-faq)).

What you learn for one toolkit transfers poorly to the next. Picking one early is a bet
you pay for whenever the platform needs change.

**The usual escape, JavaScript/TypeScript plus Electron, moves the cost elsewhere:**

- **Size.** An Electron app bundles Chromium and Node.js. In a public CI benchmark of an
  empty app on Windows x64 (release builds), an Electron build is about 385 MB and uses
  about 279 MB of process RAM (about 100 MB measured as drop in free system memory)
  ([benchmark](https://github.com/Elanis/web-to-desktop-framework-comparison), read
  2026-10-25). The Electron 45.0.0 runtime alone is 115–151 MB zipped per platform
  ([release assets](https://github.com/electron/electron/releases/tag/v45.0.0)).
- **A second stack.** For a developer without a web-frontend background, the stack is a
  career of its own: a framework, a bundler, a state library, IPC between the main and
  renderer processes, and a team that must know all of it.

## Who cloview is for

1. **One-person companies and indie developers** without a web-frontend background who
   need a polished desktop app without hiring a frontend team.
2. **Technical professionals and learners** who build tools for their own work:
   architects, consultants, product managers, QA and DevOps engineers, data analysts,
   students, and career switchers.
3. **Domain-focused utilities.** For example:
   - a fitness tracker (the flagship app of [cloview-examples]);
   - a quantitative simulation desk or an interactive R analytics tool;
   - a watermark remover, a folder encryptor or a local AI detector.

   The domain logic matters more than the UI, but the UI must still feel native.

## Philosophy

- **One declarative frontend, native execution.** Views are plain `.cljc` functions that
  return data. Each host turns that data into its own native controls, so there is no
  bundled browser runtime for ordinary UI.
- **An escape hatch, not a cage.** `:ui/native` embeds a real host widget (a JavaFX
  `Canvas`, a WPF `Canvas` of shapes) where the shared vocabulary stops. The fitness app's
  anatomy heatmap, radar and calorie charts use it.
- **Pragmatic semantic equivalence.** The same structure, state, events and behaviour on
  every host, with native fonts, controls and metrics. One set of layout rules keeps the
  hosts in agreement; pixel parity is not a goal.
- **AI-native ergonomics.** Everything an assistant (or a new teammate) must understand
  is data:
  - the tag vocabulary is a map (`cloview.core.tree/v1-tags`);
  - views return inspectable trees;
  - events are vectors;
  - effects are maps.

  A static check verifies every call and arity on every platform, so generated code is
  checked before it reaches a GUI.
- **Your logic, where it fits.** Keep it in `.cljc` in the same process (the default), or
  run an existing Java, C#, R or other engine as a decoupled backend
  ([Mode B](docs/POLYGLOT_BACKEND_ARCHITECTURE.md)).

## The manual in five minutes

### Views

A view is a function from the app state (the *db*) to canonical hiccup:

```clojure
(defn root [db]
  [:ui/column {:gap 8 :style {:padding 16}}
   [:ui/text {:text "Greeter" :style {:font-size 20 :font-weight :bold}}]
   [:ui/text-input {:value (:name db) :placeholder "Your name" :on-change [:app/set-name]}]
   [:ui/button {:label "Greet" :on-press [:app/greet] :disabled? (empty? (:name db))}]
   (when-some [g (:greeting db)]
     [:ui/text {:key :greeting :test-id "greeting" :text g}])])
```

| Kind | Tags |
|---|---|
| Layout | `:ui/column` `:ui/row` `:ui/grid` `:ui/wrap` `:ui/scroll` `:ui/box` `:ui/align` `:ui/spacer` |
| Controls (V1) | `:ui/text` `:ui/button` (with `:variant`) `:ui/text-input` `:ui/checkbox` `:ui/switch` `:ui/toggle` `:ui/select` `:ui/image` (with `:on-error`) |
| Desktop controls | `:ui/progress` `:ui/slider` `:ui/divider` `:ui/text-area` (`cloview.core.tree/desktop-tags`, JavaFX and WPF) |
| Composites | `:ui/split-view` `:ui/tabs` / `:ui/tab` `:ui/modal`, plus portable `cloview.core.components`: `chip-group`, `month-grid`, `card`, `badge`, `stat-card`, `section-header`, `callout`, and GNOME HIG-inspired `header-bar`, `view-switcher`, `preference-group`, `action-row` |
| Escape hatch | `:ui/native`: a host widget with `:create`/`:update`/`:dispose`, updated only when its `:props` change |

What you need to know about the vocabulary:

- **Keys.** `:key` gives a child a stable identity, so reordering moves controls instead
  of recreating them.
- **Test ids.** `:test-id` lets tests and GUI smokes find nodes on every host.
- **Layout.** Inputs grow in rows and scroll views grow in columns, by one rule set for
  all hosts (`cloview.core.tree/effective-grow`).

### State

All state is one immutable map in a store. Derived values are subscriptions, memoized on
the db:

```clojure
(def initial-db {:name "" :greeting nil})
(defonce store (st/create-store {:db initial-db}))
```

### Events

Events are data vectors. Handlers are pure functions, declared in a map and registered
by one function that every entry point calls:

```clojure
(def handlers
  {:events-db {:app/set-name (fn [db [_ s]] (assoc db :name s))
               :app/greet    (fn [db _] (assoc db :greeting (str "Hello, " (:name db) "!")))}
   :subs      {:greeting (fn [db] (:greeting db))}})

(defn register! [] (st/register-handlers! handlers))
```

Register from an explicit `register!` function rather than top-level `reg-*` calls so
loading a namespace has no side effects and tests can reset state cleanly.

### Effects

A handler that needs the outside world returns effects; the host runs them and reports
back with events:

```clojure
:notes/add (fn [{:keys [db]} _]
             (let [db' (update db :notes conj (:draft db))]
               {:db db'
                :storage/put {:key :notes :value (:notes db') :on-failure [:notes/save-failed]}}))
```

| Effect | What it does |
|---|---|
| `:storage/*` | durable key-value storage, with a backup and corrupt-store protection on desktop |
| `:file/*` | pick, read, copy and list files |
| `:http` | HTTP requests |
| `:dispatch-later` `:timer/*` | time |
| `:backend/call` `:backend/stream` | a decoupled backend process ([Mode B](docs/POLYGLOT_BACKEND_ARCHITECTURE.md)) |
| `:r/plot` | a ggplot2/base-R figure rendered to an image ([R plots](docs/R_VISUALIZATION_INTEGRATION.md)) |
| `:lan/*` | LAN sync protocol (the network runners are Stage 3) |

Licensing is a wrapper around handlers: `(licensing/wrap-gated-event :pro/export {:mode
:trial-count :max-uses 5} handler)` gives five free uses, then asks for an offline
licence key ([licensing](docs/LICENSING.md)).

### Entry points

Each target folder holds a short entry point (under 70 lines in the examples and the
`bb init` templates) that registers the handlers, installs the host's effects and
mounts the view. The WPF files also hold the smoke and test entry points that
`CloViewHost` calls:

```clojure
(app/start! {:store store :view root :title "Greeter"})
```

> **CRITICAL: develop on ONE target.**
>
> Choose one primary GUI target when you create the project (`javafx` or `wpf`), and use
> only that target day to day. Do **not** configure, build or test multiple GUI targets
> during daily development:
>
> - every extra target multiplies toolchains, build times and failure sources;
> - the shared `.cljc` is already tested headless on the JVM by `bb test`.
>
> Add a second desktop target only when preparing a release (`bb target:add wpf` or
> `bb target:add javafx`), run its checks (`bb test:clr`), and go back to the primary.

## Choosing your Target Host, OS and Design System

[![Launch Live Target Selector & AI Prompt Builder](docs/assets/selector-badge.svg)](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)

Use the decision diagram, compatibility matrix and interactive scenario cards below to pick
your primary **Target Host** and **Design System** in under a minute. For live multi-axis
filtering, design-token swatches, and one-click copyable `bb init`, `app/start!` and AI
prompts in English, Français, 简体中文, 繁體中文(香港), and 繁體中文(台灣), launch the
**[Live Target Selector & AI Prompt Builder](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)**
in your browser or open the standalone offline copy at
**[`docs/selector.html`](docs/selector.html)**.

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

Each Target Host keeps its own native toolkit theme out of the box, while
`cloview.core.theme` provides three active universal design systems (`:fluent`, `:gnome`,
`:modern`, each in `:light` and `:dark`) plus `:apple` reserved as `:planned`:

1. **ClojureCLR · WPF (`modules/wpf`, Windows-only):**
   - **Default:** enables **WPF's built-in native Fluent effect** (`.NET 9 / .NET 10`
     `PresentationFramework.Fluent` `ThemeMode`, `:fluent? true` by default; opt out to
     classic `ThemeMode.None` with `:fluent? false` or `--no-fluent`).
   - **Advanced & caveat:** built-in WPF Fluent covers stock controls cleanly without
     third-party NuGet dependencies; full high-end WinUI 3 / Fluent 2 fidelity (native pill
     `ToggleSwitch`, Mica backdrops, deeper Fluent 2 control templates) requires custom
     styling adjustments or introducing `iNKORE.UI.WPF.Modern` (scheduled in the roadmap).
     Apps can also opt into `:design :fluent | :gnome | :modern` (`--design`,
     `CLOVIEW_DESIGN`) or custom `:style` overrides.
2. **Clojure/JVM · JavaFX (`modules/javafx`, Windows / Linux / macOS):**
   - **Default:** uses **JavaFX's native `Modena`** user-agent stylesheet with zero
     unrequested CSS overrides when `:design` is omitted.
   - **Advanced:** explicitly opt into any of the three universal design systems with
     `:design :fluent | :gnome | :modern` (and `:theme :light | :dark`, with planned
     `JMetro` reference styles for `:fluent` and `AtlantaFX` Primer styles for `:modern`),
     or supply custom `:stylesheets` URIs (`["file:///..." ...]`).
3. **JDK Panama · GTK 4 + GNOME (`Libadwaita`, `modules/gtk` — planned post-R spike):**
   - **Default (and best-supported):** **GNOME `HIG`** (`:design :gnome`, native
     `Libadwaita`), scheduled *after* the active desktop core, interactive R visualization
     and `cloview-examples` R/UI-UX milestones (rolled out as Windows spike -> Linux
     WSL2/Wayland/X11 -> macOS hardware).
   - **Caveat for non-HIG themes:** users on Linux, macOS or Windows will be able to switch
     the GNOME host to `:design :fluent` or `:design :modern`, **with the explicit caveat
     that non-HIG themes on GTK / Libadwaita are best-effort within Libadwaita's widget
     architecture and may require app-level manual refinement**. Today, `:design :gnome`
     and portable HIG composites (`:cloview/header-bar`, `:cloview/view-switcher`,
     `:cloview/preference-group`, `:cloview/action-row`) already run on JavaFX and WPF with
     zero third-party libraries.
4. **Apple HIG (`:apple` — reserved / planned):**
   - Reserved in `cloview.core.theme/design-systems` (`{:status :planned :targets [:macos
     :ios]}`) for future dedicated macOS / iOS design-system work.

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
        <code>:fluent</code> (default; <code>iNKORE.UI.WPF.Modern</code> scheduled next), opt-in <code>:modern</code>, <code>:gnome</code>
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
      <td>JDK 22+/25 Panama FFM (<code>java-gi</code>) + <code>HostOps</code><br/><strong>Planned (post-R milestones)</strong></td>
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

### Quick-pick scenario cards (click to expand)

<details>
  <summary><strong>1. Windows-native desktop utility (Microsoft Fluent)</strong> — Recommended: <code>ClojureCLR · WPF</code></summary>

  - **Why:** Native `.NET 10` Windows executable (`CloViewHost`) with Microsoft's official built-in WPF Fluent `ThemeMode` enabled out of the box and zero browser overhead. (For deeper WinUI 3 controls beyond stock WPF Fluent, combine custom `:style` tokens today or adopt the scheduled `iNKORE.UI.WPF.Modern` stage.)
  - **Initialize:**
    ```bash
    bb init ../win-tool --target wpf
    ```
  - **Entry point (`wpf/src/win_tool/wpf/main.cljr`):**
    ```clojure
    ;; Built-in WPF Fluent (:light) is active by default; pass :theme :dark or :fluent? false as needed
    (app/start! {:store core/store
                 :view core/root
                 :title "Win Tool"
                 :theme :light})
    ```
</details>

<details>
  <summary><strong>2. Cross-platform Windows + Linux + macOS app with Web / GitHub Primer UI</strong> — Recommended: <code>Clojure/JVM · JavaFX</code> + <code>:design :modern</code></summary>

  - **Why:** Runs from one JDK toolchain across Windows, Linux and macOS. JavaFX defaults to native `Modena` when `:design` is omitted; opting into `:design :modern` activates the high-density GitHub Primer aesthetic (`#F6F8FA` / `#0D1117` surfaces, crisp `1px` borders, `#1F883D` primary actions, `6px` radii).
  - **Initialize:**
    ```bash
    bb init ../primer-app --target javafx
    ```
  - **Entry point (`javafx/src/primer_app/javafx/main.clj`):**
    ```clojure
    (app/start! {:store core/store
                 :view core/root
                 :title "Primer App"
                 :design :modern
                 :theme :light}) ; or :dark, plus optional :stylesheets ["file:///.../custom.css"]
    ```
</details>

<details>
  <summary><strong>3. Linux GNOME-first or HIG-styled desktop application</strong> — Recommended: <code>Clojure/JVM · JavaFX</code> today (<code>:design :gnome</code>), ready for future <code>modules/gtk</code></summary>

  - **Why:** Build today in portable `.cljc` using `:design :gnome` (Adwaita `#3584E4` accent, warm `#FAFAFA` / `#242424` surfaces, `12px` card radii, pill toggles) and Cloview's zero-dependency GNOME HIG composites (`:cloview/header-bar`, `:cloview/view-switcher`, `:cloview/preference-group`, `:cloview/action-row`). Because views are pure data over `HostOps`, the same `.cljc` UI will carry over directly when the post-R `JDK Panama · GTK 4 / Libadwaita` host (`modules/gtk`) lands.
  - **Initialize:**
    ```bash
    bb init ../gnome-notes --target javafx
    ```
  - **Shared view & JavaFX entry point:**
    ```clojure
    ;; In shared/src/gnome_notes/core.cljc (call (components/register!) in register!):
    [:ui/column {:gap 0}
     [:cloview/header-bar
      {:center [:cloview/view-switcher {:options [{:id :notes :label "Notes"}
                                                  {:id :prefs :label "Preferences"}]
                                        :selected (:tab db)
                                        :on-select [:nav/tab]}]
       :trailing [:ui/button {:label "New" :variant :primary :on-press [:notes/new]}]}]
     [:cloview/preference-group {:title "Appearance" :style {:padding 18}}
      [:cloview/action-row {:title "Dark style"
                            :subtitle "Use the Adwaita dark palette"
                            :trailing [:ui/switch {:checked (:dark? db)
                                                   :on-toggle [:prefs/dark]}]}]]]

    ;; In javafx/src/gnome_notes/javafx/main.clj:
    (app/start! {:store core/store :view core/root :title "Notes" :design :gnome})
    ```
</details>

<details>
  <summary><strong>4. Quantitative, scientific, or interactive R workbench (Mode B)</strong> — Recommended: <code>JavaFX</code> (cross-platform) or <code>WPF</code> (Windows) + <code>modules/bridge</code></summary>

  - **Why:** Pair a responsive native UI (`:design :modern` or `:fluent`, plus `:cloview/stat-card`, `:ui/slider`, `:ui/progress` and `:ui/split-view`) with decoupled `Rscript`, Java or C# worker processes over `cloview.bridge` and `cloview.bridge.rplot`.
  - **Initialize:**
    ```bash
    bb init ../quant-desk --target javafx --logic backend --backend java --with licensing
    ```
  - **Entry point:**
    ```clojure
    (app/start! {:store core/store
                 :view core/root
                 :title "Quant Desk"
                 :width 1180 :height 820
                 :design :modern})
    ```
</details>

<details>
  <summary><strong>5. Opt-in V1 AOT Flutter desktop or mobile baseline</strong> — <code>ClojureDart · Flutter</code> (feature-frozen)</summary>

  - **Why:** Preserved on `main` for teams targeting the V1 canonical tag subset across Flutter desktop or mobile (`docs/FLUTTER_TARGET.md`). Does not receive Stage 3+ `desktop-tags` (`:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`).
  - **Initialize:**
    ```bash
    bb init ../mobile-v1 --target flutter
    ```
</details>

### AI Prompt Builder (Vibe-Coding & Power-User Stacks)

Cloview's data-driven architecture (`cloview.core.tree/all-tags`, pure event handlers,
map effects, and `clojure -M:static-check`) is designed so AI coding assistants can
scaffold and verify complete native desktop applications reliably. Launch the
**[Live Target Selector & AI Prompt Builder](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)**
(or open **[`docs/selector.html`](docs/selector.html)** offline) to generate localized
prompts interactively in 5 languages, or copy from the two workflows below.

#### Workflow 1 — Vibe-Coding guided init prompt (AI interviews you first)

Paste this block into your AI coding assistant alongside your rough app idea. It instructs
the assistant to ask **four short multiple-choice questions** before writing code, then
scaffold and verify the project on one primary target:

```text
You are building a native desktop app with Cloview (checkout at ../cloview-core; read
../cloview-core/CLAUDE.md and ../cloview-core/README.md first).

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
       --backend java|csharp, or R via cloview.bridge.rplot / Python / Dart)
   Plus whether to enable offline ES256 feature trials/keys (--with licensing).

After I answer:
- Run the matching `bb init ../<app-name> ...` command from ../cloview-core.
- Develop on ONLY that one primary target day-to-day (never configure multiple GUI targets
  during daily iteration).
- Put state, pure event/subscription handlers (`register!`), data effects, and views in
  `shared/src/<ns>/core.cljc` using canonical tags (`cloview.core.tree/all-tags`),
  `cloview.core.theme`, and `cloview.core.components` (`components/register!`).
- Configure `(app/start! ...)` in the primary target entry point with my chosen `:design`
  and `:theme`.
- Follow Cloview portability rules (no `compare-and-set!` with literals, no `str` on
  doubles in UI/JSON, ordinal sorting via `cloview.core.order`).
- Run `bb test` and `clojure -M ../cloview-core/verify/static_check.clj --core ../cloview-core --app .`
  until 0 failures and 0 static-check problems remain.
```

#### Workflow 2 — Power-User direct stack constraint block (prepend or append)

Experienced users who already know their stack can paste a self-contained constraint block
**either directly before or directly after** their feature specification:

```text
[Cloview Architecture & Stack Constraint Block]
- Checkout: ../cloview-core (follow ../cloview-core/CLAUDE.md portability & architecture rules)
- OS Scope: <Windows-only | Windows + Linux + macOS | Linux-first>
- Primary Target Host: <javafx | wpf> (develop & run ONLY this primary target day-to-day)
- Design System & Mode: <Host Native Default | :design :fluent | :design :gnome | :design :modern>, :theme <:light | :dark>
- Logic Mode: <Mode A (--logic same-host, pure .cljc) | Mode B (--logic backend --backend java|csharp + cloview.bridge)>
- Optional Modules: <none | --with licensing | :bridge + cloview.bridge.rplot (:r/plot)>
- Init Command: bb init ../<app-name> --target <javafx|wpf> [--logic backend --backend <java|csharp>] [--with licensing]
- Implementation Rules:
  1. Keep >=85% of code in `shared/src/<ns>/core.cljc` (single immutable store, pure
     `:events-db`/`:events-fx`/`:subs` registered in `register!`, side effects as data maps).
  2. Build views from canonical tags (`cloview.core.tree/all-tags`: V1 tags + desktop
     `:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`), `cloview.core.theme`
     helpers, and `cloview.core.components` (`card`, `badge`, `stat-card`,
     `section-header`, `callout`, `chip-group`, `month-grid`, `header-bar`,
     `view-switcher`, `preference-group`, `action-row`; call `(components/register!)`).
  3. Attach `:test-id` to interactive controls and key dynamic siblings with `:key`.
  4. Verify headless unit tests (`bb test`, plus `bb test:clr` / `bb smoke:wpf` on WPF) and
     static analysis (`clojure -M ../cloview-core/verify/static_check.clj --core ../cloview-core --app .`)
     with 0 errors.
[/Cloview Architecture & Stack Constraint Block]
```

Ready-to-paste pre-combined power-user blocks (click to expand and prepend or append to your feature prompt):

<details>
  <summary><strong>Preset A — Windows Native · ClojureCLR / WPF · Built-in Fluent · Mode A (<code>.cljc</code>)</strong></summary>

  ```text
  [Cloview Architecture & Stack Constraint Block]
  - Checkout: ../cloview-core (read ../cloview-core/CLAUDE.md first)
  - OS Scope: Windows 10 / 11 (.NET 10 CloViewHost)
  - Primary Target Host: wpf (develop ONLY on WPF day-to-day; do not add javafx/flutter)
  - Design System & Mode: Host Default built-in WPF Fluent ThemeMode (:theme :light; no --no-fluent), paired with cloview.core.theme (:fluent) tokens & cloview.core.components
  - Logic Mode: Mode A (--logic same-host, in-process .cljc state/events/effects)
  - Init Command: bb init ../<app-name> --target wpf
  - Entry Point: (app/start! {:store core/store :view core/root :title "<Title>" :theme :light})
  - Rules: Pure handlers in `register!`, canonical tags + `desktop-tags` (`:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`), `(components/register!)`, no type hints on struct locals in `.cljr`, no `compare-and-set!` with literals, no `str` on doubles. Verify with `bb test`, `bb test:clr`, `bb smoke:wpf`, and `static_check.clj` (0 problems).
  [/Cloview Architecture & Stack Constraint Block]
  ```
</details>

<details>
  <summary><strong>Preset B — Cross-Platform Desktop · Clojure/JVM JavaFX · Modern GitHub (<code>:modern</code>) · Mode A</strong></summary>

  ```text
  [Cloview Architecture & Stack Constraint Block]
  - Checkout: ../cloview-core (read ../cloview-core/CLAUDE.md first)
  - OS Scope: Windows + Linux + macOS (JDK 21+ recommended)
  - Primary Target Host: javafx (develop ONLY on JavaFX day-to-day)
  - Design System & Mode: Opt-in :design :modern (Web / GitHub Primer aesthetic modeled on AtlantaFX), :theme :light (support toggling :dark via cloview.core.theme)
  - Logic Mode: Mode A (--logic same-host, in-process .cljc state/events/effects)
  - Init Command: bb init ../<app-name> --target javafx
  - Entry Point: (app/start! {:store core/store :view core/root :title "<Title>" :design :modern :theme :light})
  - Rules: Pure handlers in `register!`, canonical tags + `desktop-tags`, `cloview.core.theme` (`{:design :modern :mode ...}`), `(components/register!)` (`card`, `stat-card`, `badge`, `section-header`, `callout`), `:test-id` on controls. Verify with `bb test` and `static_check.clj` (0 problems).
  [/Cloview Architecture & Stack Constraint Block]
  ```
</details>

<details>
  <summary><strong>Preset C — Quant / Scientific Workbench · JavaFX (or WPF) · Modern/Fluent · Mode B (<code>Java</code> / <code>R</code>) + Licensing</strong></summary>

  ```text
  [Cloview Architecture & Stack Constraint Block]
  - Checkout: ../cloview-core (read ../cloview-core/CLAUDE.md, docs/POLYGLOT_BACKEND_ARCHITECTURE.md, docs/R_VISUALIZATION_INTEGRATION.md, docs/LICENSING.md)
  - OS Scope: Cross-platform desktop (javafx; or --target wpf for Windows-only)
  - Primary Target Host: javafx (single primary target during development)
  - Design System & Mode: :design :modern (high-density GitHub Primer), :theme :dark (or :light)
  - Logic Mode: Mode B (--logic backend --backend java --with licensing), using cloview.bridge (:backend/call, :backend/stream), optional cloview.bridge.rplot (:r/plot -> :ui/image with :on-error fallback), and cloview.licensing/wrap-gated-event + :cloview/license-modal
  - Init Command: bb init ../<app-name> --target javafx --logic backend --backend java --with licensing
  - Entry Point: (app/start! {:store core/store :view core/root :title "<Title>" :width 1200 :height 820 :design :modern :theme :dark})
  - Rules: Keep deterministic loopback backend contract in `shared/` for fast headless unit tests (`cloview.bridge.loopback`), use `:ui/split-view`, `:ui/slider`, `:ui/progress`, `:cloview/stat-card`, `:cloview/callout`, and verify with `bb test` + `static_check.clj` (0 problems).
  [/Cloview Architecture & Stack Constraint Block]
  ```
</details>

<details>
  <summary><strong>Preset D — Linux / GNOME HIG Desktop · Clojure/JVM JavaFX · <code>:design :gnome</code> + HIG Composites</strong></summary>

  ```text
  [Cloview Architecture & Stack Constraint Block]
  - Checkout: ../cloview-core (read ../cloview-core/CLAUDE.md first)
  - OS Scope: Linux + Windows + macOS (portable .cljc ready for future JDK Panama modules/gtk)
  - Primary Target Host: javafx (develop ONLY on JavaFX day-to-day)
  - Design System & Mode: Opt-in :design :gnome (GNOME HIG / Adwaita #3584E4 accent, 12px card radii, generous spacing), :theme :light (or :dark)
  - Logic Mode: Mode A (--logic same-host, pure .cljc)
  - Init Command: bb init ../<app-name> --target javafx
  - Entry Point: (app/start! {:store core/store :view core/root :title "<Title>" :design :gnome :theme :light})
  - Rules: Call `(components/register!)` and structure the shell with `:cloview/header-bar`, `:cloview/view-switcher`, `:cloview/preference-group`, and `:cloview/action-row` using pure canonical tags (no host interop in `shared/`). Verify with `bb test` and `static_check.clj` (0 problems).
  [/Cloview Architecture & Stack Constraint Block]
  ```
</details>

## Start a project

From a cloview-core checkout, with [babashka](https://babashka.org):

```bash
bb init ../notes-app                                   # JavaFX, logic in .cljc (the defaults)
bb init ../notes-app --target wpf                      # WPF (ClojureCLR) as primary target
bb init ../engine-app --logic backend --backend java   # Mode B: GUI plus a Java backend (or csharp)
bb init ../pro-app --with licensing                    # adds modules/licensing
```

(For the opt-in Flutter target, `--target flutter` and `--backend dart`, see
[`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md).)

Without babashka, `clojure -M:init ../notes-app …` creates the project, and
`clojure -M:test` runs its shared tests; the other project tasks need babashka. With
babashka:

```bash
cd ../notes-app
bb test            # the shared tests on the JVM: fast, no GUI
bb dev             # run on the primary target
bb target:add wpf  # later, for a release: write wpf/ and enable it
```

What you get:

| Path | Content |
|---|---|
| `cloview.edn` | the manifest: app name, `:targets {:primary … :enabled […]}`, logic mode, modules, where the cloview-core checkout is |
| `shared/` | almost the whole app (state, events, effects, views) and its tests |
| `javafx/` `wpf/` | one folder per enabled target, only the primary at first; `wpf/host` is the app's own C# host (opt-in `flutter/`: [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md)) |
| `backend/` | Mode B only: `backend-manifest.json` and a working backend in the chosen language |
| `bb.edn`, `bb/` | the project's tasks (`bb tasks` lists them; the code is yours to edit) |

`--title` may not contain `"`, `\` or line breaks, and names that clash with existing
namespaces (`java`, `clojure`, `cloview`, …) are refused. `bb target:add` changes only
`:targets :enabled` in `cloview.edn`, keeps your comments and keys, and writes nothing
when a file it would create already exists.

The Greeter's target folders (`examples/greeter/{javafx,wpf}`) and those of the
[fitness][fitness] and [quant][quant] apps in cloview-examples show the same idea: thin
entry points plus optional `:ui/native` renderers. In the fitness app, about 90% of the
code is in `shared/` (2,622 lines, against 220–280 per target; smokes and tests excluded).
An app needs only the targets it ships.

## Featured Success Stories & Showcase

Running apps explain cloview better than any page of documentation. The companion
repository **[cloview-examples]** holds the runnable reference apps and the community
gallery. **Its code is MIT-licensed: copying from it into your own project,
commercial or not, is welcome.**

| App | What it shows | Hosts | Where |
|---|---|---|---|
| **Fitness** (flagship) | a workout tracker with five tabs (catalog, plan builder, execution log, anatomy and analytics, calendar) from one shared `.cljc` app: keyed lists, multi-select filters, heart-rate import, and `:ui/native` charts and an anatomy heatmap, held to a frozen acceptance benchmark of 37 business oracles | JavaFX, WPF (+ frozen Flutter) | [`apps/fitness`][fitness] (MIT) |
| **Quant** | a quantitative simulation desk demonstrating Mode B polyglot backends (`cloview.bridge`, single-file Java JSON-RPC 2.0 worker with streaming Monte Carlo batches and cancellation) and metered 3-use trials with offline ES256 feature unlock (`cloview.licensing`), over 80% shared `.cljc` using canonical tags only | JavaFX, WPF (+ frozen Flutter) | [`apps/quant`][quant] (MIT) |
| **Greeter** | the smallest complete app, plus a kitchen sink of every tag; the smoke test of this repository's CI and Windows harness | JavaFX, WPF (+ frozen Flutter) | [`examples/greeter`](examples/greeter) (this repository: EPL-2.0 OR GPL-2.0-or-later) |

Built something with cloview? List it in the community showcase: see
[`showcase/`](https://github.com/echojustus/cloview-examples/tree/main/showcase) in cloview-examples.

## Documentation map

| Document | What it covers |
|---|---|
| [`docs/selector.html`](docs/selector.html) | standalone 5-locale (`en`, `fr`, `zh-CN`, `zh-HK`, `zh-TW`) Target Host × OS × Design System configurator & AI Prompt Builder ([live preview](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)) |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | how the pieces fit, repository map, vocabulary, portability rules, verification, how to extend |
| [`docs/POLYGLOT_BACKEND_ARCHITECTURE.md`](docs/POLYGLOT_BACKEND_ARCHITECTURE.md) | Mode A vs Mode B; the `cloview-bridge/1` protocol, effects, the manifest and the launcher lifecycle |
| [`docs/LICENSING.md`](docs/LICENSING.md) | feature gates, metered trials, offline ES256 licence keys, device binding, store rules |
| [`docs/R_VISUALIZATION_INTEGRATION.md`](docs/R_VISUALIZATION_INTEGRATION.md) | R plots in views: options, the `:r/plot` contract, shipping R, licensing, measurements |
| [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md) | opt-in, feature-frozen Flutter (ClojureDart) target: rationale, freeze policy, static-check scope, requirements and commands |
| [`docs/ROADMAP_AND_EXTENSIONS.md`](docs/ROADMAP_AND_EXTENSIONS.md) | V1 baseline, the Stage 3 desktop-first priorities, architectural evaluations, store packaging (future) |
| [`docs/STAGE_2_2_DECISIONS.md`](docs/STAGE_2_2_DECISIONS.md) | decisions taken in Stages 2-2, 2-2b and Stage 3, with alternatives |
| [`docs/DEVELOPMENT_WORKFLOW.md`](docs/DEVELOPMENT_WORKFLOW.md) | who does what from Stage 3: CI, local operator agents, Claude Code, the owner; job tickets and results |
| [`docs/research/`](docs/research/) | the feasibility study archive, and rejected and deferred approaches |
| [`docs/STAGE_2_1_DESIGN.md`](docs/STAGE_2_1_DESIGN.md) | design record: C# host and .NET fallback, `HostOps` and the headless reconciler, controlled text input |
| [`docs/WINDOWS_VERIFICATION_REPORT.md`](docs/WINDOWS_VERIFICATION_REPORT.md) | the Windows runs: results, root causes, fixes |
| [`VERIFY_ON_WINDOWS.md`](VERIFY_ON_WINDOWS.md) | running the Windows verification harness |
| [cloview-examples] | the fitness and quant reference apps, the frozen fitness acceptance benchmark, `:ui/native` contracts (`docs/NATIVE_CONTRACTS.md`) and capability map (`docs/FITNESS_CAPABILITY_MAP.md`) |

## Repository layout

```
cloview-core/
├── deps.edn  bb.edn          JVM aliases and babashka tasks (bb tasks lists them)
├── modules/
│   ├── core/       .cljc     tree, store, reconcile (HostOps + keyed reconciler + MockHostOps),
│   │                         style, theme, color, components, order, memo, text
│   ├── fx/         .cljc     effect runners for JVM and CLR (+ frozen Dart), CSV/JSON codec
│   ├── javafx/     .clj      cljfx translation, lifecycles, theme presets, JavaFX app shell
│   ├── wpf/        .cljr     WPF HostOps, Dispatcher integration, GIF animation, app shell
│   │   └── host-template/    CloViewHost.csproj + Program.cs ([STAThread] C# host)
│   ├── flutter/    .cljd     Flutter adapters and app shell (opt-in, feature-frozen; see docs/FLUTTER_TARGET.md)
│   ├── bridge/     .cljc     Mode B: protocol, manifest, client, launcher, loopback, R plots;
│   │   └── backends/         reference backends: Java, C#, R (+ Dart)
│   └── licensing/  .cljc     gates, trials, ES256 licence keys, device codes, unlock dialog
│       └── tool/             the seller's key tool (keygen / issue / inspect), JVM only
├── starter/                  bb init: the generator and its templates
├── examples/
│   └── greeter/              the spike: shared view + kitchen sink (every tag) on JavaFX and WPF (+ frozen Flutter)
├── verify/
│   ├── run-windows-checks.ps1     Windows harness: steps 01–06 and a results zip (-SkipFlutter for JVM+CLR only)
│   ├── static_check.clj           var/arity checker + architecture/portability rules
│   │                              (cloview-examples runs it on its apps: --core/--app)
│   ├── src/cloview/verify/        portable test runner and JSON reports (JVM and CLR)
│   ├── test/cloview/verify/       static_check unit tests (JVM)
│   ├── cljd/                      ClojureDart diagnostics and pinned public-var list (for frozen scope)
│   └── bb/cloview/tasks.clj       babashka task implementations
├── ops/                           job tickets for the local operator, result recorder, CI summary,
│                                  the Claude Code session's bootstrap prompt
├── .github/workflows/             CI: Linux checks on pushes to main and on pull requests;
│                                  the Windows harness on demand
├── docs/                          architecture, design records, contracts, reports, research
├── CLAUDE.md  AGENTS.md           instructions for Claude Code (developer) and operator agents
├── LICENSE                        EPL-2.0, with GPL-2.0-or-later as a Secondary License
└── VERIFY_ON_WINDOWS.md
```

The reference apps (`apps/fitness/`, `apps/quant/`), the fitness acceptance benchmark
(`benchmarks/fitness-baseline/`) and their docs are in cloview-examples, which expects
this repository next to it (`../cloview-core`).

## Working on cloview itself

```bash
clj -M:test                    # JVM unit tests: portable suites, key tool, initializer, cljfx and static_check
clj -M:static-check            # checks calls, arities, architecture and portability rules across platforms
clj -M:smoke-javafx            # off-screen JavaFX smoke -> verify/out/03-jvm-cljfx-smoke.json
clj -M:run-javafx              # the Greeter on JavaFX
clj -M:license keygen --kid 2026-1   # licence signing keys (docs/LICENSING.md §9)
```

With babashka, `bb tasks` lists everything, including `bb test:clr`, `bb smoke:wpf` and
`bb run:wpf` for WPF (and opt-in Flutter tasks in
[`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md)).

On Windows, the verification harness runs all checks (`-SkipFlutter` runs the JVM + CLR
desktop suite):

```powershell
powershell -ExecutionPolicy Bypass -File .\verify\run-windows-checks.ps1 -SkipFlutter
```

The example apps' tasks (`bb fitness:test`, `bb quant:test`, `bb run:fitness:wpf`, …) and
their Windows harness run in cloview-examples.

## Using the modules without `bb init`

Until releases are published, depend on a local checkout. A git dependency on this
repository with `:deps/root` also works for the JVM. For cljr it is unverified and
probably broken, because cljr resolves a relative `:deps/root` against the working
directory (STAGE_2_1_DESIGN.md §5.6).

- **JVM (JavaFX):** `{:deps {cloview/javafx {:local/root "../cloview-core/modules/javafx"}}}`
  brings core, fx and cljfx. Add `cloview/bridge` or `cloview/licensing` the same way.
  As a git dependency, the lib name gives the URL for one module, and several modules
  need a name each:

  ```clojure
  {:deps {io.github.echojustus/cloview-core {:git/sha "<commit>" :deps/root "modules/javafx"}}}

  {:deps {cloview/javafx {:git/url "https://github.com/echojustus/cloview-core.git"
                          :git/sha "<commit>" :deps/root "modules/javafx"}
          cloview/bridge {:git/url "https://github.com/echojustus/cloview-core.git"
                          :git/sha "<commit>" :deps/root "modules/bridge"}}}
  ```
- **WPF (ClojureCLR):**
  1. Copy `modules/wpf/host-template/` (`bb init --target wpf` does this for you).
  2. Stage your sources the way `bb wpf:sync` does.
  3. Run `CloViewHost.exe --ns your.app.main`.

  Your namespace provides `start!`, plus `run-headless-smoke!` and `run-tests!` for the
  verification modes.
- **Flutter (ClojureDart, opt-in frozen target):** see
  [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md) §6.

## Requirements

| Host / Tool | Requirement |
|---|---|
| JVM (JavaFX) | JDK 11 or newer and the Clojure CLI. **JDK 21+ recommended.** cloview pins no JavaFX version: it uses the JavaFX that cljfx 1.10.363 brings for the running JDK (`modules/javafx/deps.edn`). On JDK 11 the newest JavaFX LTS line is 17, listed as LTS "until Oct 2026" ([Gluon](https://gluonhq.com/products/javafx/), read 2026-10-25) |
| WPF (ClojureCLR) | Windows 10/11 with the .NET 10 SDK (9 or 8 accepted) and the NuGet `Clojure` 1.12.6 package, restored by the build |
| Flutter *(opt-in)* | Feature-frozen V1 baseline: Flutter ≥ 3.35 and ClojureDart `0.9.20261002` ([`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md)) |
| ops tools, CI summary | Python 3 (optional) |
| Babashka | needed for a generated project's tasks (`bb dev`, `bb target:add`, `bb test:clr`, …). Without it, `clojure -M:init` creates a project, `clojure -M:test` runs its shared tests, `clojure -M:run` in `javafx/` starts a JavaFX app, and the Windows harness needs only PowerShell |

## Working in this repository (people and Claude Code)

Claude Code reads [`CLAUDE.md`](CLAUDE.md); operator agents that run job tickets (Codex
and others) read [`AGENTS.md`](AGENTS.md). How the work is divided:
[`docs/DEVELOPMENT_WORKFLOW.md`](docs/DEVELOPMENT_WORKFLOW.md). How a Claude Code session's
work becomes commits (the session never commits or pushes):
[`docs/DELIVERY_DESIGN.md`](docs/DELIVERY_DESIGN.md) and
[`docs/COLLABORATION.md`](docs/COLLABORATION.md).

- **Shared code is `.cljc`.** Desktop JVM + CLR portability rules
  ([`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) §6) apply everywhere:
  - no `compare-and-set!` with a literal expected value (use `swap-vals!`);
  - ordinal string order (`cloview.core.order`);
  - no `str` of doubles in UI or JSON;
  - ASCII case changes for identifiers (`cloview.core.text`);
  - no type hints on struct locals in `.cljr`.

  The frozen V1 modules (`core`, `fx`, `flutter`, `bridge`, `licensing`),
  `starter/templates`, `examples/greeter` and any `--app` carrying a `flutter/` folder
  also keep the ClojureDart rules (`:cljd` first in reader conditionals, symbols within
  `verify/cljd/cljd-publics.edn`, no top-level side effects; see
  [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md)). Desktop-only apps without a
  `flutter/` folder are automatically exempt in `clj -M:static-check`.
- **Every change should keep these green:**
  - `clj -M:test`;
  - `clj -M:static-check`;
  - the JavaFX smoke (`clj -M:smoke-javafx`).

  On Windows, also the CLR checks (`bb test:clr` and `bb smoke:wpf`, or harness steps
  04–05; plus step 06 when touching the frozen Flutter scope). A change to a module's API
  should also keep cloview-examples green (`clj -M:fitness`, `clj -M:quant-test` and
  `clj -M:static-check` there).
- **Host-only code** belongs in the host modules or in an example's `javafx/` / `wpf/`
  folders (plus `flutter/` on opt-in frozen targets). Never hide host copies of the app in
  reader conditionals.
- **The licences are deliberate.** This repository is EPL-2.0 OR GPL-2.0-or-later;
  cloview-examples is MIT. Do not "harmonise" them (see "License" below).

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

[cloview-examples]: https://github.com/echojustus/cloview-examples
[fitness]: https://github.com/echojustus/cloview-examples/tree/main/apps/fitness
[quant]: https://github.com/echojustus/cloview-examples/tree/main/apps/quant
