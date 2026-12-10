# Topic `stage4/stream-markdown-and-task-ui`

Branch `stage4/stream-markdown-and-task-ui` in `cloview-core`, opened on 2026-12-10 from `main`
at `9917e94` ([COMPONENTS.md](../COMPONENTS.md) §6).

## Scope

Implement Stage 4 Control-Plane / Data-Plane streaming, offline theme-synchronized Markdown +
sanitized HTML rendering, and airspace-safe agentic workflow composites across `modules/core`,
`modules/javafx`, and `modules/wpf` without touching the frozen V1 Flutter baseline
(`modules/flutter` or `v1-tags`) or `cloview-examples`:

1. **Portable Data-Plane streaming registry (`cloview.core.stream`, `stream_test.cljc`):**
   - `create-registry`, `default-registry`, `set-executor!` (`{:ui-thread? :post!}`), `open!`,
     `append!`, `snapshot`, `subscribe!`, `unsubscribe!`, `reset-stream!`, `close!`, and
     `close-and-evict!` in 100% `:cljd`-clean `.cljc`.
   - Monotonic `:seq` ring-buffer retention (`:max-chunks` default `4000`, advancing
     `:base-seq` on trim so `:seq` never resets or collides).
   - Atomic `snapshot(N) + subscribe(> N)` in a single `swap-vals!` transaction proving zero
     dropped and zero duplicated characters across rapid tab or step switches.
   - Off-thread burst coalescing via `swap-vals!` on `:flush-pending?` so at most one UI-thread
     flush callback is queued per burst, plus causal re-entrancy handling on synchronous UI
     threads.
2. **Offline Markdown + allowlist HTML sanitizer (`cloview.core.markdown`, `markdown_test.cljc`):**
   - `sanitize-html`: culture-invariant pure `.cljc` allowlist HTML sanitizer stripping
     `<script>...</script>`, `<style>...</style>`, `<iframe>`, `<object>`, `<embed>`, `<form>`,
     comments, `on*=` inline JS event handlers, and `javascript:` / `vbscript:` URIs (including
     numeric/named HTML entity-encoded schemes) while preserving semantic HTML tags.
   - `palette-css-vars`: maps `cloview.core.theme/resolve-spec` (`:fluent`, `:gnome`, `:modern`
     in `:light` and `:dark`) to `--cv-*` CSS custom properties.
   - `shell-html`: self-contained 100% offline HTML5 document with strictly ES2018-compatible
     JS supporting headings, inline formatting, fenced code blocks with `[Copy]` buttons, GFM
     tables and alerts (`[!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, `[!CAUTION]`),
     `$...$` / `$$...$$` math blocks, interactive `[domain:...]`, `[doc:...]`, `[ext:...]`
     reference chips, `<a href="...">` click interception, block-frozen incremental streaming
     (`#cv-frozen` + `#cv-tail` preserving DOM identity and text selection), and `< 24 px`
     Smart Follow-Bottom.
3. **Desktop tags (`:ui/markdown-view` & `:ui/stream-view`) on JavaFX and ClojureCLR WPF:**
   - Added `:ui/markdown-view` and `:ui/stream-view` to `cloview.core.tree/desktop-tags`
     (`v1-tags` remains frozen at 21 tags).
   - Wired `cloview.core.stream/set-executor!` in `cloview.javafx.app` and `cloview.wpf.app`.
   - JavaFX (`cloview.javafx.stream-view`, `cljfx.clj`, `lifecycles.clj`): persistent `WebView`
     with zero-reload document/theme updates and block-frozen streaming for `:markdown`, plus
     zero-WebView monospaced read-only `TextArea` with `.appendText`, `:max-lines` trimming,
     `< 24 px` follow-bottom tracking, and clean `unsubscribe!` for `:plain` / `:log`.
   - WPF (`cloview.wpf.webview/post-raw-json!`, `cloview.wpf.stream-view`, `hostops.cljr`):
     cached-reflection `CoreWebView2.PostWebMessageAsString` fast-path (queuing during async
     initialization/navigation and avoiding V8 `ExecuteScriptAsync` compilation overhead),
     graceful read-only `TextBox` fallback if `WebView2` is unavailable, and zero-WebView
     `TextBox` `.AppendText` + `:max-lines` trimming + `ScrollViewer` `< 24 px` Smart
     Follow-Bottom for `:plain` / `:log`.
4. **Portable Stage 4 composites (`cloview.core.components`, `components_test.cljc`):**
   - Added and registered `task-steps` (`:cloview/task-steps`), `approval-banner`
     (`:cloview/approval-banner`, airspace-safe with zero `:ui/modal`), `diff-preview`
     (`:cloview/diff-preview`), and `collapsible-drawer` (`:cloview/collapsible-drawer`) using
     pure canonical `v1-tags` and clean ASCII accessibility indicators.
5. **Cross-host smoke verification (`greeter.javafx.smoke`, `greeter.wpf.main`):**
   - Extended both JavaFX and WPF off-screen smokes to mount and assert the four Stage 4
     composites, `:ui/markdown-view` (XSS sanitization, citation/link/copy events, zero-reload
     Dark Mode CSS sync), and `:ui/stream-view` (`:format :log` background `stream/append!`,
     `:max-lines` trimming, `:stream-id` switch + `unsubscribe!`, and `:format :markdown`
     `#cv-frozen` DOM node preservation).

## Out of scope

- Modifying `modules/flutter` or any file in `cloview-examples`.

## Done when

- `clojure -M:static-check` passes all 5 passes (`clj`, `cljd`, `cljd-coverage`,
  `cljd-host-pass`, `cljr`) with `0` problems;
- `clojure -M:test` passes with `0` failures and `0` errors;
- `clojure -M:smoke-javafx` reports `OK`;
- `verify\run-windows-checks.ps1 -SkipFlutter` passes steps `01` through `05` (including
  ClojureCLR `stream-test`, `markdown-test`, `components-test`, and WPF off-screen GUI smoke)
  and `bb clean` leaves `0` untracked build artifacts, `0` emoji, and `0` missing SPDX headers.
