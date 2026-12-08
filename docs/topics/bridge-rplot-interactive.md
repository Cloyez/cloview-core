# Topic `bridge/rplot-interactive`

Branch `bridge/rplot-interactive` in `cloview-core`, opened on 2026-12-08 from `main` at
`102407e` ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Implement Stage 3 Priority 4 Tier 1 — Native Interactive R Plot Overlay
(`cloview.bridge.rplot/interactive-plot-view`, `:ui/interactive-plot`, zero browser
engine, decision 111) across `modules/bridge`, `modules/core`, `modules/javafx`,
`modules/wpf` and the project documentation without coupling `modules/javafx` or
`modules/wpf` to `modules/bridge` and without touching the frozen V1 Flutter baseline
(`modules/flutter`):

1. **R `coordmap` extraction (`modules/bridge/backends/r/backend.R`, `plots.R`):**
   - Build `ggplot` objects via `ggplot2::ggplot_build` and `ggplot2::ggplot_gtable`,
     draw on the 96-dpi-basis `ragg`/`svglite` device, and convert `grid::deviceLoc`
     panel viewport bounds from bottom-left inches into top-left logical UI pixels
     (`0..width` × `0..height`).
   - Export panel `:domain`, axis `:kind` (`"discrete"`, `"date"`, `"datetime"`,
     `"continuous"`) + major `:ticks`, and up to 400 geometric `:items` (`"bar"` rects and
     deduplicated `"point"` vertices), plus base-R `graphics::par("usr")` / `par("plt")`
     fallback `coordmap`s and safe `tryCatch(..., error = function(e) NULL)` degradation.
   - Add `plot_category_bars` (`geom_col`) to `plots.R` alongside `plot_weight_trend` and
     `plot_histogram`.
2. **Pure `.cljc` coordinate & range-brushing engine (`cloview.core.plot`,
   `cloview.core.tree`):**
   - Implement 100% pure `:cljd`-clean `find-panel`, `data->px`, `px->data`,
     `format-axis-value` (discrete tick snapping, Howard Hinnant civil-from-days ISO dates,
     and integer-math adaptive fixed-point formatting without `(str double)`), `pick-item`,
     `hover-info`, `compute-brush` (`:x`, `:y`, `:xy` with 4px click threshold, panel
     clamping, matched items, sums and summary labels), and `selection->brush` (persisted
     `:selection` reconstruction across resizes), covered by `cloview.core.plot-test`.
   - Keep `cloview.core.tree/v1-tags` untouched at 21 keys and add `:ui/interactive-plot`
     to `cloview.core.tree/desktop-tags`.
3. **60–120 fps JavaFX & WPF native `Canvas` overlays (`cloview.javafx.plot-canvas`,
   `cloview.wpf.plot-canvas`):**
   - Render `:ui/interactive-plot` on JavaFX (`StackPane` > `ImageView` + `Canvas`, pure
     cljfx description in `cloview.javafx.cljfx` + lifecycle in
     `cloview.javafx.lifecycles`) and WPF (`Border` > `Grid` > `Image` + `Canvas` via
     `cloview.wpf.hostops`).
   - Draw accent range fills, matched bar/point highlights, non-overlapping X/Y dynamic
     axis readout badges, floating range summary pills, dashed hover crosshairs, and
     snapped item tooltip cards using `cloview.core.theme` design tokens (`:fluent`,
     `:gnome`, `:modern`), keeping hover repaints 100% local when `:on-hover` is omitted
     and exposing programmatic gesture hooks for headless JavaFX and WPF smoke tests.
4. **Bridge integration & real-R tests (`cloview.bridge.rplot`, `rplot_test.cljc`):**
   - Store `:coordmap` inside `[:cloview/r-plots id :image]` and add
     `rplot/interactive-plot-view` (falling back cleanly to `:ui/image` on `:cljd`).
   - Verify `interactive-plot-view` and real R 4.6.2 `backend.R` `coordmap` extraction
     across `plot_category_bars`, `plot_weight_trend`, `plot_histogram`, and base-R
     `plot_hello` on both Clojure/JVM and ClojureCLR.

## Out of scope

- Modifying `modules/flutter` or any file in `cloview-examples`.
- Implementing Priority 4 Tier 2 (`htmlwidgets` WebView islands, `"widget/render"`).

## Done when

- `clojure -M:static-check` passes with `0` problems across all 5 passes in `cloview-core`
  (keeping `modules/core` and `modules/bridge` 100% `:cljd`-clean) and `cloview-examples`;
- `clojure -M:test` and `bb test:clr` pass all unit suites (including `cloview.core.plot-test`,
  `cloview.javafx.cljfx-test`, and expanded real-R 4.6.2 `cloview.bridge.rplot-test`);
- `bb smoke:javafx` and `bb smoke:wpf` pass all off-screen checks, including
  `:ui/interactive-plot` hover, bar click, `:x`-range brushing, dynamic axis badges,
  persisted `:selection` rendering, and brush clearing.
