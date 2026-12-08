# Flutter (ClojureDart) target: opt-in, feature-frozen V1 baseline

cloview ships a complete V1 host adapter for **Flutter** through
[ClojureDart](https://github.com/Tensegritics/ClojureDart) (`modules/flutter`). Starting in
Stage 3, **Clojure/JVM (JavaFX)** and **ClojureCLR (WPF)** are cloview's active primary
desktop targets, while the Flutter target is kept on `main` as an **opt-in, feature-frozen
V1 baseline** ([`docs/STAGE_2_2_DECISIONS.md`](STAGE_2_2_DECISIONS.md) item 108).

## 1. Status and why early Flutter work concludes here

At the close of V1 parity, the Flutter target passes every verification suite on Windows
(Flutter 3.47.8, ClojureDart `0.9.20261002`):

- **Core UI, store and effects** (`modules/core`, `modules/fx`, `modules/flutter`): every
  V1 canonical tag, controlled `TextField` caret/IME preservation, keyed reconciliation and
  effect runners (`http`, `shared_preferences`, `path_provider`, timers).
- **Mode B polyglot backends** (`modules/bridge`, decision 105): desktop child-process
  transport (`dart:io` `Process.start`) with real Java and Dart child processes, UTF-8
  round-trip, oversize-line skipping, descendant termination and `:r/plot` rendering.
- **Offline licensing** (`modules/licensing`, decision 106): ES256 verification and HMAC
  trial sealing via `package:crypto` and `package:pointycastle`, explicit P-256 curve-point
  validation, desktop `device/machine-id` and the canonical unlock dialog.
- **Project initializer** (`starter`): `bb init --target flutter` (Mode A, Mode B and
  `--with licensing`) and `bb target:add flutter`.
- **Reference applications**: `examples/greeter/flutter` in this repository, plus
  `apps/fitness/flutter` (47 Dart tests and 37/37 business oracles) and
  `apps/quant/flutter` (widget test and Dart-to-Java JSON-RPC parity) in
  [cloview-examples](https://github.com/echojustus/cloview-examples).

Early ClojureDart / Flutter development concludes at this V1 milestone for three technical
reasons:

1. **Language semantics and macro host-pass evaluation.** ClojureDart diverges
   substantially from Clojure/JVM and ClojureCLR. Its macro host pass reads `.cljc` files
   on a JVM host with reader features `#{:cljd :cljd/clj-host :clj}` active simultaneously
   (requiring `:cljd` before `:clj` in every reader conditional and `:cljd nil` on
   top-level host-only forms). It compiles definitions only (top-level side effects never
   run), represents characters as 1-character strings, equates integer and floating-point
   values (`(= 2 2.0)` is `true`), and uses distinct Dart type-hint and generic interop
   forms (`#/(T args)`).
2. **Standard-library coverage.** ClojureDart (`cljd.*`) implements a narrower and
   sometimes different surface than `clojure.*` on the JVM and CLR. Everyday Clojure
   utilities (`format`, `slurp`, `spit`, `locking`, `with-redefs`, `pmap`, `agent`, refs,
   `bigdec`, and JVM/CLR I/O APIs) do not exist in `cljd.core`, constraining every shared
   `.cljc` file and shared test suite that compiles to Dart.
3. **AOT transpilation model and SDK toolchain.** Flutter projects require an ahead-of-time
   ClojureDart-to-Dart transpilation step (`clj -M:cljd compile`), a generated Flutter
   scaffold (`flutter create`), pub package management (`pubspec.yaml` without module-level
   pubspec bridges because `flutter.bat` strips JSON quotes on Windows), Windows Developer
   Mode for plugin symlinks, and Visual Studio C++ desktop workloads. That workflow differs
   markedly from the direct Clojure/JVM (`cljfx`) and ClojureCLR (`CloViewHost`) desktop
   development loop.

## 2. Freeze policy

- **Kept intact and green on `main`.** `modules/flutter`, `bb init --target flutter`,
  `bb target:add flutter`, `examples/greeter/flutter`, and `cloview-examples`'s
  `apps/fitness/flutter` and `apps/quant/flutter` remain supported and verified.
- **No new features.** Unless strictly required to fix a regression in the frozen V1
  baseline, no new tags, capabilities, effects or host integrations will be added to
  `modules/flutter` or `:cljd` branches.
- **Desktop-first default.** New framework capabilities, new desktop modules and new
  example applications target **Clojure/JVM (JavaFX)** and **ClojureCLR (WPF)**
  ([`docs/ROADMAP_AND_EXTENSIONS.md`](ROADMAP_AND_EXTENSIONS.md)).

## 3. Static-check scoping (`verify/static_check.clj`)

`clojure -M:static-check` keeps all three ClojureDart passes (`:cljd`, `:cljd-host-pass`
and `:cljd-coverage`) active where Flutter is enabled, and automatically exempts
desktop-only code:

- **Enforced on:**
  - the frozen V1 `cloview-core` modules (`core`, `fx`, `flutter`, `bridge`, `licensing`);
  - `starter/templates/` and `verify/cljd/src/`;
  - any core example `examples/<name>/` that contains a `flutter/` folder
    (`examples/greeter`);
  - any `--app` application `<app>/` that contains an `<app>/flutter/` folder (such as
    `apps/fitness` and `apps/quant` in `cloview-examples`).
- **Automatically exempt:**
  - any `--app` application `<app>/` that omits `<app>/flutter/`;
  - any future desktop-only `modules/<mod>/` outside `frozen-cljd-modules` (and any
    `examples/<name>/` without `flutter/`).

Exempt desktop-only apps and modules are still checked on `:clj` and `:cljr` (var
existence, call arities, architecture boundaries, portable `compare-and-set!`, and
ClojureCLR value-type local hints), while remaining free to use `#?(:clj ... :cljr ...)`
and the full Clojure/JVM + ClojureCLR standard libraries.

## 4. Requirements

| Requirement | Notes |
|---|---|
| **Flutter SDK >= 3.35** | `3.47.x` stable recommended. ClojureDart `0.9.20261002` uses Flutter APIs added in 3.35 (such as `AlignmentGeometry.topLeft`). `bb flutter:check` and step 06 of `verify/run-windows-checks.ps1` verify the installed version. |
| **ClojureDart `0.9.20261002`** | Pinned git dependency (`247b3c2c5f2af8378e49a8f1271fb4e45e4a6982`), resolved automatically by the Clojure CLI (`git` must be on `PATH`). |
| **Windows Developer Mode** | Required on Windows (`start ms-settings:developers`) so Flutter can create plugin symlinks (`shared_preferences`, `path_provider`) when running a desktop window (`bb run:flutter`). Compiling and `flutter test` work without plugin symlinks. |
| **Visual Studio 2022 C++ workload** | *Desktop development with C++* is needed only to run the native Windows Flutter desktop binary (`bb run:flutter -d windows`), not for `bb test:flutter`. |

## 5. Commands

### Project initializer (`bb init`)

```bash
bb init ../my-app --target flutter                              # Flutter as primary target
bb init ../my-app --target flutter --logic backend --backend dart
bb init ../my-app --target flutter --with licensing             # adds crypto + pointycastle
bb target:add flutter                                           # add flutter/ to an existing project
```

### Repository tasks (`cloview-core`)

```bash
bb flutter:check          # verify Flutter >= 3.35 is on PATH
bb flutter:prepare        # stage target/flutter-greeter, cljd init and flutter pub add
bb test:flutter           # ClojureDart compile + Greeter, bridge and licensing tests on Dart
bb run:flutter            # Greeter on Flutter (default: -d windows; pass -d <device> for others)
bb diag:flutter           # recompile target/flutter-greeter printing full cause chains on error
```

### Windows verification harness

`verify/run-windows-checks.ps1` runs Flutter compilation and widget tests in step 06. Pass
`-SkipFlutter` when verifying JVM (JavaFX) and CLR (WPF) only:

```powershell
powershell -ExecutionPolicy Bypass -File .\verify\run-windows-checks.ps1 -SkipFlutter
# or with babashka:
bb verify -SkipFlutter
```

Pass `-FlutterUpgrade` only when opting in to running `flutter upgrade` automatically when
the installed SDK is older than 3.35.

## 6. Manual `deps.edn` setup without `bb init`

Add `cloview/flutter` alongside the pinned `tensegritics/clojuredart` coordinate in your
Flutter target's `deps.edn` (see `examples/greeter/flutter/deps.edn` for a complete file):

```clojure
{:paths ["src"]
 :deps {tensegritics/clojuredart {:git/url "https://github.com/tensegritics/ClojureDart.git"
                                  :git/tag "0.9.20261002"
                                  :git/sha "247b3c2c5f2af8378e49a8f1271fb4e45e4a6982"}
        cloview/flutter {:local/root "../cloview-core/modules/flutter"}}
 :aliases {:cljd {:main-opts ["-m" "cljd.build"]}}
 :cljd/opts {:kind :flutter
             :main your.app.flutter.main}}
```

Initialize the Flutter scaffold and install the Dart packages used by the effect runners:

```bash
clj -M:cljd init
flutter pub add http shared_preferences path_provider
# When also depending on cloview/licensing:
flutter pub add crypto pointycastle
```

cloview modules intentionally ship no `pubspec.yaml` bridge files because ClojureDart's
pubspec bridge loses JSON quoting when invoked through `flutter.bat` on Windows
([`docs/STAGE_2_2_DECISIONS.md`](STAGE_2_2_DECISIONS.md) item 2).

## 7. Portability rules and V1 platform boundaries

Code inside the frozen ClojureDart scope (§3) must continue to follow the ClojureDart
portability rules in [`docs/ARCHITECTURE.md`](ARCHITECTURE.md) §6:

- **`:cljd` branch first** in every reader conditional that also has `:clj`, and
  `:cljd nil` first on top-level host-only reader conditionals.
- **ClojureDart symbol coverage:** use only vars listed in
  `verify/cljd/cljd-publics.edn` in Dart-compiled files; wrap JVM/CLR-only functions
  (`format`, `slurp`, `spit`, `locking`, `with-redefs`, etc.) in reader conditionals.
- **No top-level side effects:** register store handlers, composites and renderers inside
  an explicit `register!` function called from each entry point.
- **Material shim boundary:** inside `modules/`, only `cloview.flutter.material` may import
  `package:flutter/*`, `package:material_ui/*` or `package:cupertino_ui/*`.
- **Numbers and characters:** in Dart `(= 2 2.0)` is `true` and characters are 1-character
  strings; keep counts as integers and quantities as doubles, and avoid char arithmetic.

Known platform boundaries of the frozen V1 Flutter target:

- **Mobile process transport (`android`, `ios`):** `cloview.bridge.process/spawn` throws
  `ex-info` with `{:reason :unsupported}` synchronously on mobile; desktop Flutter
  (`windows`, `macos`, `linux`) spawns child processes via `dart:io` `Process.start`.
- **Mobile device binding:** `cloview.licensing.device/machine-id` reads OS machine IDs on
  desktop Flutter and returns `nil` on `android` and `ios`.
- **File picker:** `:file/pick` is implemented on JavaFX and WPF; it is not wired to a
  file-picker plugin on the frozen Flutter baseline.
