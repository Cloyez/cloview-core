# Topic `bridge/plot-and-widgets`

Branch `bridge/plot-and-widgets` in `cloview-core`, opened on 2026-12-08 from `main` at
`d1e6e05` ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Implement Stage 3 Priority 4 Tier 2 — Interactive HTML/JS Widget Islands (`:ui/webview`,
unified `window.cloview` bidirectional JS bridge on JavaFX `WebView` and WPF `WebView2`,
R `"widget/render"` & `"widget/list"` for CRAN `htmlwidgets`) and split the Mode B
visualization client into language-agnostic `cloview.bridge.plot` plus R-specific
`cloview.bridge.plot-r` (retiring `cloview.bridge.rplot`, decision 112) without touching
the frozen V1 Flutter baseline (`modules/flutter`) or `cloview-examples`:

1. **Canonical desktop `:ui/webview` tag (`cloview.core.tree`):**
   - Add `:ui/webview` (`:events {:on-message :value :on-load :value :on-error :value}`) to
     `desktop-tags` while keeping `v1-tags` untouched at 21 keys, and include `:ui/webview`
     in `width-hungry` and `height-hungry` so unsized WebViews fill `:ui/row` and
     `:ui/column` slots while explicit `:width`/`:height` props or `:style` dimensions
     stay exact.
2. **Dual-host `:ui/webview` & unified `window.cloview` JS contract (`modules/javafx`,
   `modules/wpf`):**
   - **JavaFX (`cloview.javafx.cljfx`, `cloview.javafx.webview`, `cloview.javafx.lifecycles`):**
     keep `cljfx.clj` 100% pure data (`:cloview/webview` snapshot-tested in `cljfx_test.clj`);
     wrap `javafx.scene.web.WebView` inside `StackPane`, retain strong references to
     `CloViewJsBridge` on both `StackPane` and `WebView` properties maps so JVM GC never
     collects OpenJFX WebKit's weak JNI `JSObject.setMember` callback, and inject a
     pre-`SUCCEEDED` `window.__cloviewQueue` shim for inline `{:html ...}` scripts.
   - **WPF (`CloViewHost.csproj`, `cloview.wpf.hostops`, `cloview.wpf.webview`):** add
     `Microsoft.Web.WebView2` (`1.0.2903.40`) to `CloViewHost.csproj`, resolve
     `cloview.wpf.webview` lazily on `:ui/webview` in `hostops.cljr`, and use runtime
     assembly/type reflection + `System.Linq.Expressions.Expression` event delegates with
     graceful `Border > TextBlock` + `:on-error` fallback so existing consumer `.csproj`
     hosts without `Microsoft.Web.WebView2` (such as `Fitness.csproj` and `Quant.csproj`)
     continue to build and pass 100% unchanged.
   - **Unified JS surface:** `window.cloview.postMessage(payload)` -> decoded Clojure
     `:on-message`; `:bridge-data` -> `window.cloview.onHostData(fn)`,
     `window.cloview.hostData`, and `CustomEvent('cloview:host-data', {detail: data})`.
3. **Language-neutral `cloview.bridge.plot` + R-specific `cloview.bridge.plot-r` (retiring
   `rplot.cljc`):**
   - `cloview.bridge.plot` (`plot_test.cljc`): language-agnostic Mode B client for Scicloj,
     R, Python, Julia, etc. (`[:cloview/plots id]`, `[:cloview/widgets id]`, `:plot/render`,
     `:widget/render`, single-in-flight `:pending` coalescing, `plot-view`,
     `interactive-plot-view`, and `widget-view`, 100% `:cljd`-clean).
   - `cloview.bridge.plot-r` (`plot_r_test.cljc`): R companion module (`plot-r/manifest`,
     `plot-r/install!`, `:r/plot` and `:r/widget` convenience aliases, plus live R 4.6.2
     subprocess verification).
4. **R worker `"widget/render"` & `"widget/list"` (`modules/bridge/backends/r/backend.R`,
   `plots.R`):**
   - Load `widget_*` functions alongside `plot_*`, report `widget/render`, `widget/list` and
     `htmlwidgets` / `plotly` / `ggiraph` flags in `$/initialize`, serialize widgets via
     `htmlwidgets::saveWidget(..., selfcontained = FALSE, libdir = "lib")` (no `pandoc`
     required), inject `<script id="cloview-widget-bridge">` for bidirectional `plotly` and
     `ggiraph` messaging, and provide `widget_plotly_bars` and `widget_girafe_bars` in
     `plots.R`.
5. **Live off-screen WebView smoke tests (`examples/greeter/javafx`, `examples/greeter/wpf`):**
   - Exercise `:ui/webview` end-to-end off-screen on both JavaFX (`WebView`) and WPF
     (`WebView2`), verifying `:on-load`, JS `postMessage` -> Clojure `:on-message`, Clojure
     `:bridge-data` -> JS `onHostData` -> JS `postMessage` round-trip echo, missing-file
     `:on-error`, and clean unmount disposal.

## Out of scope

- Modifying `modules/flutter`, `README.md`, `docs/selector.html`, or any file in
  `cloview-examples`.

## Done when

- `clojure -M:static-check` passes all 5 passes with `0` problems in both `cloview-core` and
  `cloview-examples`;
- `clojure -M:test` and CLR `--run-tests` pass 100% (including `cloview.bridge.plot-test`
  and live R `4.6.2` `cloview.bridge.plot-r-test` for both `plotly_bars` and `girafe_bars`);
- `clojure -M:smoke-javafx` and WPF `--headless-smoke` pass all checks including live
  bidirectional `:ui/webview` round-trips;
- `cloview-examples` `verify\run-windows-checks.ps1` passes 100% unchanged, proving full
  backward compatibility for existing consumer `.csproj` hosts without `WebView2`.
