# Topic `bridge/cljd-process-transport`

Branch `bridge/cljd-process-transport` in cloview-core, opened on 2026-12-07 from `main`
at 9ea40b2 ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Implement `cloview.bridge.process/spawn` on ClojureDart (`dart:io` `Process.start` on
desktop, `{:reason :unsupported}` on Android and iOS), enable `--logic backend` with the
Flutter target in `cloview.starter` (`bb init` and `bb target:add`), and run the bridge,
process and R-plot test suites on Dart/Flutter alongside the Greeter widget tests.

Why: roadmap P1 item 2. `modules/bridge` and `cloview.bridge.rplot` were portable `.cljc`
from Stage 2-2b, waiting only on `cloview.bridge.process/spawn` for `:cljd`
([POLYGLOT_BACKEND_ARCHITECTURE.md](../POLYGLOT_BACKEND_ARCHITECTURE.md) §9). With the
Dart process transport in place, Flutter desktop apps can talk to decoupled Java, C#,
Dart or R backends and render `:r/plot` figures, and `bb init` no longer needs to refuse
`--target flutter --logic backend`.

Design choices (decision 105 in [STAGE_2_2_DECISIONS.md](../STAGE_2_2_DECISIONS.md)):

- `spawn` keeps its synchronous handle contract (`{:send! :close! :kill! :alive? :pid}`)
  on ClojureDart: lines written or `:close!`/`:kill!` calls made before `Process.start`'s
  `Future` resolves are queued in an atom and applied in order once the `Process` arrives;
  an async `Process.start` failure reports `{:reason :spawn :error …}` to `:on-exit`, and
  `cloview.bridge` does not schedule crash restarts for `:spawn` failures (matching
  decision 58 on the JVM and the CLR).
- `stdin` writes raw UTF-8 bytes (`utf8.encode`) directly to the `IOSink` so Windows
  code pages (`systemEncoding`) never touch protocol messages; `stdout` is decoded with a
  streaming `Utf8Decoder` and scanned in bounded memory to enforce `:max-line-chars`;
  `:on-exit` waits for both `stdout` completion and `proc.exitCode`.
- `:kill!` terminates descendants before killing the child (`taskkill /F /T /PID` on
  Windows, `pkill -KILL -P` on POSIX, followed by `ProcessSignal.sigkill`).
- Mobile platforms (`android`, `ios`) continue to throw `ex-info {:reason :unsupported}`
  synchronously.

## Out of scope

- The `tcp` bridge transport (roadmap P2 item 11).
- Bundled portable R assembly tasks (roadmap P2 item 10).
- Licensing crypto on ClojureDart (roadmap P1 item 3, a separate `licensing/` topic).

## Done when

- `cloview.bridge.process/spawn` runs real Java and Dart child backends, enforces
  `:max-line-chars`, kills grandchild processes and reports non-restarting `:spawn`
  failures on ClojureDart (`bb test:flutter`), Clojure/JVM (`clojure -M:test`) and
  ClojureCLR (`bb test:clr`);
- `bb init --target flutter --logic backend` and `bb target:add flutter` on a Mode B
  project generate a complete Flutter Mode B project whose `bb test:flutter` and real
  child-backend round-trip pass on Windows;
- `clojure -M:static-check` (including `modules/bridge/test/` under `cljd-coverage`) is
  clean in both repositories, and the docs record the new host status.
