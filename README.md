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
| Controls | `:ui/text` `:ui/button` `:ui/text-input` `:ui/checkbox` `:ui/switch` `:ui/toggle` `:ui/select` `:ui/image` |
| Composites | `:ui/split-view` `:ui/tabs` / `:ui/tab` `:ui/modal`, plus `chip-group` and `month-grid` (`cloview.core.components`) |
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

## 🏆 Featured Success Stories & Showcase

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
│   │                         style, color, components, order, memo, text
│   ├── fx/         .cljc     effect runners for JVM and CLR (+ frozen Dart), CSV/JSON codec
│   ├── javafx/     .clj      cljfx translation, lifecycles, JavaFX app shell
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
