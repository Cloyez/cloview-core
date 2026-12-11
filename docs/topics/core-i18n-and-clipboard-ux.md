# Topic `core/i18n-and-clipboard-ux`

Branch `core/i18n-and-clipboard-ux` in `cloview-core`, opened on 2026-12-10 from `main`
([COMPONENTS.md](../COMPONENTS.md) §3, §5.1, §5.5; [DEVELOPER_MANUAL.md](../DEVELOPER_MANUAL.md) §3.5).

## Scope

Implement a pure `.cljc` multi-language (`i18n`) engine, built-in composite localization and
`:cloview/locale-switcher`, cross-host system clipboard effects (`cloview.fx.clipboard`),
selectable read-only `:ui/text` (`:selectable? true`), and desktop right-click `:context-menu`
across `modules/core`, `modules/fx`, `modules/javafx`, and `modules/wpf` without touching
`modules/flutter`:

1. **First-class `.cljc` `i18n` engine (`cloview.core.i18n`, `i18n_test.cljc`):**
   - Neutral self-named script defaults (`default-locale-options`: `English`, `繁體中文`,
     `简体中文`) and `locale-label` with zero region pointing.
   - Culture-invariant BCP 47 tag normalization (`normalize-locale`) and deterministic parent
     fallback chains (`fallback-chain`, keeping `:zh-Hant` and `:zh-Hans` script roots
     distinct before falling back to `:en`).
   - Entry-major, locale-major, and `{:entries ... :by-locale ...}` catalog normalization
     (`make-catalog`), deep `merge-catalogs`, regex-free `{placeholder}` `interpolate`,
     translators `t` / `tr`, store helpers (`locale`, `effective-locale`, `set-locale-in-db`,
     `handlers`, `register!`), and `built-in-catalog` covering Cloview composite controls
     across `:en`, `:zh-Hant`, and `:zh-Hans`.
2. **Core & host `i18n` integration (`memo.cljc`, `components.cljc`, `javafx/app.clj`, `wpf/app.cljr`):**
   - `cloview.core.memo/memo-view` includes `i18n/*locale*` in its single-entry cache key so
     live locale switches invalidate memoized subtrees automatically.
   - Localized fallback defaults in `chip-group`, `month-grid`, `task-steps`,
     `approval-banner`, `diff-preview`, and `collapsible-drawer` (keeping `:en` 100% identical
     to prior defaults), plus first-class `:cloview/locale-switcher` (`:pills` and `:select`).
   - Both `cloview.javafx.app` and `cloview.wpf.app` bind `i18n/*locale*` to
     `(i18n/effective-locale opts db)` (including `:locale` in `cv/*design-spec*` on JavaFX)
     and dynamically update window titles via `:title-fn` or `(:cloview/title db)`.
3. **Cross-host system clipboard (`cloview.fx.clipboard`, `clipboard_test.cljc`):**
   - `:cljd`-clean `cloview.fx.clipboard` providing `copy-text!`, `read-text`,
     `last-copied-text`, `reset-memory-clipboard!`, `set-backend!`, effects `:clipboard/copy`
     and `:clipboard/read`, and coeffect `:clipboard`.
   - Wired in `cloview.javafx.app/install-effects!` (`javafx.scene.input.Clipboard`) and
     `cloview.wpf.app/install-effects!` (`System.Windows.Clipboard/SetDataObject` with
     `copy = false` wrapped safely on the WPF UI `Dispatcher`).
4. **Selectable `:ui/text` & desktop `:context-menu` (`javafx/cljfx.clj`, `javafx/lifecycles.clj`, `javafx/app.clj`, `wpf/hostops.cljr`):**
   - `:ui/text {:selectable? true}` renders `:cloview/selectable-text` on JavaFX (a read-only,
     non-focus-traversable, transparent `TextField` auto-sized to exact glyph width via a
     synchronized `javafx.scene.text.Text` helper, or read-only `TextArea` when `:wrap? true`)
     and a borderless, transparent read-only `TextBox` on WPF.
   - `:context-menu` attaches native `ContextMenu` items (`MenuItem` + `SeparatorMenuItem` /
     `Separator`) on both `Control`-backed tags and `Region` / `Border` containers (including
     forwarding `:context-menu` on `:cloview/card`, `:cloview/stat-card`, and
     `:cloview/callout`).
5. **Verification (`test_runner.cljc`, `greeter.javafx.smoke`, `greeter.wpf.main`):**
   - Added `cloview.core.i18n-test` and `cloview.fx.clipboard-test` to portable suites (JVM &
     ClojureCLR), extended `components_test.cljc` and `cljfx_test.clj`, and added end-to-end
     off-screen smoke assertions on both JavaFX and WPF.

## Out of scope

- Modifying `modules/flutter` or any file outside `cloview-core`.

## Done when

- `clojure -M:static-check` passes all 5 passes (`clj`, `cljd`, `cljd-coverage`,
  `cljd-host-pass`, `cljr`) with `0` problems;
- `clojure -M:test` passes with `0` failures and `0` errors;
- `clojure -M:smoke-javafx` reports `OK`;
- `verify\run-windows-checks.ps1 -SkipFlutter` passes all steps (including ClojureCLR unit
  tests and WPF off-screen GUI smoke) with `0` untracked build artifacts, `0` emoji, and `0`
  missing SPDX headers.
