# Topic `core/fluent-and-visual-system`

Branch `core/fluent-and-visual-system` in `cloview-core`, opened on 2026-12-08 from `main`
at `98fe6ec` ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Implement Round A of the Stage 3+ desktop visual system and design-system architecture
across `modules/core`, `modules/javafx`, `modules/wpf` and the project documentation
without touching the frozen V1 Flutter baseline (`modules/flutter`):

1. **Per-host native defaults and universal opt-in design systems (decisions 109–110):**
   - **ClojureCLR / WPF (`modules/wpf`, Windows):** enables Microsoft's built-in `.NET 9 /
     .NET 10` `PresentationFramework.Fluent` (`ThemeMode`: `Light` default, plus `Dark`
     and `System`) by default via reflection in `CloViewHost` (`Program.cs`) and
     `cloview.wpf.app` (`make-window`, `mount!`, `start!`), with opt-out `:fluent? false`
     / `--no-fluent` / `CLOVIEW_WPF_FLUENT=0` (`ThemeMode.None`, classic non-Fluent WPF
     styles unmaintained), opt-in `:design :fluent | :gnome | :modern` (`--design`,
     `CLOVIEW_DESIGN`), and scheduled `iNKORE.UI.WPF.Modern` follow-up for full Fluent 2 /
     WinUI 3 control depth.
   - **Clojure/JVM / JavaFX (`modules/javafx`, Windows / Linux / macOS):** keeps JavaFX's
     native **`Modena`** stylesheet by default when `:design` is omitted (and `:fluent?`
     is not `true`), while supporting opt-in universal presets (`:design :fluent | :gnome |
     :modern` with `:theme :light | :dark` or `:fluent? true`) and custom `:stylesheets`
     URIs via `cloview.javafx.theme`, with planned `JMetro` (`:fluent`) and `AtlantaFX`
     (`:modern`) style incorporation.
   - **Planned GTK 4 + GNOME (`Libadwaita`) via JDK Panama FFM (`modules/gtk`):** recorded
     in `docs/ROADMAP_AND_EXTENSIONS.md` §2.6 for after the active desktop core, R
     interactive visualization and `cloview-examples` R/UI-UX milestones (Stage A Windows
     spike -> Stage B Linux WSL2/Wayland/X11 -> Stage C macOS hardware), defaulting to
     `:design :gnome` (HIG) with best-effort `:fluent` / `:modern` caveats.
2. **Portable multi-design tokens and composites (`cloview.core.theme`,
   `cloview.core.components`):**
   - `cloview.core.theme`: `:fluent`, `:gnome` (Adwaita HIG) and `:modern` (Web / GitHub
     Primer) `:light` and `:dark` palettes, reserved `:apple` (`{:status :planned :targets
     [:macos :ios]}`), and pure canonical style helpers (`design-systems`, `palette`,
     `text-style`, `surface-style`, `card-style`, `badge-style`, `input-style`,
     `button-variant-style`).
   - `cloview.core.components`: five general design-system composites (`card`, `badge`,
     `stat-card`, `section-header`, `callout`) plus four GNOME HIG-inspired composites
     (`header-bar`, `view-switcher`, `preference-group`, `action-row`), all 100% pure
     `.cljc` (`:cljd`-clean) and registered as `:cloview/*` tags in `register!`.
3. **Desktop controls, effects, button variants and `:ui/image` `:on-error`:**
   - Keep `cloview.core.tree/v1-tags` at its exact 21 V1 keys, add optional `:on-error` on
     `:ui/image` (`{:src :error}` once per failed `:src`, clearing any previous image), and
     add `cloview.core.tree/desktop-tags` (`:ui/progress`, `:ui/slider`, `:ui/divider`,
     `:ui/text-area`) merged into `all-tags` across JavaFX and WPF.
   - Promote `:shadow` and `:cursor` into `cloview.core.style/supported-keys`, and support
     `:ui/button` `:variant` (`:primary`, `:secondary`, `:subtle`, `:danger`) across
     JavaFX and WPF.
4. **Interactive Target Host × OS × Design System selector & AI Prompt Builder (`README.md`,
   `docs/selector.html`):**
   - GitHub-native `mermaid` decision flowchart, HTML `<table>` matrix, clickable
     `<details>`/`<summary>` scenario cards and two-workflow AI Prompt Builder (Vibe-Coding
     4-question guided interview prompt + Power-User prepend/append stack constraint
     blocks) in `README.md`, paired with a standalone zero-dependency interactive HTML5
     configurator and live prompt composer in `docs/selector.html`.

## Out of scope

- Modifying `modules/flutter` or any file in `cloview-examples`.
- Implementing `modules/gtk`, `iNKORE.UI.WPF.Modern`, Avalonia 12 (§2.3) or interactive
  `rplot` tiers (§2.4–§2.5) in this branch.

## Done when

- `clojure -M:static-check` passes with `0` problems across all passes in `cloview-core`
  (keeping `modules/core` 100% `:cljd`-clean) and `cloview-examples`;
- `clojure -M:test` and `bb test:clr` pass all unit suites (including multi-design
  `theme-test`, HIG `components-test`, `cljfx-test`, `starter-test`, and real-R
  `rplot-test` on both JVM and CLR);
- `bb smoke:javafx` (verifying `Modena` default + opt-in `:fluent`/`:gnome`/`:modern`,
  custom `:stylesheets` and HIG composites) and `bb smoke:wpf` (verifying WPF `ThemeMode`
  default + opt-in `:design` presets, `:fluent? false` opt-out and HIG composites) pass;
- `cloview-examples` `fitness` and `quant` smokes stay green across JavaFX and WPF.
