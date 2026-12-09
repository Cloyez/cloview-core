# Topic `docs/developer-manual-and-stage4`

Branch `docs/developer-manual-and-stage4` in `cloview-core`, opened on 2026-12-09 from
`main` at `1ebeb88` ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Author Cloview's comprehensive Developer Manual and living Component Catalog, document the
Stage 4 rich-document, high-frequency streaming, and agentic desktop component contracts,
align `docs/selector.html` with `cloview.bridge.plot` / `cloview.bridge.plot-r`, and slim
`README.md` for faster first-time developer onboarding while preserving all maintainer and
license notes:

1. **Living Component Catalog (`docs/COMPONENTS.md`):**
   - Document the canonical view model (`v1-tags` + `desktop-tags` = `all-tags`), composite
     expansion (`cloview.core.components/register!` vs function heads), `:key`, `:test-id`,
     parent slot `layout-keys` & `effective-grow`, `cloview.core.style` +
     `cloview.core.theme` (`:fluent`, `:gnome`, `:modern` in `:light` / `:dark`),
     `cloview.core.memo/memo-view`, and a consistent extension template for adding new
     components.
   - Provide complete API, layout, host-caveat (including WPF `WebView2` HWND airspace,
     JavaFX Scene CSS `.cloview-btn-*` variants, anti-ellipsis `:min-width`, all-`{:fr w}`
     `:percent-width` grid parity, and `:cloview/scroll-pane` `~104 px`/notch wheel
     normalization), and runnable `.cljc` examples across every canonical layout tag, V1
     control/shell composite, Stage 3+ `desktop-tags` primitive (`:ui/progress`,
     `:ui/slider`, `:ui/divider`, `:ui/text-area`, `:ui/interactive-plot`, `:ui/webview`),
     `cloview.core.components`, `cloview.bridge.plot` / `cloview.bridge.plot-r`,
     `cloview.licensing.ui`, and `cloview.core.memo`.
   - Pre-allocate Stage 4 component design contracts (`:ui/markdown-view` hybrid Markdown +
     sanitized HTML + KaTeX viewer, `:ui/stream-view` + `cloview.core.stream` Control-Plane /
     Data-Plane split with monotonic `:seq` continuity, `:cloview/task-steps`,
     `:cloview/approval-banner`, and converged `AtlantaFX`/`JMetro` + `iNKORE.UI.WPF.Modern`
     desktop controls).
2. **Comprehensive Developer Manual (`docs/DEVELOPER_MANUAL.md`):**
   - Walkthrough of flagship Mode B polyglot reference applications in `cloview-examples`
     (`apps/analytics` and `apps/fund`), covering JavaFX & WPF commands, startup and live
     runtime engine switching (`:backend/stop` single-process discipline across `Scicloj`,
     `R`, and `Python`), and 3-chart synchronized X-axis date-range zooming across Tier 1
     `:ui/interactive-plot` and Tier 2 `:ui/webview` (`:fill-width? true`).
   - Full Mode A vs Mode B hybrid desktop guide (`cloview-bridge/1`, `backend-manifest.json`,
     `cloview.bridge.loopback`, workers in Clojure/Scicloj, R, Python, Java, and
     ClojureCLR/.NET including `System.IO` vs PowerShell Runspaces vs `bb` + `babashka.fs`,
     `cloview.bridge.plot` vs `cloview.bridge.plot-r`, and `cloview.licensing`).
   - Store/handler/effects architecture, Single-Primary-Target daily workflow rule, UI
     Responsiveness Fast-Path Cookbook, manual `:local/root` / `:git/url` + `:deps/root` &
     `CloViewHost` setup, `.cljc`/`.cljr` portability checklist, toolchain requirements, and
     AI Prompt Builder Workflows 1 & 2 + Presets A-D.
3. **Roadmap, 5-Locale Selector & Slimmed `README.md` (`docs/ROADMAP_AND_EXTENSIONS.md`,
   `docs/selector.html`, `README.md`):**
   - Update `docs/ROADMAP_AND_EXTENSIONS.md` (§1, §2.1, §2.5, and new §3 Stage 4 component
     roadmap, replacing all emoji checkmarks with plain `Verified`).
   - Update legacy pre-split R plot namespace strings across all five locales (`en`, `fr`,
     `zh-CN`, `zh-HK`, `zh-TW`) in `docs/selector.html` to `cloview.bridge.plot` /
     `cloview.bridge.plot-r` while keeping DOM IDs and JS state keys intact.
   - Reorganize `README.md` into a concise user-facing onboarding overview (highlighting
     `Fitness`, `Quant`, `Analytics`, `Fund`, and `Greeter`, linking prominently to
     `docs/DEVELOPER_MANUAL.md` and `docs/COMPONENTS.md`, preserving the verbatim
     `EPL-2.0 OR GPL-2.0-or-later` `## License` section, and moving project status and
     maintainer/AI rules to the bottom appendix).

## Out of scope

- Modifying any Clojure, ClojureCLR, or frozen ClojureDart (`modules/flutter/`) source files.

## Done when

- `docs/COMPONENTS.md`, `docs/DEVELOPER_MANUAL.md`, `docs/ROADMAP_AND_EXTENSIONS.md`,
  `docs/selector.html`, `docs/topics/docs-developer-manual-and-stage4.md`, and `README.md`
  contain `0` emoji (`U+2600..U+27BF` or `U+1F000+`) and `0` legacy pre-split R plot
  namespace references;
- `docs/selector.html` preserves 100% key parity across `en`, `fr`, `zh-CN`, `zh-HK`, and
  `zh-TW` and passes JavaScript syntax verification;
- `clojure -M:static-check` passes all 5 passes with `0` problems, `clojure -M:test` passes
  with `0` failures, and `bb clean` leaves no temporary build artifacts.
