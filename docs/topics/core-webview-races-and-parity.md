# Topic `core/webview-races-and-parity`

Branch `core/webview-races-and-parity` in `cloview-core`, opened on 2026-12-08 from `main`
at `1fb7111` ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Harden `:ui/webview` navigation lifecycle races, user-data profile isolation, `:load-token`
message guarding, and `:init-script` ordering / error parity across JavaFX
(`cloview.javafx.webview`) and WPF (`cloview.wpf.webview`, decision 112) without touching
the frozen V1 Flutter baseline (`modules/flutter`) or `cloview-examples`:

1. **WPF rapid `:src` switch `NavigationId` correlation & `OperationCanceled` guard
   (`cloview.wpf.webview`):**
   - Queue pending navigation metadata (`{:token :src :idle? :uri}`) before calling
     `CoreWebView2.Navigate` / `NavigateToString`, subscribe to `NavigationStarting` to bind
     each `NavigationId` in bounded `:nav-by-id` state, and pop by `NavigationId` in
     `NavigationCompleted`.
   - Ignore completions from disposed WebViews, idle blank resets, or stale `:load-token`s,
     and suppress `WebErrorStatus = OperationCanceled` aborts caused by superseding
     navigations so rapid `:src` switches (`A -> B`) never emit bogus `:on-error` events or
     lock `:err-token` against `B`.
2. **App-scoped WebView2 `UserDataFolder` isolation (`cloview.wpf.webview/resolve-user-data-dir`):**
   - Honour `CLOVIEW_WEBVIEW2_USER_DATA_DIR` when non-blank; otherwise isolate concurrent
     Cloview apps on the same Windows machine under
     `%TEMP%\cloview-webview2\<app-slug>-<hash8>` (`<app-slug>` sanitized from
     `CLOVIEW_APP_ID` or current process name; `<hash8>` deterministic 32-bit FNV-1a hex over
     `System.AppContext/BaseDirectory` and `CLOJURE_LOAD_PATH`).
   - If `CoreWebView2Environment.CreateAsync` faults on the shared app folder (for example
     due to another process holding incompatible environment options), automatically retry
     once with a per-PID directory (`<dir>-p<pid>`) before falling back.
3. **`:load-token` guard on `:on-message` across `:src` transitions (`cloview.javafx.webview`,
   `cloview.wpf.webview`):**
   - Capture the active `:load-token` when a JS `window.cloview.postMessage(...)` callback
     arrives while not disposed and not idle-blank, and verify `:load-token` has not
     advanced before dispatching `:on-message` on the UI thread, preventing late messages
     from a superseded `:src` from landing after a `:src` switch.
4. **Strict `:init-script` -> `:bridge-data` -> `:on-load` ordering, `:init-script` error
   reporting, and OpenJFX external `{:file}` / `{:url}` pre-init note:**
   - **WPF (`cloview.wpf.webview`):** keep `:page-loaded? false` on `NavigationCompleted`
     until `:init-script` completes so concurrent `:bridge-data` updates cannot race ahead
     of `:init-script`; evaluate `:init-script` via an `(0,eval)` JSON result envelope over
     `ExecuteScriptAsync` (catching both JS syntax and runtime errors, since WebView2's
     `ExecuteScriptAsync` otherwise resolves uncaught JS throws to `"null"`), routing
     failures to `:on-error` (without setting `:page-loaded? true` or firing `:on-load`) and
     delivering `:bridge-data` followed by `:on-load` only after `:init-script` succeeds.
   - **OpenJFX WebKit vs WebView2 pre-init timing documentation (`cloview.javafx.webview`,
     `docs/R_VISUALIZATION_INTEGRATION.md`, `docs/STAGE_2_2_DECISIONS.md` item 112):**
     WebView2 installs `window.cloview` via `AddScriptToExecuteOnDocumentCreatedAsync` prior
     to document parsing on all sources, whereas OpenJFX WebKit attaches
     `window.__cloviewHost` on `Worker$State/SUCCEEDED`. On JavaFX, `inject-queue-shim`
     covers inline `{:html ...}` scripts (and Cloview's `"widget/render"` HTML files embed
     their own `<script id="cloview-widget-bridge">` hooks), whereas custom external
     `{:file ...}` or `{:url ...}` pages should invoke `window.cloview` after
     `DOMContentLoaded` / `load` or on the `cloview:host-data` `CustomEvent`.
5. **Cross-host off-screen regression tests (`greeter.javafx.smoke`, `greeter.wpf.main`):**
   - Extend both JavaFX and WPF smokes with rapid `:src` `A -> B` switch assertions (`0`
     bogus `:on-error` events, only `B`'s `:on-load` / `:on-message` delivered),
     simultaneous `:init-script` + `:bridge-data` ordering assertions (`["init" "host"]`),
     throwing `:init-script` (`"init-boom"`) -> `:on-error` assertions, and WPF
     `resolve-user-data-dir` `<slug>-<hash8>` isolation assertions.

## Out of scope

- Modifying `modules/flutter` or any file in `cloview-examples`.

## Done when

- `clojure -M:static-check` passes all 5 passes with `0` problems;
- `clojure -M:test` and CLR `--run-tests` pass 100%;
- `clojure -M:smoke-javafx` and `verify\run-windows-checks.ps1 -SkipFlutter` pass all
  existing and new WebView regression checks cleanly.
