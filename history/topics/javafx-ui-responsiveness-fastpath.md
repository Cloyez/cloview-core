# Topic `javafx/ui-responsiveness-fastpath`

Branch `javafx/ui-responsiveness-fastpath` in `cloview-core`, opened on 2026-12-09 from
`main` at `0dd5b0a` ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Eliminate per-keystroke and per-tab-switch full-tree normalization, cljfx translation, and
reconciliation overhead across JavaFX (`modules/javafx`) and ClojureCLR WPF (`modules/wpf`,
`modules/core`), restore `0 ms` native CSS `:hover` / `:pressed` button transitions, and
harden desktop button, grid, and WebView layout behavior without touching the frozen V1
Flutter adapter (`modules/flutter`):

1. **Three-stage `O(1)` `identical?` subtree memoization (`cloview.core.memo/memo-view`,
   `cloview.core.tree`, `cloview.javafx.cljfx`, `cloview.javafx.lifecycles`,
   `cloview.core.reconcile`):**
   - `memo/memo-view` caches a pre-normalized canonical node (`t/normalize`) keyed by
     `(t/components-version)` and explicit data-slice arguments, keeping all `:ui/tab`
     subtrees live and warm (never freezing hidden tabs) while returning the exact
     pointer-identical normalized subtree when its slices are unchanged.
   - `cljfx/translate-cached` reuses `identical?` cljfx description maps in `O(1)` via
     per-renderer `IdentityHashMap` caches (`:raw` and `:keyed`) scoped to `*design-spec*`,
     and `lifecycles/wrap-identical-desc` short-circuits `lifecycle/advance` in `O(1)` when
     `(desc, opts)` are pointer-identical.
   - `reconcile/update-instance` and `reconcile-children` short-circuit pointer-identical
     canonical subtrees and unchanged child slots in `O(1)`, with `:dirty-cells` tracking so
     rejected controlled edits inside a memoized subtree still snap the host control back to
     the store value.
2. **Synchronous FX-thread renderer & `120 Hz` pulse (`cloview.javafx.app`, `deps.edn`,
   `cloview.starter`):**
   - `app/create-renderer` advances `lifecycle/root` synchronously on the current pulse when
     invoked on the JavaFX Application Thread (removing the extra `Platform/runLater` frame
     deferral) and coalesces off-thread or re-entrant updates into at most one queued FX
     turn.
   - Enable `-Djavafx.animation.pulse=120` in `:run-javafx` and generated starter
     `javafx/deps.edn` `:run` aliases.
3. **Store synchronous drain coalescing & WPF frozen brush cache (`cloview.core.store`,
   `cloview.wpf.interop`):**
   - `store/drain!` advances `:current-db` immediately across chained synchronous events
     (`:dispatch` / `:dispatch-n`) and flushes `:app-db` watchers once when the synchronous
     queue drains empty (or in `finally` on an uncaught exception).
   - `wpf.interop/brush` caches and `.Freeze`s `SolidColorBrush` instances by canonical
     color value and `#AARRGGBB` string.
4. **Zero-allocation Scene CSS button variants & JavaFX 11+ stylesheet loading
   (`cloview.javafx.theme`, `cloview.javafx.cljfx`):**
   - Materialize generated Scene stylesheets as content-addressed `file:/...` URIs under
     `${java.io.tmpdir}/cloview-jfx-css/` so JavaFX 11, 17, and 21+ all load design-system
     and variant CSS cleanly without `StyleManager` `data:` URI failures.
   - Emit `.button.cloview-btn-{primary,secondary,subtle,danger}` rules (with `:hover`,
     `:pressed`, and `:focused` pseudo-classes) in Scene stylesheets — including a
     lightweight `modena-variant-uri` on stock Modena — and omit inline background/border
     overrides on same-design `:variant` buttons so hover/press feedback runs natively in
     `0 ms`.
5. **Desktop layout safeguards (`cloview.javafx.cljfx`, `cloview.bridge.plot`):**
   - Default `:ui/button` and `:ui/toggle` `:min-width` to `Double/NEGATIVE_INFINITY`
     (`Region/USE_PREF_SIZE`) unless `:width` or `:min-width` is explicitly provided in
     `:style`, preventing tight `HBox` rows from collapsing button text into `"..."`.
   - When every `:columns` track in `:ui/grid` is `{:fr w}`, emit proportional
     `:percent-width` (`100.0 * w / total-fr`) with `:fill-width true` on each
     `:column-constraints` entry (matching WPF `N*` Star columns 1:1); keep `:hgrow :always`
     with `:fill-width true` for `{:fr w}` tracks in mixed column definitions.
   - Add `:fill-width? true` to `cloview.bridge.plot/widget-view` (and `plot-r/widget-view`)
     so Tier 2 `:ui/webview` widgets omit fixed pixel `:width` and stretch edge-to-edge
     inside responsive cards.

## Out of scope

- Modifying `modules/flutter` (frozen V1 baseline).

## Done when

- `clojure -M:static-check` passes all 5 passes with `0` problems;
- `clojure -M:test` and `clojure -M:smoke-javafx` pass 100%;
- `verify\run-windows-checks.ps1` passes all 6 steps (`01`–`06`) cleanly on Windows 11.
