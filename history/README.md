# Cloview Engineering History & Design Archive

Historical architecture records, early feasibility studies, collaboration workflows, Windows verification reports, and branch-level topic notes for `cloview-core`.

For active user and developer documentation, visit the **Official Trilingual Manual** at [`https://cloyez.github.io/cloview-core/`](https://cloyez.github.io/cloview-core/) (built from [`docs/`](../docs/) with `clogem-press`).

---

## 1. Stage Design Records, Roadmap & Verification Reports

| Document | Scope |
|---|---|
| [`STAGE_2_1_DESIGN.md`](STAGE_2_1_DESIGN.md) | Stage 2-1 design record: `CloViewHost` `[STAThread]` C# bootstrap, `HostOps` headless reconciler, layout rules (`effective-grow`), and controlled text input caret/IME preservation. |
| [`STAGE_2_2_DECISIONS.md`](STAGE_2_2_DECISIONS.md) | Numbered architectural decision log across Stages 2-2, 2-2b, and Stage 3+ (with evaluated alternatives). |
| [`ROADMAP_AND_EXTENSIONS.md`](ROADMAP_AND_EXTENSIONS.md) | Shipped Stage 3 desktop baseline, Stage 4 rich-document/streaming/agentic component roadmap, Avalonia 12 & JDK Panama GTK 4 (`Libadwaita`) host evaluations, and store packaging notes. |
| [`WINDOWS_VERIFICATION_REPORT.md`](WINDOWS_VERIFICATION_REPORT.md) | Verification report covering Stage 2-1, 2-2, and 2-2b Windows harness runs (`verify/run-windows-checks.ps1`). |

## 2. Maintainer & Session Workflow Records

| Document | Scope |
|---|---|
| [`DEVELOPMENT_WORKFLOW.md`](DEVELOPMENT_WORKFLOW.md) | Division of roles across GitHub Actions CI, local Windows verification agents, coding sessions, and repository maintainers. |
| [`DELIVERY_DESIGN.md`](DELIVERY_DESIGN.md) | Commit-delivery protocol from read-only / clean-working-tree coding sessions to reviewed repository commits. |
| [`COLLABORATION.md`](COLLABORATION.md) | Maintainer's operational manual for managing coding sessions and reviewing changes. |

## 3. Pre-Repository Research & Rejected Approaches (`research/`)

| Document | Scope |
|---|---|
| [`research/01_FEASIBILITY_STUDY_OCT_2026.md`](research/01_FEASIBILITY_STUDY_OCT_2026.md) | Verbatim October 2026 architecture and feasibility study across `cljfx` (JVM), ClojureDart (Flutter), and ClojureCLR (WPF). |
| [`research/02_REJECTED_AND_DEFERRED_APPROACHES.md`](research/02_REJECTED_AND_DEFERRED_APPROACHES.md) | Technical approaches explicitly rejected or deferred so later stages do not re-open settled design questions. |

## 4. Branch-Level Topic Records (`topics/`)

| Topic Note | Branch / Milestone |
|---|---|
| [`topics/bridge-cljd-process-transport.md`](topics/bridge-cljd-process-transport.md) | Desktop `dart:io` `Process.start` child-process transport for `modules/bridge` on ClojureDart. |
| [`topics/bridge-plot-and-widgets.md`](topics/bridge-plot-and-widgets.md) | Language-agnostic `cloview.bridge.plot`, `cloview.bridge.plot-r`, Tier 2 `:ui/webview` islands, and `htmlwidgets`. |
| [`topics/bridge-rplot-interactive.md`](topics/bridge-rplot-interactive.md) | Tier 1 `:ui/interactive-plot`, `cloview.core.plot` `coordmap` hit-testing/brushing, and 60-120 fps native Canvas overlays. |
| [`topics/ci-first-runs-recorded.md`](topics/ci-first-runs-recorded.md) | First recorded Linux CI and multi-repo workflow verification runs. |
| [`topics/ci-windows-harness-green.md`](topics/ci-windows-harness-green.md) | Full green Windows desktop and polyglot verification harness milestone. |
| [`topics/core-fluent-and-visual-system.md`](topics/core-fluent-and-visual-system.md) | Universal design systems (`:fluent`, `:gnome`, `:modern`) and `.NET 9 / .NET 10` WPF Fluent `ThemeMode`. |
| [`topics/core-i18n-and-clipboard-ux.md`](topics/core-i18n-and-clipboard-ux.md) | `cloview.core.i18n`, `:cloview/locale-switcher`, `cloview.fx.clipboard`, selectable `:ui/text`, and desktop `:context-menu`. |
| [`topics/core-webview-races-and-parity.md`](topics/core-webview-races-and-parity.md) | Monotonic `:load-token` race elimination, `WebView2` `UserDataFolder` isolation, and JavaFX/WPF `window.cloview` parity. |
| [`topics/docs-developer-manual-and-stage4.md`](topics/docs-developer-manual-and-stage4.md) | Comprehensive developer manual, component catalog, and Stage 4 component design contracts. |
| [`topics/docs-freeze-flutter-and-roadmap.md`](topics/docs-freeze-flutter-and-roadmap.md) | Feature-freeze of `modules/flutter` at V1 parity and Stage 3+ JavaFX/WPF desktop focus. |
| [`topics/docs-selector-i18n-and-badge.md`](topics/docs-selector-i18n-and-badge.md) | 5-locale interactive Target Host Selector & AI Prompt Builder (`selector.html`) and SVG trade-off matrices. |
| [`topics/javafx-ui-responsiveness-fastpath.md`](topics/javafx-ui-responsiveness-fastpath.md) | `O(1)` `memo-view` subtree fast-path, `120 Hz` JavaFX pulse, and Scene-level `.cloview-btn-*` CSS variants. |
| [`topics/licensing-cljd-crypto.md`](topics/licensing-cljd-crypto.md) | Pure-Dart ES256 and HMAC-SHA256 implementation for `modules/licensing` on ClojureDart. |
| [`topics/stage4-stream-markdown-and-task-ui.md`](topics/stage4-stream-markdown-and-task-ui.md) | Stage 4 `cloview.core.stream`, `:ui/stream-view`, `:ui/markdown-view`, `:cloview/task-steps`, `:cloview/approval-banner`, and `:cloview/diff-preview`. |
| [`topics/starter-bb-classpath-any-depth.md`](topics/starter-bb-classpath-any-depth.md) | Depth-independent relative `:local/root` calculation in `bb init` starter templates. |
| [`topics/verify-bb-init-and-dart-backend.md`](topics/verify-bb-init-and-dart-backend.md) | End-to-end Windows verification of `bb init` Mode B projects and tree termination. |
