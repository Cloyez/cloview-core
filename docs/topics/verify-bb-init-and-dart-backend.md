# Topic `verify/bb-init-and-dart-backend`

Branch `verify/bb-init-and-dart-backend` in cloview-core, opened on 2026-12-07 from
`main` at d5fd659 ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Record the passing Windows run of `bb init` across all three targets, Mode B and
`bb target:add`, retire ticket `ops/jobs/20261026-bb-init-windows.md`, cover the Dart
reference backend (`cmd /c dart …` on Windows, `dart …` on POSIX, non-ASCII UTF-8
included) and descendant termination (`:kill!` reaching a grandchild) in
`cloview.bridge.process-test`, and configure `ops/tools/` (`result.py`, `ci_summary.py`,
`test_tools.py`) for UTF-8 `stdout`/`stderr` under `python -I` on Windows locales.

Why: `WINDOWS_VERIFICATION_REPORT.md` §8.5 and the roadmap's P1 item 1 listed four
Windows checks outside the Stage 2-2b harness:

1. `bb init` generated projects on Windows (`20261026-bb-init-windows`);
2. R with `jsonlite` on Windows (covered since 2026-10-26 by `ci/windows-harness-green`);
3. the Dart reference backend through the launcher (`cmd /c dart …`), plus confirming
   in `POLYGLOT_BACKEND_ARCHITECTURE.md` §9 item 2 that process tree termination reaches
   grandchildren on Windows;
4. visual checks of the running apps (`20261026-visual-check`, owner-executed).

On 2026-12-07 `20261026-bb-init-windows` ran all 14 steps green on Windows 11 (build
26300, Developer Mode on, JDK 11.0.32.1, .NET SDK 10.0.404 / runtime 10.0.15, ClojureCLR
1.12.6, Flutter 3.47.8, babashka 1.13.227), and a generated Mode B Dart project (`bb init
--logic backend --backend dart`, including a directory path with spaces) also passed.
Adding `dart-reference-backend-over-stdio` and `kill-terminates-grandchild` to
`cloview.bridge.process-test` turns item 3 into an automated check on Clojure/JVM and
ClojureCLR that skips cleanly when `dart` is not on `PATH`.

## Out of scope

- The owner's visual check (`ops/jobs/20261026-visual-check.md`), which stays open.
- ClojureDart's own process transport (`dart:io` `Process.start`, roadmap P1 item 2),
  which is a separate `bridge/` topic.
- Changes to dated verification reports (`docs/WINDOWS_VERIFICATION_REPORT.md`).

## Done when

- `cloview.bridge.process-test` exercises `dart-reference-backend-over-stdio` (including
  non-ASCII UTF-8 round-trip) and `kill-terminates-grandchild` on Clojure/JVM and on
  ClojureCLR in the real WPF host on Windows, `ops/tools/test_tools.py` passes under
  `python -I` on Windows, and `clojure -M:static-check` is clean;
- `ops/jobs/20261026-bb-init-windows.md` is archived byte-for-byte outside the
  repository and removed from `ops/jobs/`;
- `ROADMAP_AND_EXTENSIONS.md`, `DEVELOPMENT_WORKFLOW.md` and
  `POLYGLOT_BACKEND_ARCHITECTURE.md` record what has now run on Windows and what remains.
