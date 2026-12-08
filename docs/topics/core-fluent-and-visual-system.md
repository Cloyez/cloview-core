# Topic `core/fluent-and-visual-system`

Branch `core/fluent-and-visual-system` in `cloview-core`, opened on 2026-12-08 from `main`
at `98fe6ec` ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Implement Round A of the Stage 3+ desktop roadmap across `modules/core`, `modules/javafx`
and `modules/wpf` without touching the frozen V1 Flutter baseline (`modules/flutter`):

1. **Official built-in WPF Fluent `ThemeMode` default and opt-out (`modules/wpf`):**
   enable `.NET 9 / .NET 10` `PresentationFramework.Fluent` (`ThemeMode`) by default
   (`:fluent? true`, `:theme :light`, plus `:dark` and `:system`) via reflection in
   `CloViewHost` (`Program.cs`) and `cloview.wpf.app` (`make-window`, `mount!`, `start!`)
   with zero third-party WPF UI NuGet packages (`lepoco/wpfui` and
   `iNKORE.UI.WPF.Modern` rejected). Support opt-out via `:fluent? false`, `--no-fluent`
   and `CLOVIEW_WPF_FLUENT=0` (`ThemeMode.None`), documenting that `cloview-core` and
   `cloview-examples` maintain only the Fluent baseline.
2. **Matching Fluent-aligned JavaFX base stylesheet (`cloview.javafx.theme`):**
   generate dependency-free `:light` and `:dark` Fluent-aligned CSS (`data:text/css;base64`)
   applied to `Scene` `:stylesheets` by default in `cloview.javafx.app` (`:fluent? true`,
   with `:fluent? false` / `CLOVIEW_JAVAFX_FLUENT=0` opt-out).
3. **Desktop controls and `:ui/image` `:on-error`:**
   keep `cloview.core.tree/v1-tags` at its exact 21 V1 keys, add optional `:on-error` event
   reporting (`{:src :error}` once per failed `:src`, clearing any previous image cleanly)
   on `:ui/image` across JavaFX and WPF, and add `cloview.core.tree/desktop-tags`
   (`:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`) merged into `all-tags`
   and implemented natively on both JavaFX and WPF.
4. **Canonical visual styles, button variants, portable design tokens and composites:**
   promote `:shadow` and `:cursor` into `cloview.core.style/supported-keys` with JavaFX CSS
   / node cursor and WPF `DropShadowEffect` / `Cursors` translations; add `:variant`
   (`:primary`, `:secondary`, `:subtle`, `:danger`) on `:ui/button`; add portable
   `cloview.core.theme` tokens and helpers; and expand `cloview.core.components` with
   `card`, `badge`, `stat-card`, `section-header` and `callout` (registered as
   `:cloview/*` composite tags).

Design choices are recorded in decision 109 of
[STAGE_2_2_DECISIONS.md](../STAGE_2_2_DECISIONS.md) and
[ROADMAP_AND_EXTENSIONS.md](../ROADMAP_AND_EXTENSIONS.md) §2.1–§2.2.

## Out of scope

- Modifying `modules/flutter` or any file in `cloview-examples`.
- Avalonia 12 architectural evaluation (§2.3) and interactive `rplot` tiers (§2.4–§2.5).

## Done when

- `clojure -M:static-check` passes with `0` problems across all passes in `cloview-core`
  (keeping `modules/core` 100% `:cljd`-clean) and `cloview-examples`;
- `clojure -M:test` and `bb test:clr` pass all unit suites (including `theme-test` and
  real-R `rplot-test` on both JVM and CLR);
- `bb smoke:javafx` and `bb smoke:wpf` pass all Greeter, V1 kitchen-sink, Fluent
  default/opt-out, desktop control, `:shadow`/`:cursor`, button `:variant`, and `:ui/image`
  `:on-error` checks;
- `cloview-examples` `fitness` and `quant` JavaFX and WPF smokes remain green against the
  new default Fluent themes.
