# Topic `docs/freeze-flutter-and-roadmap`

Branch `docs/freeze-flutter-and-roadmap` in `cloview-core` (opened on 2026-12-08 from
`main` at `cc5340b`) and `cloview-examples` (opened from `main` at `afa5428`)
([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Freeze the ClojureDart / Flutter target (`modules/flutter`, `bb init --target flutter`,
`bb target:add flutter`, `examples/greeter/flutter`, `apps/fitness/flutter`,
`apps/quant/flutter`) on `main` as an opt-in V1 baseline, extract Flutter documentation
out of `README.md` into `docs/FLUTTER_TARGET.md` in both repositories, scope
`verify/static_check.clj`'s ClojureDart checks to the frozen modules and apps carrying a
`flutter/` folder, and realign the Stage 3+ roadmap around five Clojure/JVM (JavaFX) and
ClojureCLR (WPF) desktop priorities.

Why: V1 parity on ClojureDart / Flutter is complete and verified across `core`, `fx`,
`flutter`, desktop `bridge` (decision 105), `licensing` (decision 106), `starter`,
`greeter`, `fitness` and `quant`. Requiring three-host ClojureDart parity on all Stage 3+
work forces every new desktop capability and example app through ClojureDart's divergent
macro host pass (`#{:cljd :cljd/clj-host :clj}`), narrower standard library, AOT Dart
transpilation model and separate Flutter toolchain. Preserving the verified V1 Flutter
surface on `main` as an opt-in frozen baseline while exempting desktop-only apps and
modules from ClojureDart static checks unblocks rapid JVM + CLR desktop iteration without
losing existing Flutter support.

Design choices (decision 108 in [STAGE_2_2_DECISIONS.md](../STAGE_2_2_DECISIONS.md)):

- `docs/FLUTTER_TARGET.md` in `cloview-core` (and a companion `docs/FLUTTER_TARGET.md` in
  `cloview-examples`) consolidates rationale, freeze policy, static-check scoping,
  requirements, commands, manual `deps.edn` usage and ClojureDart portability boundaries.
- `README.md` and `CLAUDE.md` in both repositories center on Clojure/JVM (JavaFX) and
  ClojureCLR (WPF), add `Quant` (`apps/quant`) to `cloview-core/README.md`'s Featured
  Showcase table, and link concisely to `docs/FLUTTER_TARGET.md`.
- `verify/static_check.clj` defines `frozen-cljd-modules`
  (`#{"core" "fx" "flutter" "bridge" "licensing"}`), `core-cljd-entry?` and
  `app-has-flutter?`, keeping `:cljd`, `:cljd-host-pass` and `:cljd-coverage` active on
  the frozen V1 scope and any `--app` containing `<app>/flutter/`, while automatically
  exempting `--app` applications omitting `<app>/flutter/` and future desktop-only
  modules. `cloview.verify.static-check-test` covers both the desktop-only exemption and
  immediate opt-in activation when `<app>/flutter/` is created.
- `docs/ROADMAP_AND_EXTENSIONS.md` records completed early Stage 3 milestones and sets out
  the five active Stage 3+ desktop priorities: (1) JVM/JavaFX + CLR/WPF core track, (2)
  WPF Fluent visual and control modernization (evaluating .NET 9/10
  `PresentationFramework.Fluent` `ThemeMode`, `lepoco/wpfui` and
  `iNKORE-NET/UI.WPF.Modern`), (3) four-angle Avalonia 12 architectural evaluation, (4)
  two-tier interactive R visualization (`interactive-plot-view` native overlay +
  `htmlwidgets` WebView islands), and (5) a dedicated interactive R example app plus
  gallery-wide UI/UX polish (shared `.cljc` design tokens, `AtlantaFX` on JavaFX and
  Fluent on WPF) in `cloview-examples`.

## Out of scope

- Removing or altering any existing Flutter source, template, task or verification step on
  `main`.
- Implementing the Stage 3+ roadmap items themselves (WPF Fluent integration, Avalonia 12
  prototype, interactive `rplot` tiers, or the new R example app).

## Done when

- `clojure -M:static-check` is clean in both `cloview-core` (all frozen modules, `greeter`
  and `starter/templates` checked) and `cloview-examples` (`fitness` and `quant` checked
  across all 26 files);
- `clojure -M:test` passes all suites in `cloview-core`, including
  `cloview.verify.static-check-test`, and `bb test:clr` remains green on ClojureCLR;
- `bb fitness:check` and `bb quant:test` pass in `cloview-examples`;
- decision 108 in `docs/STAGE_2_2_DECISIONS.md` and `docs/ROADMAP_AND_EXTENSIONS.md`
  record the freeze policy and the five Stage 3+ desktop priorities.
