# Cloview Component Catalog & Usage Reference

Living developer reference for Cloview's canonical view primitives, desktop extended
controls, portable design-system composites, Mode B visualization views, licensing dialogs,
and Stage 4 pre-allocated advanced component contracts.

All canonical views are plain `.cljc` data vectors (`[tag props & children]`) normalized by
`cloview.core.tree/normalize` and rendered natively on **JavaFX (`Clojure/JVM`)** and
**WPF (`ClojureCLR`)** (with V1 tags also supported on the opt-in, feature-frozen
`ClojureDart / Flutter` baseline; see [`FLUTTER_TARGET.md`](FLUTTER_TARGET.md)).

---

## 1. Component Model, Styling & Extension Template

### 1.1 Canonical Tag Vocabulary (`v1-tags` + `desktop-tags` = `all-tags`)

Cloview's tag registry lives as inspectable pure data in `cloview.core.tree`:

- **`cloview.core.tree/v1-tags`** (21 tags): the cross-host core layout containers,
  form controls, shell composites (`:ui/split-view`, `:ui/tabs`, `:ui/tab`, `:ui/modal`),
  and `:ui/native` escape hatch. Supported across JavaFX, WPF, and frozen V1 Flutter.
- **`cloview.core.tree/desktop-tags`** (8 tags): Stage 3+ desktop-native controls
  (`:ui/progress`, `:ui/slider`, `:ui/divider`, `:ui/text-area`, `:ui/interactive-plot`,
  `:ui/webview`, `:ui/markdown-view`, `:ui/stream-view`) rendered natively on JavaFX and
  WPF while keeping `v1-tags` frozen.
- **`cloview.core.tree/all-tags`**: `(merge v1-tags desktop-tags)`. Every tag entry records:
  - `:kind` (`:layout`, `:control`, `:composite`, or `:native`);
  - `:children` arity (`:none`, `:one`, `:two`, or `:many`), checked by
    `cloview.core.tree/problems`;
  - `:events` map (`event-prop -> payload-kind`, where `:none` dispatches the event vector
    unchanged and `:string`, `:boolean`, `:value`, or `:ratio` appends `(conj event-vec payload)`);
  - `:controlled` descriptor (`{:prop :value :event :on-change :default ""}`), enforcing the
    invariant that host adapters never write a controlled property back when the native
    widget already displays that value.

### 1.2 Composite Expansion (`register!` vs Function Heads)

Composite components build higher-level UI purely out of canonical tags and expand inside
`cloview.core.tree/normalize` before any host adapter runs:

1. **Keyword data tags (`:cloview/*`)**: call `(components/register!)` once during startup
   (inside your shared `register!` function, avoiding top-level side effects) to register
   `:cloview/card`, `:cloview/stat-card`, `:cloview/header-bar`, and sibling tags with
   `cloview.core.tree/reg-component!`:

   ```clojure
   (ns my-app.core
     (:require [cloview.core.components :as components]
               [cloview.core.store :as st]))

   (defn register! []
     (components/register!)
     (st/register-handlers! handlers))

   ;; Pure data view:
   [:cloview/card {:title "Portfolio Summary" :design :modern}
    [:ui/text {:text "Net Asset Value: 1.4820"}]]
   ```

2. **Direct function-head invocation (Reagent style)**: invoke any composite function
   directly as the vector head; attach sibling keys via vector metadata `^{:key k}`:

   ```clojure
   ^{:key :summary-card}
   [components/card {:title "Portfolio Summary" :design :modern}
    [:ui/text {:text "Net Asset Value: 1.4820"}]]
   ```

### 1.3 Sibling Identity (`:key`) & Automation Hooks (`:test-id`)

- **`:key`**: lifted out of the props map during `tree/normalize`. Dynamic or reorderable
  siblings (`for`, `map`, filtered lists) **must** carry unique `:key` values within their
  parent so JavaFX (`:fx/key`) and WPF (`reconcile-children`) move existing native controls
  in place — preserving focus, caret position, and scroll state — rather than destroying and
  recreating them. `tree/problems` reports duplicate sibling keys.
- **`:test-id`**: string identifier attached to interactive controls and landmarks. Maps to
  JavaFX `Node.setId` and WPF element state (`cloview.wpf.interop/set-test-id!`), enabling
  deterministic headless lookup via `tree/find-by-test-id` and off-screen JavaFX/WPF GUI
  smokes.

### 1.4 Parent Layout Slot Props (`layout-keys` & `effective-grow`)

Slot props describe how a child sits inside its parent container (`cloview.core.tree/layout-keys`):

| Slot Prop | Parent Container | Meaning |
|---|---|---|
| `:grow` | `:ui/column`, `:ui/row` | Main-axis flex factor (`number`, `true` -> `1`, `false` -> `0`). Overrides default `effective-grow`. |
| `:grid/row`, `:grid/col` | `:ui/grid` | Zero-based grid cell coordinates (default `0`). |
| `:grid/row-span`, `:grid/col-span` | `:ui/grid` | Cell span counts (positive integer, default `1`). |

When `:grow` is omitted, `cloview.core.tree/effective-grow` applies one cross-host rule set:

- `:ui/spacer` always grows by `1`;
- inside `:ui/row`, width-hungry children (`:ui/text-input`, `:ui/text-area`, `:ui/select`,
  `:ui/progress`, `:ui/slider`, `:ui/webview`, `:ui/column`, `:ui/grid`, `:ui/wrap`,
  `:ui/scroll`, `:ui/tabs`, `:ui/split-view`) without an explicit `:width` grow by `1`;
- inside `:ui/column`, height-hungry children (vertical `:ui/scroll`, `:ui/split-view`,
  `:ui/tabs`, `:ui/webview`) without an explicit `:height` grow by `1`;
- single-child decorators (`:ui/box`, `:ui/align`) inherit the grow behavior of their inner
  content unless sized explicitly.

### 1.5 Canonical `:style` & Universal Design Systems (`cloview.core.theme`)

All lengths in `:style` (`cloview.core.style/supported-keys`) are logical pixels (JavaFX
`px`, WPF `1/96 in` DIPs, automatically HiDPI-scaled by each host):

- **Colors & opacity**: `:color`, `:background` (`"#RRGGBB"`, `"#RRGGBBAA"`, `"transparent"`,
  or `{:r :g :b :a}`), `:opacity` (`0.0..1.0`).
- **Typography**: `:font-size`, `:font-weight` (`100..900` or `:normal`, `:medium`,
  `:semibold`, `:bold`), `:font-family`, `:italic?`, `:text-align` (`:start`, `:center`, `:end`).
- **Box model & borders**: `:padding`, `:margin` (`n`, `[v h]`, `[t h b]`, `[t r b l]`, or
  `{:top :right :bottom :left :horizontal :vertical :all}`), `:border` (`{:width 1 :color "#..."}`),
  `:border-width`, `:border-color`, `:radius` (uniform corner radius in logical px).
- **Elevation, cursor & sizing**: `:shadow` (`:none`, `:sm`, `:md`, `:lg`, or
  `{:radius :offset-x :offset-y :color}`), `:cursor` (`:default`, `:pointer`, `:crosshair`,
  `:text`, `:wait`, `:ew-resize`, `:ns-resize`), `:width`, `:height`, `:min-width`,
  `:max-width`, `:min-height`, `:max-height`, plus `:host-style` for host-specific escape
  hatches.

`cloview.core.theme` provides three active universal desktop design systems — **`:fluent`**
(Windows 11 Fluent 2), **`:gnome`** (GNOME HIG / Libadwaita), and **`:modern`** (high-density
Web / GitHub Primer modeled on AtlantaFX) — each in **`:light`** and **`:dark`** modes
(with `:apple` reserved as `:planned`):

```clojure
(require '[cloview.core.theme :as theme])

(let [p (theme/palette :modern :dark)]
  {:canvas   (theme/surface-style p :canvas)      ; {:background "#0D1117"}
   :card     (theme/card-style {:theme p})        ; bordered surface + design radius/padding
   :heading  (theme/text-style p :heading)        ; {:font-size 16 :font-weight :semibold ...}
   :input    (theme/input-style {:theme p})
   :ok-badge (theme/badge-style p :success)})
```

### 1.6 Subtree Memoization (`cloview.core.memo/memo-view`)

`cloview.core.memo/memo-view` wraps a pure sub-view function `(fn [slice-1 slice-2 ...] hiccup)`
and caches its pre-normalized canonical subtree (`tree/normalize`), keyed by
`(tree/components-version)`, `cloview.core.i18n/*locale*`, and explicit data-slice arguments.
When unrelated keys in `app-db` change (such as typing in an input or switching tabs),
`memo-view` returns the exact `identical?` canonical node reference (and automatically
invalidates whenever `*locale*` changes) so:

1. `tree/normalize` returns the node in `O(1)`;
2. JavaFX `cljfx/translate-cached` + `lifecycles/wrap-identical-desc` skip translation and
   `lifecycle/advance` in `O(1)`;
3. WPF `reconcile/update-instance` skips the entire native subtree in `O(1)` while keeping
   all `:ui/tab` pages live and warm (never freezing hidden tabs).

### 1.7 Template for Adding New Components

When adding a new canonical primitive, composite, or Stage 4 component to Cloview, document
it in the appropriate section below using this consistent schema:

```markdown
### `<Tag or Namespace/Var>` — <Short Descriptive Title>

- **Tag / Var**: `:ui/<name>` or `cloview.<module>/<fn-name>` (`:cloview/<name>`)
- **Module**: `modules/<module>` (`<namespace>`)
- **Hosts**: `JavaFX`, `WPF` (and `Flutter (frozen V1)` if in `v1-tags`)
- **Props & Events**:
  - `:prop-name` (`type`, default `...`) — description
  - `:on-event` (`event-vector`, payload `...`) — when dispatched
- **Host / Layout Notes**: sizing, `effective-grow`, keyboard/focus/airspace caveats, or fast-paths.
- **Example**:
  ```clojure
  [:ui/<name> {:test-id "example" ...}]
  ```
```

---

## 2. Canonical Layout Containers (`v1-tags`, All Hosts)

### `:ui/column` & `:ui/row` — Flex Vertical & Horizontal Stacks

- **Tag / Var**: `:ui/column`, `:ui/row`
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`VBox` / `HBox`), `WPF` (`Border > Grid` with `Star`/`Auto` tracks), `Flutter (frozen V1)`
- **Props & Events**:
  - `:gap` (`number`, default `0`) — logical-pixel spacing between adjacent children.
  - `:align` (`:start | :center | :end | :stretch`) — cross-axis alignment. Defaults to
    `:stretch` on `:ui/column` (children fill column width) and `:center` on `:ui/row`
    (`tree/default-align`).
  - `:justify` (`:start | :center | :end | :space-between`, default `:start`) — main-axis
    distribution when no child has a positive `:grow`.
  - `:style`, `:test-id`, `:disabled?`.
  - Children accept `:grow` (`number` or `boolean`) and `:key`.
- **Host / Layout Notes**: On WPF, flex children occupy indexed `Grid` cells without
  detaching unchanged `UIElement` instances on reorder, preserving keyboard focus and
  `TextBox` caret state.
- **Example**:
  ```clojure
  [:ui/column {:gap 12 :style {:padding 16}}
   [:ui/row {:gap 8 :align :center}
    [:ui/text {:text "Workspace" :style {:font-weight :bold}}]
    [:ui/spacer]
    [:ui/button {:label "Refresh" :variant :secondary :on-press [:app/refresh]}]]
   [:ui/text {:text "Ready." :wrap? true}]]
  ```

### `:ui/grid` — 2D Fixed, Auto & Fractional Track Grid

- **Tag / Var**: `:ui/grid`
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`GridPane`), `WPF` (`Border > Grid`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:columns` (`vector` of tracks) — each track is a pixel `number` (`180`), `:auto`, or a
    proportional weight map `{:fr w}` (`{:fr 1}`, `{:fr 2}`).
  - `:rows` (`vector` of tracks, optional) — same track grammar as `:columns`; inferred from
    child `:grid/row` + `:grid/row-span` when omitted.
  - `:gap` (`number`, default `0`) — horizontal and vertical track spacing in logical px.
  - Children set `:grid/row`, `:grid/col` (default `0`), `:grid/row-span`, `:grid/col-span`
    (default `1`).
- **Host / Layout Notes**: When **every** track in `:columns` is `{:fr w}`, JavaFX emits
  proportional `:percent-width` (`100.0 * w / total-fr`) with `:fill-width true` on each
  `ColumnConstraints` entry so equal or weighted KPI columns match WPF `N*` `Star` columns
  1:1 regardless of child label length. Mixed column vectors (`[:auto {:fr 1}]`) use
  `:hgrow :always` with `:fill-width true` on the fractional tracks.
- **Example**:
  ```clojure
  [:ui/grid {:columns [{:fr 1} {:fr 1} {:fr 2}] :gap 10}
   [:cloview/stat-card {:key :c0 :grid/row 0 :grid/col 0 :label "Sharpe" :value "1.84"}]
   [:cloview/stat-card {:key :c1 :grid/row 0 :grid/col 1 :label "Drawdown" :value "-6.2%"}]
   [:cloview/stat-card {:key :c2 :grid/row 0 :grid/col 2 :label "Regime" :value "LOW (Confirmed)"}]]
  ```

### `:ui/wrap` — Wrapping Flow Container

- **Tag / Var**: `:ui/wrap`
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`FlowPane`), `WPF` (`Border > WrapPanel`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:gap` (`number`, default `0`) — horizontal spacing between items in a run.
  - `:run-gap` (`number`, default `:gap`) — vertical spacing between wrapped lines.
  - `:style`, `:test-id`.
- **Host / Layout Notes**: Width-hungry inside `:ui/row` (needs a bounded width so it knows
  where to break lines). On WPF, `WrapPanel` applies `:gap`/`:run-gap` via child slot margins
  compensated by a negative panel margin so outer edges stay flush.
- **Example**:
  ```clojure
  [:ui/wrap {:gap 6 :run-gap 6}
   (for [tag ["Equities" "Rates" "FX" "Commodities"]]
     [:ui/toggle {:key tag :label tag :checked (contains? selected tag)
                  :on-toggle [:filter/tag tag]}])]
  ```

### `:ui/scroll` — Overflow-Normalized Scroll Viewport

- **Tag / Var**: `:ui/scroll` (exactly `:one` child)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`:cloview/scroll-pane`), `WPF` (`Border > ScrollViewer`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:direction` (`:vertical | :horizontal`, default `:vertical`) — scroll axis. Vertical
    scroll stretches its child to the viewport width; horizontal scroll stretches to height.
  - `:style`, `:test-id`.
- **Host / Layout Notes**: Inside `:ui/column`, a vertical `:ui/scroll` without `:height`
  automatically gets `effective-grow = 1` (while a `:horizontal` scroll keeps its content's
  intrinsic height). On JavaFX, `:cloview/scroll-pane` installs an overflow-normalized wheel
  filter so one standard desktop mouse-wheel notch (`|deltaY| = 40`) scrolls `~104 px` (~3 UI
  rows, matching Windows 11 / WPF `ScrollViewer`) regardless of whether the content is 600 px
  or 25,000 px tall, while yielding cleanly to nested `WebView`, `TextArea`, or inner
  `ScrollPane` controls.
- **Example**:
  ```clojure
  [:ui/scroll {:direction :vertical :test-id "main-scroll"}
   [:ui/column {:gap 10 :style {:padding 12}}
    (for [item items]
      [:cloview/card {:key (:id item) :shadow :none :title (:title item)}
       [:ui/text {:text (:summary item) :wrap? true}]])]]
  ```

### `:ui/box`, `:ui/align` & `:ui/spacer` — Single-Child Decorators & Flex Spacer

- **Tag / Var**: `:ui/box` (`:one` child), `:ui/align` (`:one` child), `:ui/spacer` (`:none` children)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`StackPane` / `Region`), `WPF` (`Border`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:ui/box`: `:style` (padding, background, border, radius, shadow, fixed dimensions), `:test-id`.
  - `:ui/align`: `:align` (`:top-left | :top | :top-right | :left | :center | :right | :bottom-left | :bottom | :bottom-right`, default `:center`), `:style`, `:test-id`.
  - `:ui/spacer`: `:grow` (defaults to `1` via `effective-grow`), `:style` (e.g. `{:width 8}` or `{:height 1}`).
- **Host / Layout Notes**: `:ui/box` and `:ui/align` are transparent to `effective-grow`
  (`decorator-tags`): wrapping a `:ui/scroll` or `:ui/text-input` in a padded `:ui/box`
  preserves its automatic flex growth unless `:width`/`:height` is set on the box.
- **Example**:
  ```clojure
  [:ui/box {:style {:padding 12 :background "#EEF0F4" :radius 8}}
   [:ui/align {:align :center}
    [:ui/text {:text "Centered Banner"}]]]
  ```

---

## 3. Canonical Controls, Shell Composites & Native Escape Hatch (`v1-tags`, All Hosts)

### `:ui/text` — Styled Text Label & Selectable Read-Only Text

- **Tag / Var**: `:ui/text` (`:none` canonical child elements; inline string/number args concatenate into `:text`)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`Label`, or `:cloview/selectable-text` / read-only `TextArea` when `:selectable? true`), `WPF` (`TextBlock`, or borderless read-only `TextBox` when `:selectable? true`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:text` (`string`) — text content (can also be written inline: `[:ui/text "Count: " n]`).
  - `:wrap?` (`boolean`, default `false`) — enable multi-line word wrapping.
  - `:selectable?` (`boolean`, default `false`) — desktop mouse drag-selection + `Ctrl+C` copy
    without chrome or dead width: on JavaFX renders `:cloview/selectable-text` (a transparent,
    borderless read-only `TextField` whose `prefWidth`/`minWidth` auto-synchronizes to exact
    rendered glyph width via a helper `javafx.scene.text.Text`, or read-only `TextArea` when
    `:wrap? true`); on WPF renders a borderless, transparent read-only `TextBox` preserving
    borderless styling across Fluent `ThemeMode` updates.
  - `:context-menu` (`vector`, desktop JavaFX & WPF) — right-click popup menu specification
    `[{:key :copy :label "Copy" :disabled? false :on-press [:my/copy "acm.org"]} {:divider? true} ...]`.
    Supported across canonical controls and layout/card containers (`:ui/column`, `:ui/row`,
    `:ui/box`, `:ui/grid`, `:ui/wrap`, `:cloview/card`, `:cloview/stat-card`, `:cloview/callout`).
  - `:style` (`:font-size`, `:font-weight`, `:font-family`, `:italic?`, `:color`, `:text-align`), `:test-id`.
- **Host / Layout Notes**: Never pass raw floating-point numbers via `(str double-val)` in
  shared `.cljc` (`ClojureCLR` drops `.0` and follows OS culture); use integer/fixed-point
  formatting helpers.
- **Example**:
  ```clojure
  [:ui/text {:test-id "domain-fqdn"
             :text "research.acm.org"
             :selectable? true
             :context-menu [{:key :copy :label "Copy Domain" :on-press [:domain/copy "research.acm.org"]}]
             :style (theme/text-style palette :body)}]
  ```

### `:ui/button` — Native Push Button with Zero-Latency Scene CSS Variants

- **Tag / Var**: `:ui/button` (`:none` children)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`Button`), `WPF` (`Button`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:label` (`string`) — button caption.
  - `:variant` (`:primary | :secondary | :subtle | :danger | nil`) — design-system semantic
    button role (`cloview.core.theme/button-variant-style`).
  - `:design` (`:fluent | :gnome | :modern`, optional) — override active window design preset.
  - `:disabled?` (`boolean`, default `false`).
  - `:on-press` (`event-vector`, payload `:none` — dispatched as-is).
  - `:style`, `:test-id`.
- **Host / Layout Notes**:
  - **Scene-level CSS fast-path (JavaFX)**: `:variant` attaches `.cloview-btn-primary`,
    `.cloview-btn-secondary`, `.cloview-btn-subtle`, or `.cloview-btn-danger` classes backed
    by Scene-level CSS stylesheets (`cloview.javafx.theme`, including stock Modena) so native
    `:hover`, `:pressed`, and `:focused` pseudo-classes run in `0 ms` with zero Clojure store
    round-trips and zero inline `-fx-background-color` clobbering.
  - **Anti-ellipsis safeguard (JavaFX)**: `:min-width` defaults to `Double/NEGATIVE_INFINITY`
    (`Region/USE_PREF_SIZE`) whenever `:width` and `:min-width` are absent from `:style`,
    preventing dense `:ui/row` toolbars from truncating button labels into `"..."`.
- **Example**:
  ```clojure
  [:ui/row {:gap 8}
   [:ui/button {:test-id "btn-run" :label "Run Simulation" :variant :primary :on-press [:sim/run]}]
   [:ui/button {:test-id "btn-reset" :label "Reset" :variant :secondary :on-press [:sim/reset]}]
   [:ui/button {:test-id "btn-cancel" :label "Abort" :variant :danger :disabled? (not running?)
                :on-press [:sim/cancel]}]]
  ```

### `:ui/text-input` — Single-Line Controlled Text & Password Field

- **Tag / Var**: `:ui/text-input` (`:none` children; controlled `{:prop :value :event :on-change :default ""}`)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`:cloview/text-field` / `PasswordField`), `WPF` (`TextBox` / `PasswordBox`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:value` (`string`) — controlled text value.
  - `:placeholder` (`string`) — hint text when empty.
  - `:password?` (`boolean`, default `false`) — mask characters (set at creation time).
  - `:disabled?` (`boolean`, default `false`).
  - `:on-change` (`event-vector`, payload `:string` — `(conj ev new-text)`).
  - `:on-submit` (`event-vector`, payload `:string` — `(conj ev current-text)` on `Enter`).
  - `:style`, `:test-id`.
- **Host / Layout Notes**: Synchronous store dispatch (`cloview.core.store/dispatch!`) plus
  guarded text listeners (`set-text-preserving-caret!` on JavaFX and `reconcile/preserve-caret`
  with re-entrancy suppression on WPF) ensure that typing never jumps the caret to the end,
  never interrupts CJK IME composition, and immediately snaps rejected input back to the
  store's canonical `:value`.
- **Example**:
  ```clojure
  [:ui/text-input {:test-id "ticker-input"
                   :value (:ticker-input db)
                   :placeholder "e.g. 110011, 510300, VFIAX"
                   :on-change [:fund/set-fetch-code]
                   :on-submit [:fund/fetch-now]}]
  ```

### `:ui/checkbox`, `:ui/switch` & `:ui/toggle` — Boolean Controls & Filter Chips

- **Tag / Var**: `:ui/checkbox`, `:ui/switch`, `:ui/toggle` (`:none` children; controlled `{:prop :checked :event :on-toggle :default false}`)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`CheckBox`, `.cloview-switch`, `ToggleButton`), `WPF` (`CheckBox`, `ToggleButton`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:checked` (`boolean`, default `false`) — controlled checked/pressed state.
  - `:label` (`string`) — accessible text label.
  - `:disabled?` (`boolean`, default `false`).
  - `:on-toggle` (`event-vector`, payload `:boolean` — `(conj ev checked?)`).
  - `:style`, `:test-id`.
- **Host / Layout Notes**: `:ui/toggle` renders as a native `ToggleButton` (exposing checked
  state to assistive technologies rather than relying on color alone) and carries JavaFX's
  `Region/USE_PREF_SIZE` anti-ellipsis `:min-width` safeguard. Native pill `ToggleSwitch`
  templates for `:ui/switch` are scheduled under Stage 4 converged `AtlantaFX` /
  `iNKORE.UI.WPF.Modern` controls (§6.5).
- **Example**:
  ```clojure
  [:ui/checkbox {:test-id "chk-intraday"
                 :label "Include intraday fundgz estimate"
                 :checked (:fetch-intraday? db)
                 :on-toggle [:fund/toggle-intraday]}]
  ```

### `:ui/select` — Controlled Dropdown Selector

- **Tag / Var**: `:ui/select` (`:none` children; controlled `{:prop :value :event :on-select :default nil}`)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`ComboBox`), `WPF` (`ComboBox`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:options` (`vector` of `{:value v :label "Display"}`) — selectable items (`v` can be any
    Clojure keyword, string, or value).
  - `:value` (`any`) — currently selected `:value`.
  - `:placeholder` (`string`, optional) — prompt when `:value` is `nil`.
  - `:disabled?` (`boolean`, default `false`).
  - `:on-select` (`event-vector`, payload `:value` — `(conj ev selected-value)`).
  - `:style`, `:test-id`.
- **Host / Layout Notes**: Width-hungry inside `:ui/row` unless `:style {:width ...}` is set.
- **Example**:
  ```clojure
  [:ui/select {:test-id "source-select"
               :options [{:value "auto" :label "Auto (CN / Global)"}
                         {:value "eastmoney" :label "Eastmoney"}
                         {:value "yahoo" :label "Yahoo Finance v8"}]
               :value (:fetch-source db)
               :on-select [:fund/set-fetch-source]}]
  ```

### `:ui/image` — Local, Asset & Remote Image View with `:on-error` Fallback

- **Tag / Var**: `:ui/image` (`:none` children)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`:cloview/image-view`), `WPF` (`Image` + `BitmapImage` + animated `.gif` via `cloview.wpf.gif`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:src` (`{:file path}` | `{:asset rel-path}` | `{:url "https://..."}` | `"url"` | `nil`).
  - `:fit` (`:contain | :cover | :fill`, default `:contain`).
  - `:on-error` (`event-vector`, payload `:value` — `(conj ev {:src src :error "message"})`).
  - `:style` (`:width`, `:height`, `:radius`, `:opacity`), `:test-id`.
- **Host / Layout Notes**: Missing files, corrupt bitmaps, or HTTP failures clear any stale
  bitmap cleanly without uncaught UI thread exceptions and fire `:on-error` at most once per
  `:load-token` transition on both JavaFX and WPF.
- **Example**:
  ```clojure
  [:ui/image {:test-id "chart-preview"
              :src {:file (:chart-path db)}
              :fit :contain
              :style {:width 640 :height 360}
              :on-error [:chart/image-failed]}]
  ```

### `:ui/split-view` — Controlled Two-Pane Resizable Split Container

- **Tag / Var**: `:ui/split-view` (exactly `:two` children; controlled `{:prop :ratio :event :on-resize :default 0.5}`)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`:cloview/split-pane`), `WPF` (`Border > Grid` with `GridSplitter`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:orientation` (`:horizontal | :vertical`, default `:horizontal`).
  - `:ratio` (`double` in `0.05..0.95`, default `0.5`) — controlled divider position.
  - `:on-resize` (`event-vector`, payload `:ratio` — `(conj ev new-double-ratio)`).
  - `:style`, `:test-id`.
- **Host / Layout Notes**: Height-hungry in `:ui/column` and width-hungry in `:ui/row`. Pair
  both panes with `memo/memo-view` so dragging the splitter or editing controls in the left
  rail does not re-normalize the right workbench pane.
- **Example**:
  ```clojure
  [:ui/split-view {:test-id "workbench-split"
                   :orientation :horizontal
                   :ratio (:split-ratio db 0.30)
                   :on-resize [:app/set-split]}
   (left-rail* (:design db) (:rail-slice db))
   (main-canvas* (:design db) (:canvas-slice db))]
  ```

### `:ui/tabs` & `:ui/tab` — Controlled Multi-Tab Container

- **Tag / Var**: `:ui/tabs` (`:many` `:ui/tab` children; controlled `{:prop :selected :event :on-select :default nil}`), `:ui/tab` (`:one` child)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`:cloview/tab-pane` / `Tab`), `WPF` (`TabControl` / `TabItem`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:ui/tabs`: `:selected` (active tab `:id`), `:on-select` (`event-vector`, payload `:value` — `(conj ev tab-id)`), `:style`, `:test-id`.
  - `:ui/tab`: `:id` (`keyword` or `string`, required), `:label` (`string`), `:test-id`, plus exactly one child element.
- **Host / Layout Notes**: `:ui/tab` is valid **only** as a direct child of `:ui/tabs`
  (enforced by `tree/problems`). Keep every tab's body mounted and wrap each tab's content
  builder in `cloview.core.memo/memo-view` — switching tabs becomes an instant native index
  flip (`0 ms` widget teardown/rebuild) while hidden tabs never re-normalize on unrelated
  state updates and never freeze live WebViews or background streams.
- **Example**:
  ```clojure
  [:ui/tabs {:test-id "main-tabs"
             :selected (:tab db :overview)
             :on-select [:nav/select-tab]}
   [:ui/tab {:key :overview :id :overview :label "Tier 1 Native Plots"}
    (overview-tab* (:design db) (:plots-slice db))]
   [:ui/tab {:key :interactive :id :interactive :label "Tier 2 HTML Widget"}
    (widget-tab* (:design db) (:widget-slice db))]]
  ```

### `:ui/modal` — Application Modal Dialog (With WPF `WebView2` Airspace Caveat)

- **Tag / Var**: `:ui/modal` (exactly `:one` child)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`Stage` via `:cloview/let-refs`), `WPF` (window overlay barrier + card without blocking `ShowDialog`), `Flutter (frozen V1)`
- **Props & Events**:
  - `:open?` (`boolean`, default `false`) — whether the modal is visible.
  - `:title` (`string`, default `""`) — modal window or card header title.
  - `:on-dismiss` (`event-vector`, payload `:none` — fired on close button or backdrop click).
  - `:style`, `:test-id`.
- **Host / Layout Notes**:
  > **CRITICAL WPF `WebView2` HWND Airspace Caveat**: On Windows WPF, `:ui/modal` renders
  > inside the window's WPF `overlay-layer` `Grid`, whereas `:ui/webview` embeds a native
  > Win32 `CoreWebView2` child `HWND`. Win32 child `HWND` surfaces always paint above WPF
  > vector layers in the same top-level `Window` ("HWND airspace"). **Never stack `:ui/modal`
  > above an active `:ui/webview`**. In workbenches containing `:ui/webview`, render
  > confirmations, errors, and Human-in-the-Loop gates as inline native banners/cards
  > (`:cloview/callout` or Stage 4 `:cloview/approval-banner`), or conditionally unmount/hide
  > the `:ui/webview` pane while a modal is open.
- **Example**:
  ```clojure
  [:ui/modal {:key :confirm-reset
              :open? (:confirm-reset? db)
              :title "Reset Workspace?"
              :on-dismiss [:app/close-reset-modal]}
   [:ui/column {:gap 12 :style {:width 360}}
    [:ui/text {:text "Unsaved filter presets will be cleared." :wrap? true}]
    [:ui/row {:gap 8 :justify :end}
     [:ui/button {:label "Cancel" :variant :secondary :on-press [:app/close-reset-modal]}]
     [:ui/button {:label "Reset" :variant :danger :on-press [:app/confirm-reset]}]]]]
  ```

### `:ui/native` — Per-Host Native Widget Escape Hatch

- **Tag / Var**: `:ui/native` (`:none` canonical children)
- **Module**: `modules/core` (`cloview.core.tree/v1-tags`)
- **Hosts**: `JavaFX` (`javafx.scene.Node`), `WPF` (`System.Windows.UIElement`), `Flutter (frozen V1)` (`Widget`)
- **Props & Events**:
  - `:props` (`map` / pure data) — diffed with `=` by the host lifecycle/reconciler; `:update`
    is called **only** when `:props` changes (fresh `:host` closures on re-render never
    trigger spurious updates).
  - `:host` (`{:create (fn [] native-el) :update (fn [native-el props]) :dispose (fn [native-el])}`).
  - `:test-id`.
- **Host / Layout Notes**: Keep `:ui/native` definitions in target-specific namespaces
  (`javafx/src/...` and `wpf/src/...`) injected into shared `.cljc` views via parameters or
  registry maps — never place host interop inside `shared/` `.cljc` files.
- **Example**:
  ```clojure
  ;; In javafx/src/my_app/javafx/sparkline.clj:
  (defn sparkline-view [series]
    [:ui/native {:test-id "sparkline"
                 :props {:series series}
                 :host {:create  (fn [] (javafx.scene.canvas.Canvas. 240.0 48.0))
                        :update  (fn [canvas {:keys [series]}] (draw-sparkline! canvas series))
                        :dispose (fn [_canvas] nil)}}])
  ```

---

## 4. Desktop Extended Primitives (`desktop-tags`, JavaFX & ClojureCLR WPF)

### `:ui/progress` — Determinate & Indeterminate Progress Bar

- **Tag / Var**: `:ui/progress` (`:none` children)
- **Module**: `modules/core` (`cloview.core.tree/desktop-tags`)
- **Hosts**: `JavaFX` (`ProgressBar`), `WPF` (`ProgressBar`)
- **Props & Events**:
  - `:value` (`double` clamped to `0.0..1.0`, default `0.0`) — completion fraction.
  - `:indeterminate?` (`boolean`, default `false`) — continuous marquee animation when total
    work is unknown.
  - `:style`, `:test-id`.
- **Host / Layout Notes**: Width-hungry inside `:ui/row`.
- **Example**:
  ```clojure
  [:ui/progress {:test-id "crawl-progress"
                 :indeterminate? (:crawling? db)
                 :value (:crawl-ratio db 0.0)}]
  ```

### `:ui/slider` — Controlled Numeric Range Slider

- **Tag / Var**: `:ui/slider` (`:none` children; controlled `{:prop :value :event :on-change :default 0.0}`)
- **Module**: `modules/core` (`cloview.core.tree/desktop-tags`)
- **Hosts**: `JavaFX` (`:cloview/slider`), `WPF` (`Slider`)
- **Props & Events**:
  - `:min` (`number`, default `0.0`), `:max` (`number`, default `100.0`).
  - `:value` (`number`, default `0.0`) — controlled position.
  - `:step` (`positive number`, optional) — enables tick snapping (`:snap-to-ticks` / `IsSnapToTickEnabled`).
  - `:disabled?` (`boolean`, default `false`).
  - `:on-change` (`event-vector`, payload `:value` — `(conj ev double-val)`).
  - `:style`, `:test-id`.
- **Host / Layout Notes**: On JavaFX, `:cloview/slider` enforces `:min`/`:max` prop ordering
  before `:value` and suppresses programmatic echo listeners so external resets never
  re-emit `:on-change`.
- **Example**:
  ```clojure
  [:ui/slider {:test-id "slider-window"
               :min 5 :max 60 :step 1
               :value (:w (:params db) 20)
               :on-change [:fund/set-param :w]}]
  ```

### `:ui/divider` — Horizontal or Vertical Hairline Separator

- **Tag / Var**: `:ui/divider` (`:none` children)
- **Module**: `modules/core` (`cloview.core.tree/desktop-tags`)
- **Hosts**: `JavaFX` (`Separator`), `WPF` (`Border` hairline)
- **Props & Events**:
  - `:orientation` (`:horizontal | :vertical`, default `:horizontal`).
  - `:style`, `:test-id`.
- **Host / Layout Notes**: Stretches horizontally inside `:ui/column` and vertically inside
  `:ui/row`.
- **Example**:
  ```clojure
  [:ui/divider {:orientation :horizontal}]
  ```

### `:ui/text-area` — Multi-Line Controlled Text Editor / Viewer

- **Tag / Var**: `:ui/text-area` (`:none` children; controlled `{:prop :value :event :on-change :default ""}`)
- **Module**: `modules/core` (`cloview.core.tree/desktop-tags`)
- **Hosts**: `JavaFX` (`:cloview/text-area`), `WPF` (`TextBox` with `AcceptsReturn = true`)
- **Props & Events**:
  - `:value` (`string`, default `""`) — controlled multi-line text.
  - `:placeholder` (`string`, default `""`).
  - `:rows` (`integer >= 1`, default `4`) — preferred/minimum visible line count.
  - `:wrap?` (`boolean`, default `true`) — soft line wrapping.
  - `:read-only?` (`boolean`, default `false`) — selectable/copyable without user edits.
  - `:disabled?` (`boolean`, default `false`).
  - `:on-change` (`event-vector`, payload `:string` — `(conj ev new-text)`).
  - `:style`, `:test-id`.
- **Host / Layout Notes**: Shares the exact caret-preservation and IME non-interference
  guarantees of `:ui/text-input`. For high-frequency append-only logs or token streams where
  passing megabytes through `app-db` is undesirable, see Stage 4 `:ui/stream-view` (§6.2).
- **Example**:
  ```clojure
  [:ui/text-area {:test-id "notes-editor"
                  :rows 6
                  :wrap? true
                  :value (:notes db)
                  :placeholder "Enter research notes..."
                  :on-change [:notes/edit]}]
  ```

### `:ui/interactive-plot` — Tier 1 Native 60-120 fps Interactive Plot Overlay

- **Tag / Var**: `:ui/interactive-plot` (`:none` children)
- **Module**: `modules/core` (`cloview.core.tree/desktop-tags`, `cloview.core.plot`),
  `modules/javafx` (`cloview.javafx.plot-canvas`), `modules/wpf` (`cloview.wpf.plot-canvas`)
- **Hosts**: `JavaFX` (`StackPane > ImageView + Canvas`), `WPF` (`Border > Grid > Image + Canvas`)
- **Props & Events**:
  - `:src` (`{:file png-or-svg-path}`) — high-DPI raster/vector plot generated by any Mode B
    worker (typically `scale = 2`).
  - `:width`, `:height` (`number`, default `640` x `400`) — logical-pixel plot dimensions.
  - `:coordmap` (`map` or `nil`) — panel bounding boxes (`:bbox`), data `:domain`, `:axes`
    (`"discrete"`, `"date"`, `"datetime"`, `"continuous"`), `:ticks`, and interactive `:items`
    (`"bar"` hit boxes and `"point"` vertices).
  - `:brush` (`:x | :y | :xy | :none`, default `:x`) — drag-brushing mode.
  - `:selection` (`map` or `nil`) — persisted controlled brush selection (`{:x-range [x0 x1]}`,
    `{:x-labels [...]}`, or `{:start "YYYY-MM-DD" :end "YYYY-MM-DD"}`), reconstructed across
    resizes via `cloview.core.plot/selection->brush`.
  - `:show-crosshair?`, `:show-axis-guides?`, `:show-tooltip?` (`boolean`, default `true`).
  - `:fit` (`:fill | :contain | :cover`, default `:fill` for 1:1 logical-pixel coordinate
    alignment).
  - `:design` (`:fluent | :gnome | :modern`), `:theme` (`:light | :dark`).
  - `:on-brush` (`event-vector`, payload `:value` — brush summary map on drag release, or `nil`
    when cleared via double-click, right-click, `Escape`, or empty click).
  - `:on-click` (`event-vector`, payload `:value` — `{:panel :x :y :x-label :y-label :item}`).
  - `:on-hover` (`event-vector`, optional — **omit in normal apps** so 60-120 fps hover
    crosshairs, axis readout badges, and snapped tooltips repaint 100% locally on the native
    `Canvas` with zero Clojure store traffic).
  - `:on-error` (`event-vector`, payload `{:src :error}`).
- **Host / Layout Notes**: Requires zero browser engine or WebView process. Normally consumed
  through `cloview.bridge.plot/interactive-plot-view` (§5.2), which manages `:rendering` /
  `:ready` / `:failed` slot state automatically.
- **Example**:
  ```clojure
  [:ui/interactive-plot {:test-id "plot-cohort"
                         :src {:file (:path image)}
                         :width 640 :height 360
                         :coordmap (:coordmap image)
                         :brush :x
                         :selection (:active-brush db)
                         :design (:design db :modern)
                         :theme (:theme-mode db :light)
                         :on-brush [:analytics/brushed]
                         :on-click [:analytics/bar-clicked]}]
  ```

### `:ui/webview` — Tier 2 Desktop WebView Island & `window.cloview` Bridge

- **Tag / Var**: `:ui/webview` (`:none` children)
- **Module**: `modules/core` (`cloview.core.tree/desktop-tags`), `modules/javafx`
  (`cloview.javafx.webview`), `modules/wpf` (`cloview.wpf.webview`)
- **Hosts**: `JavaFX` (`javafx.scene.web.WebView`), `WPF` (`Microsoft.Web.WebView2` `1.0.2903.40`
  with graceful `Border > TextBlock` fallback when absent)
- **Props & Events**:
  - `:src` (`{:html "<!DOCTYPE html>..."}` | `{:file "/abs/path.html"}` | `{:url "https://..."}` | `nil`).
  - `:width` (`number`, optional — omit to stretch full width), `:height` (`number`).
  - `:background` (`color string`, defaults to active theme `:bg-surface` for flicker-free
    idle surface before navigation completes).
  - `:init-script` (`string`, optional) — JS evaluated on document load strictly before initial
    `:bridge-data` delivery and `:on-load` (errors route to `:on-error`).
  - `:bridge-data` (`JSON-serializable Clojure value`) — pushed from Clojure to JS as
    `window.cloview.hostData`, notifying `window.cloview.onHostData(fn)` subscribers and
    dispatching `CustomEvent('cloview:host-data', {detail: data})`.
  - `:on-message` (`event-vector`, payload `:value` — decoded keywordized JSON from JS
    `window.cloview.postMessage(payload)`).
  - `:on-load` (`event-vector`, payload `{:src src}`).
  - `:on-error` (`event-vector`, payload `{:src src :error "..."}`).
- **Host / Layout Notes**:
  - **Monotonic `:load-token` & WebView2 `UserDataFolder` isolation**: rapid `:src` A -> B
    switches drop stale callbacks; WPF isolates WebView2 storage under
    `%TEMP%/cloview-webview2/<app-slug>-<hash8>` (overridable via
    `CLOVIEW_WEBVIEW2_USER_DATA_DIR`).
  - **JavaFX pre-init timing & offline UMD best practice**: for `{:html ...}` sources,
    `cloview.javafx.webview/inject-queue-shim` injects `<script id="cloview-preinit-shim">`
    automatically so synchronous `window.cloview.postMessage` calls during HTML parsing queue
    until `Worker$State/SUCCEEDED`. When authoring standalone `{:file ...}` HTML bundles
    (such as offline UMD widgets), invoke `window.cloview` after `DOMContentLoaded` / `load`
    (or embed the queue shim, as `backend.R` and Cloview's Stage 3+ widget generators do), and
    target ES2018-compatible JS so OpenJFX WebKit and Chromium `WebView2` execute identically.
  - **Airspace reminder**: never layer `:ui/modal` over an active `:ui/webview` on WPF (see
    `:ui/modal` in §3).
- **Example**:
  ```clojure
  [:ui/webview {:test-id "custom-island"
                :src {:html "<!DOCTYPE html><html><body><button onclick=\"window.cloview.postMessage({clicked:true})\">Ping</button></body></html>"}
                :height 320
                :bridge-data {:theme (name (:theme-mode db :light))}
                :on-message [:island/msg]
                :on-error [:island/err]}]
  ```

---

## 5. Portable Design-System, Plot & Licensing Composites

### 5.1 Design-System & GNOME HIG Composites (`cloview.core.components`)

Call `(cloview.core.components/register!)` inside your shared `register!` function to enable
the `:cloview/*` keyword tags below (or invoke the functions directly in `cloview.core.components`).
All 16 composites accept `:design` (`:fluent | :gnome | :modern`), `:theme` (`:light | :dark`
or a resolved `theme/palette` map), `:style`, and `:test-id`. Built-in UI strings automatically
localize across `:en`, `:zh-Hant`, and `:zh-Hans` via `cloview.core.i18n/*locale*` (or an
explicit `:locale` prop).

| Keyword Tag | Function Var | Key Props & Children | Notes & Best Practices |
|---|---|---|---|
| `:cloview/card` | `components/card` | `{:keys [title subtitle trailing padding gap radius shadow context-menu design theme test-id style]}` + body `& children` | Themed surface card (forwards `:context-menu` to root `:ui/column`). **WPF performance rule**: pass `:shadow :none` when rendering dense lists (`> 10` cards) to avoid expensive software `DropShadowEffect` passes. |
| `:cloview/section-header` | `components/section-header` | `{:keys [title subtitle trailing design theme test-id style]}` | Section heading row with optional caption subtitle and trailing button/badge slot. |
| `:cloview/badge` | `components/badge` | `{:keys [text tone design theme test-id style]}` | Semantic status pill (`:tone` one of `:neutral`, `:accent`, `:success`, `:warning`, `:danger`). Built from `:ui/box` + `:ui/text` for identical cross-host rendering. |
| `:cloview/stat-card` | `components/stat-card` | `{:keys [label value hint tone context-menu design theme test-id style]}` | KPI metric card (`:label` caption, emphasized `:value`, optional `:hint`, semantic `:tone`, and `:context-menu`). |
| `:cloview/callout` | `components/callout` | `{:keys [title text tone action context-menu design theme test-id style]}` + optional `& children` | Inline status, warning, error, or empty-state banner (`:context-menu` supported). `:action` accepts a hiccup node or `{:label :on-press :variant :disabled?}` button spec. Airspace-safe over `:ui/webview`. |
| `:cloview/chip-group` | `components/chip-group` | `{:keys [options selected on-toggle on-clear clear-label empty-text gap run-gap disabled? locale test-id style]}` | Multi-select wrapping filter chips (`:options [{:id :label :disabled?}]`). Dispatches `(conj on-toggle id checked?)` per click so rapid clicks never clobber sets. |
| `:cloview/month-grid` | `components/month-grid` | `{:keys [calendar selected today kcal on-select on-prev on-next on-today min-month max-month title labels cell-label gap cell-height locale test-id style]}` | Monday-first `6 x 7` calendar grid with accessible non-color-only text indicators (`[day]`, `(today)`, sets, duration, kcal, plan ratio). |
| `:cloview/header-bar` | `components/header-bar` | `{:keys [title subtitle leading center trailing design theme test-id style]}` | GNOME HIG / Adwaita top bar using a balanced `[{:fr 1} :auto {:fr 1}]` `:ui/grid` so `:center` (title or `view-switcher`) stays centered regardless of button counts. |
| `:cloview/view-switcher` | `components/view-switcher` | `{:keys [options selected on-select design theme disabled? test-id style]}` | Pill-segmented switcher (`:options [{:id :label}]`). Dispatches `(conj on-select id checked?)`; handle with `(fn [db [_ id]] (assoc db :view id))`. |
| `:cloview/locale-switcher` | `components/locale-switcher` | `{:keys [locales selected on-select mode design theme disabled? test-id style]}` | Neutral self-named language selector (`:locales` defaults to `English` / `繁體中文` / `简体中文`, `:on-select` defaults to `[:cloview/set-locale]`, `:mode` `:pills` or `:select`). |
| `:cloview/preference-group` | `components/preference-group` | `{:keys [title description subtitle trailing rows design theme test-id style]}` + `& child-rows` | Libadwaita `AdwPreferencesGroup`-style rounded surface card interleaving child `action-row`s with 1 px `:ui/box` hairlines. |
| `:cloview/action-row` | `components/action-row` | `{:keys [title subtitle leading value trailing design theme test-id style]}` | Settings or detail row pairing title + subtitle on the left with `:value` text and/or a `:trailing` switch, select, or button. |
| `:cloview/task-steps` | `components/task-steps` | `{:keys [summary expanded? steps selected-step-id on-select-step on-toggle-expand trailing-action design theme locale test-id style]}` | Multi-state workflow progress card (`[DONE]`, `[RUN]`, `[WAIT]`, `[PAUSE]`, `[ ]`, `[FAIL]`, `[SKIP]`, `:shadow :none`). |
| `:cloview/approval-banner` | `components/approval-banner` | `{:keys [gate-id kind title description details approve-label reject-label on-approve on-reject extra-action tone design theme locale test-id style]}` | Airspace-safe inline Human-in-the-Loop confirmation card (zero `:ui/modal`). |
| `:cloview/diff-preview` | `components/diff-preview` | `{:keys [path diff lines max-height design theme locale test-id style]}` | Monospaced unified diff card (`+` / `-` / `@@` / context lines, optional `:max-height` `:ui/scroll`). |
| `:cloview/collapsible-drawer` | `components/collapsible-drawer` | `{:keys [title subtitle expanded? toggle-label on-toggle trailing design theme locale test-id style]}` + `& children` | Compact header bar toggling visibility of `children` when `:expanded?` is true. |

```clojure
[:ui/column {:gap 12}
 [:cloview/header-bar
  {:design :modern
   :theme (:theme-mode db :light)
   :leading [[:cloview/badge {:text "Mode B: Scicloj" :tone :accent :design :modern}]]
   :center  [:cloview/view-switcher {:options [{:id :charts :label "Charts"}
                                               {:id :ledger :label "Ledger"}]
                                     :selected (:tab db :charts)
                                     :on-select [:app/set-tab]
                                     :design :modern}]
   :trailing [[:ui/button {:label "Sync" :variant :primary :on-press [:app/sync]}]]}]
 [:cloview/callout {:tone :warning
                    :title "Market Holiday Notice"
                    :text "Latest NAV reflects the prior trading close."
                    :action {:label "Dismiss" :variant :secondary :on-press [:app/dismiss-notice]}}]]
```

### 5.2 Mode B Plot & Widget Views (`cloview.bridge.plot` & `cloview.bridge.plot-r`)

`cloview.bridge.plot` manages single-in-flight request coalescing and flicker-free view states
under `[:cloview/plots id]` and `[:cloview/widgets id]` for **any** Mode B worker speaking
`"plot/render"` and `"widget/render"`. `cloview.bridge.plot-r` wraps it for `backend.R` with
`plot-r/manifest` and `:r/plot` / `:r/widget` effect aliases.

- **`(plot/plot-view db id opts)`**: static `:ui/image` view (`:fit :contain`) + updating/error
  caption note (`plot-<id>`, `plot-<id>-note`).
- **`(plot/interactive-plot-view db id opts)`**: Tier 1 `:ui/interactive-plot` overlay view
  (`:brush`, `:selection`, `:design`, `:theme`, `:on-brush`, `:on-click`, `:on-hover`,
  `:empty-text`, `:test-id`). Falls back to `:ui/image` on frozen `:cljd`.
- **`(plot/widget-view db id opts)`**: Tier 2 `:ui/webview` HTML widget island (`:fill-width?`,
  `:bridge-data`, `:init-script`, `:on-message` / `:on-select`, `:on-load`, `:on-error`,
  `:style`). Pass **`:fill-width? true`** to omit fixed pixel `:width` so the WebView stretches
  100% edge-to-edge inside responsive desktop cards.

**Synchronized Multi-Chart X-Axis Zoom Snippet (`apps/fund` pattern)**:
When multiple stacked Tier 1 plots share identical horizontal pixel margins (for example
`left = 68 px, right = width - 20 px`) and epoch-day `"date"` `coordmap` domains, brushing any
single chart zooms all sibling charts and pushes `:bridge-data` to Tier 2 simultaneously:

```clojure
;; Shared event handler: brushing any chart updates :zoom-start/:zoom-end and re-renders all 3 slots
:fund/on-brush
(fn [{:keys [db]} [_ _chart-id brush-map]]
  (if (nil? brush-map)
    {:db (assoc db :zoom-start "" :zoom-end "")
     :plot/render [(nav-plot-spec db) (pct-plot-spec db) (vol-plot-spec db)]}
    (let [[d0 d1] (:x-range brush-map)
          s (cplot/days->iso-date (long (min d0 d1)))
          e (cplot/days->iso-date (long (max d0 d1)))
          db' (assoc db :zoom-start s :zoom-end e
                        :widget-bridge-data {:zoom_start s :zoom_end e})]
      {:db db'
       :plot/render [(nav-plot-spec db') (pct-plot-spec db') (vol-plot-spec db')]})))

;; Stacked Tier 1 view:
[:ui/column {:gap 6}
 (plot/interactive-plot-view db :nav-plot {:brush :x :on-brush [:fund/on-brush :nav-plot]})
 (plot/interactive-plot-view db :pct-plot {:brush :x :on-brush [:fund/on-brush :pct-plot]})
 (plot/interactive-plot-view db :vol-plot {:brush :x :on-brush [:fund/on-brush :vol-plot]})]
```

### 5.3 Offline Licensing UI (`cloview.licensing` & `cloview.licensing.ui`)

- **Module**: `modules/licensing` (`cloview.licensing`, `cloview.licensing.ui`)
- **Views**:
  - **`(cloview.licensing/modal db opts)`** / **`(cloview.licensing.ui/license-modal db opts)`**
    (or keyword composite `[:cloview/license-modal {:state (:cloview/licensing db) ...}]`
    registered by `cloview.licensing/install!`): renders a closed `:ui/modal` until a
    `wrap-gated-event` feature gate requests activation, displaying the gate reason, `CLV1...`
    key input (`test-id` `"license-key"`), validation error, machine `:device-code`, and
    Unlock / Buy / Not now buttons. (Respect the WPF `WebView2` airspace rule if your window
    mounts `:ui/webview`.)
  - **`(cloview.licensing.ui/trial-badge db feature gate-spec)`**: compact `:ui/text` status
    indicator (`"3 free uses left"`, `"No free uses left"`, or `nil` once licensed).
- **Example**:
  ```clojure
  [:ui/row {:gap 8 :align :center}
   [:ui/button {:label "Export Stress Report" :variant :primary :on-press [:pro/export]}]
   (licensing-ui/trial-badge db :pro/export {:mode :trial-count :max-uses 3})
   (licensing/modal db {:product-name "Quant Desk Pro"})]
  ```

### 5.4 View & Derivation Memoization (`cloview.core.memo`)

- **Module**: `modules/core` (`cloview.core.memo`)
- **Functions**:
  - **`(memo/memo-last f)`**: single-entry value cache for expensive data derivations (for
    example filtering 500 rows or computing rolling indicators), recomputing only when its
    explicit slice arguments are no longer `=` (`identical?` slices short-circuit in `O(1)`).
  - **`(memo/memo-view f)`**: single-entry canonical view subtree cache returning an
    `identical?` normalized node when slice arguments and `(tree/components-version)` match.
  - **`(memo/counting counter-atom f)`**: test/benchmark wrapper proving zero redundant
    recomputations.
- **Slice-Keyed Usage Snippet**:
  ```clojure
  (def ^:private ledger-tab*
    (memo/memo-view
     (fn [design mode ledger-rows selected-id]
       (let [p (theme/palette design mode)]
         [:ui/scroll {:direction :vertical}
          [:ui/column {:gap 6 :style {:padding 12}}
           (for [row ledger-rows]
             [:cloview/card {:key (:id row) :shadow :none :design design :theme p
                             :title (:date row) :subtitle (:signal row)}])]]))))

  ;; In root view — typing in (:search-input db) skips ledger-tab* in O(1):
  (ledger-tab* (:design db) (:theme-mode db) (:ledger-rows db) (:selected-id db))
  ```

### 5.5 Multi-Language (`cloview.core.i18n`), `:cloview/locale-switcher` & System Clipboard (`cloview.fx.clipboard`)

- **Modules**: `modules/core` (`cloview.core.i18n`, `cloview.core.components/locale-switcher`),
  `modules/fx` (`cloview.fx.clipboard`)
- **Pure `.cljc` `i18n` Engine (`cloview.core.i18n`)**:
  - **Neutral self-named script options**: `i18n/default-locale-options`
    (`[{:id :en :label "English"} {:id :zh-Hant :label "繁體中文"} {:id :zh-Hans :label "简体中文"}]`)
    and `(i18n/locale-label loc)` (zero region pointing).
  - **BCP 47 normalization & fallback chain**: `(i18n/normalize-locale "zh-hk")` -> `:zh-Hant`,
    `(i18n/normalize-locale "zh-cn")` -> `:zh-Hans`, `(i18n/fallback-chain :zh-Hant-HK)` ->
    `[:zh-Hant-HK :zh-Hant :en]`.
  - **Catalogs & translators**: `(i18n/make-catalog raw)` normalizes both entry-major
    `{:hdr/run {:en "Run" :zh-Hant "執行"}}` and locale-major
    `{:en {:hdr/run "Run"} :zh-Hant {:hdr/run "執行"}}` maps; `(i18n/merge-catalogs & cats)`
    deep-merges catalogs; `(i18n/t cat loc k params)` and `(i18n/tr cat)` translate strings
    with regex-safe `{placeholder}` interpolation or `(fn [params] ...)` functions.
  - **Store handlers & host binding**: `(i18n/handlers {:on-change [...]})` (or `(i18n/register!)`)
    registers event `:cloview/set-locale` and subscription `:cloview/locale`. Both
    `cloview.javafx.app` and `cloview.wpf.app` automatically bind `i18n/*locale*` to
    `(i18n/effective-locale opts db)` and reactively update window titles via `:title-fn` or
    `(:cloview/title db)`.
- **System Clipboard (`cloview.fx.clipboard`)**:
  - Installed automatically by `app/install-effects!` on JavaFX (`javafx.scene.input.Clipboard`)
    and WPF (`System.Windows.Clipboard/SetDataObject` on the STA `Dispatcher`):
    - `:clipboard/copy` — `"text"` or `{:text "text" :on-success [:copied] :on-failure [:err]}`
      (or a vector of copy specs);
    - `:clipboard/read` — `{:on-success [:got-clipboard] :on-failure [:err]}`;
    - Coeffect `:clipboard` — `(st/inject-cofx :clipboard)`.
- **Example**:
  ```clojure
  (def catalog
    (i18n/make-catalog
     {:app/title  {:en "Domain Desk" :zh-Hant "域名工作台" :zh-Hans "域名工作台"}
      :dom/copied {:en "Copied {d}"  :zh-Hant "已複製 {d}" :zh-Hans "已复制 {d}"}}))

  (def tr* (i18n/tr catalog))

  [:ui/row {:gap 8 :align :center}
   [:cloview/locale-switcher {:selected (:cloview/locale db :en) :test-id "lang"}]
   [:ui/text {:text "research.acm.org"
              :selectable? true
              :context-menu [{:key :copy
                              :label "Copy"
                              :on-press [:domain/copy "research.acm.org"]}]}]]
  ```

---

## 6. Stage 4 Rich Document, Streaming & Agentic Components

Stage 4 components for rich document rendering, high-frequency streaming, and local/cloud
agentic workbenches (exercised by the `apps/nexus` flagship in
`cloview-examples/docs/ROADMAP.md`). Sections 6.1 through 6.4 (plus
`:cloview/collapsible-drawer` and `:cloview/diff-preview` in §6.5) are implemented across
`modules/core`, `modules/javafx`, and `modules/wpf`; remaining §6.5 controls stay reserved as
planned contracts.

### 6.1 `:ui/markdown-view` / `:cloview/markdown-view` — Theme-Synchronized Hybrid Markdown + HTML Viewer

`[Stage 4 Implemented — cloview.core.markdown + JavaFX & WPF]`

- **Tag / Var**: `:ui/markdown-view` (`desktop-tags`), `cloview.core.markdown/markdown-view`
- **Module**: `modules/core` (`cloview.core.markdown`) + `modules/javafx` (`cloview.javafx.stream-view`) + `modules/wpf` (`cloview.wpf.stream-view`)
- **Hosts**: `JavaFX`, `WPF`
- **Description & Architectural Design**:
  WebView-backed rich document viewer converting Markdown — including mixed Markdown +
  embedded raw HTML outputs emitted by LLMs/tools as well as rich local `README.md` and
  technical specifications — into sanitized, theme-synchronized HTML:
  - Injects `cloview.core.theme/palette` tokens (`:bg-surface`, `:bg-subtle`, `:text-primary`,
    `:text-secondary`, `:border-subtle`, `:accent`, `:success`, `:warning`, `:danger`) as
    `:root` CSS custom properties across `:fluent`, `:gnome`, and `:modern` in Light and Dark
    modes so the document surface blends seamlessly with surrounding native controls;
  - Bundles offline ES2018-compatible Markdown parsing (compatible with both OpenJFX WebKit
    and Chromium `WebView2`), syntax-highlighted fenced code blocks with one-click Copy, GFM
    tables and callout alerts, offline KaTeX math rendering, and allowlist-sanitized raw HTML
    preservation (`details`/`summary`, `kbd`, `sup`/`sub`, `table`, semantic `div`/`span`,
    sanitized inline SVG, stripping `script` and `on*` attributes);
  - Intercepts clickable inline citation anchors (`[doc:id]`, `[ext:arxiv:...]`) and local
    relative links, dispatching structured events back to `cloview.core.store` via
    `window.cloview.postMessage` instead of navigating the WebView away.
- **Props & Events**:
  - `:markdown` (`string`) or `:src` (`{:file "..."}`) — document source.
  - `:allow-html?` (`boolean`, default `true` with strict allowlist sanitizer `cloview.core.markdown/sanitize-html`).
  - `:math?` (`boolean`, default `true`) — enable `$...$` / `$$...$$` display and inline math rendering.
  - `:base-dir` (`string`, optional) — root path for resolving relative local images/links.
  - `:width`, `:height`, `:design` (`:fluent | :gnome | :modern`), `:theme` (`:light | :dark`), `:style`, `:test-id`.
  - `:on-citation-click` (`event-vector`, payload `{:kind :domain|:doc|:ext :id "..." :href "..."}`).
  - `:on-link-click` (`event-vector`, payload `{:href "..." :external? bool :external bool}`).
  - `:on-copy-code` (`event-vector`, payload `{:lang "..." :code "..."}`).
  - `:on-load` (`event-vector`, payload `{:src ...}`), `:on-error` (`event-vector`, payload `{:src ... :error "..."}`).
- **Target Scenarios**: Literature synthesis reports with clickable `[doc:id]` citations,
  rendered `SKILL.md` / `PRD.md` previews, rich release notes, and hybrid Markdown+HTML tool
  outputs.

### 6.2 `:ui/stream-view` + `cloview.core.stream` — Control-Plane / Data-Plane Decoupled High-Frequency Stream View

`[Stage 4 Implemented — cloview.core.stream + JavaFX & WPF]`

- **Tag / Var**: `:ui/stream-view` (`desktop-tags`), companion namespace `cloview.core.stream`
- **Module**: `modules/core` (`cloview.core.stream`), `modules/javafx` (`cloview.javafx.stream-view`), `modules/wpf` (`cloview.wpf.stream-view`)
- **Hosts**: `JavaFX`, `WPF`
- **Description & Architectural Design**:
  Decouples `cloview.core.store` (**Control Plane**: low-frequency run lifecycle, active tab,
  step status, selected `:stream-id`) from high-frequency token, SSE, and subprocess stdout
  deltas (**Data Plane**: `cloview.core.stream`), eliminating `O(N^2)` string concatenation,
  `app-db` GC churn, and UI-thread stalls during 50-200 token/s streaming:
  - **Immutable view prop**: views pass only an immutable `:stream-id`
    (`[:ui/stream-view {:stream-id :task-42/step-3 :format :markdown :follow-bottom? true}]`);
    `app-db` never re-renders per token chunk;
  - **Monotonic `:seq` snapshot + delta alignment**: `cloview.core.stream` assigns a strictly
    increasing `:seq` integer to every appended chunk in a bounded ring/rope buffer. When a
    user switches away from an active step/tab and returns, the newly mounted host control
    atomically reads `(stream/snapshot reg stream-id)` up to `seq N` and subscribes exclusively
    to deltas with `seq > N` — guaranteeing zero dropped and zero duplicated characters;
  - **30-60 Hz batch coalescing & lifecycle cleanup**: background chunks coalesce into `16-33 ms`
    UI-thread batches; `(stream/close-and-evict! reg stream-id)` frees completed stream buffers
    once archived to SQLite/disk;
  - **Dual host rendering modes**:
    1. `:format :plain | :log` — **zero-WebView native tail-append** (`TextBox.AppendText` on
       WPF, `TextArea.appendText` on JavaFX) with bounded line retention for build/sandbox logs;
    2. `:format :markdown` — persistent offline WebView shell with **block-frozen incremental
       DOM rendering** (completed paragraphs, lists, and code blocks freeze as immutable DOM
       nodes so text selection is never lost while only the trailing active block re-parses),
       zero-compile `CoreWebView2.PostWebMessageAsString` delta push on WPF, and `< 24 px`
       **Smart Follow-Bottom** (pausing auto-scroll whenever the user scrolls up to read).
- **Props & Events**:
  - `:stream-id` (`keyword` or `string`, required) — key in `cloview.core.stream` registry.
  - `:registry` (`stream-registry`, optional — defaults to `cloview.core.stream/default-registry`).
  - `:format` (`:markdown | :plain | :log`, default `:markdown`).
  - `:follow-bottom?` (`boolean`, default `true`) — smart sticky-bottom threshold (`< 24 px`).
  - `:max-lines` (`integer`, default `2000`, for `:plain` / `:log` mode ring truncation).
  - `:width`, `:height`, `:design`, `:theme`, `:style`, `:test-id`.
  - `:on-citation-click`, `:on-link-click`, `:on-copy-code` (when `:format :markdown`).
  - `:on-follow-change` (`event-vector`, payload `boolean` — e.g. to show a `"Jump to bottom"` pill).
  - `:on-load`, `:on-error`.
- **Target Scenarios**: Live Edge/Cloud LLM synthesis streaming, multi-step agent thought/tool
  traces, real-time `.NET` / `bb` sandbox `stdout`/`stderr` consoles, and ingestion progress logs.

### 6.3 `:cloview/task-steps` — Collapsible Multi-State Step & Progress Indicator

`[Stage 4 Implemented — cloview.core.components/task-steps]`

- **Tag / Var**: `cloview.core.components/task-steps` (`:cloview/task-steps`)
- **Module**: `modules/core` (`cloview.core.components`)
- **Hosts**: `JavaFX`, `WPF`, `Flutter (frozen V1)` (built strictly from canonical `v1-tags`)
- **Description & Architectural Design**:
  Structured multi-step workflow progress card modeled for long-running analytical pipelines
  and Plan-and-Execute agent runs:
  - Collapsible header summary bar displaying elapsed active duration and completion ratio
    (for example `Worked for 13m > 2/5 steps`, or `Completed in 42s · 5/5 steps`);
  - Rounded step list adhering strictly to Cloview's non-color-only accessibility rule:
    - `:done` — checked indicator + muted secondary text + elapsed step duration;
    - `:in-progress` — active pulse/spinner indicator + emphasized `:semibold` primary text +
      live token/s or item progress telemetry;
    - `:paused` / `:awaiting-approval` — gate indicator + `:warning` badge;
    - `:pending` — hollow step indicator + secondary text;
    - `:failed` / `:skipped` — explicit `:danger` / `:neutral` semantic badges;
  - Click-to-inspect step selection (`:selected-step-id` + `:on-select-step`) so clicking any
    completed or active step binds the detail pane's `:ui/stream-view` or `:ui/markdown-view`
    to that step's `:stream-id` or archived output, plus optional inline action buttons.
- **Props & Events**:
  - `:summary` (`string`, e.g. `"Worked for 13m"`), `:expanded?` (`boolean`, default `true`).
  - `:steps` (`[{:id kw :title "..." :subtitle "..." :status :done|:in-progress|:awaiting-approval|:paused|:pending|:failed|:skipped :duration-text "18s" :stream-id kw}]`).
  - `:selected-step-id` (`any`), `:on-select-step` (`event-vector`, payload `step-id`).
  - `:on-toggle-expand` (`event-vector`, payload `boolean`).
  - `:trailing-action` (optional cancel/retry button map or hiccup node), `:design`, `:theme`, `:style`, `:test-id`.
- **Target Scenarios**: Multi-stage literature review & codebase audit pipelines, data
  ingestion + embedding workflows, and reproducible batch job runners.

### 6.4 `:cloview/approval-banner` (`hitl-gate-card`) — Airspace-Safe Inline Human-in-the-Loop Gate

`[Stage 4 Implemented — cloview.core.components/approval-banner]`

- **Tag / Var**: `cloview.core.components/approval-banner` (`:cloview/approval-banner`)
- **Module**: `modules/core` (`cloview.core.components`)
- **Hosts**: `JavaFX`, `WPF`, `Flutter (frozen V1)` (built strictly from canonical `v1-tags`)
- **Description & Architectural Design**:
  Native inline confirmation card mounted directly in the workbench layout (deliberately
  **never** using `:ui/modal`, eliminating WPF `WebView2` HWND airspace occlusion when placed
  beside or above `:ui/markdown-view` / `:ui/stream-view`). Displays the pending action scope,
  exact command/path diff or pre-flight Cloud LLM token & cost estimate, optional context
  checkboxes, and explicit **Approve** (`:primary`), **Modify**, and **Reject** (`:danger` /
  `:secondary`) actions.
- **Props & Events**:
  - `:gate-id` (`string` / `keyword`), `:kind` (`:sandbox-exec | :file-write | :cloud-escalation | :network-fetch`).
  - `:title`, `:description`, `:details` (`[{:label "Command" :value "bb scripts/parse.clj"} {:label "Est. Tokens" :value "14,200 in / 2,000 out"}]`).
  - `:approve-label` (default `"Approve"`), `:reject-label` (default `"Reject"`), `:extra-action` (optional button map or hiccup node).
  - `:on-approve` (`event-vector`, payload `gate-id`), `:on-reject` (`event-vector`, payload `gate-id`).
  - `:tone` (default `:warning`), `:design`, `:theme`, `:style`, `:test-id`.
- **Target Scenarios**: Approving `.NET` / `bb` sandbox writes outside `scratch/`, authorizing
  outbound network requests, and confirming Cloud Frontier LLM token budgets before escalation.

### 6.5 Portable Drawers, Diff Previews & Planned Desktop Controls

`[Partially Implemented — :cloview/collapsible-drawer & :cloview/diff-preview Active; Remaining Controls Planned]`

Cross-host desktop primitives and composites harmonizing rich JavaFX control skins
(`AtlantaFX` Primer for `:modern`, `JMetro` for `:fluent`) with WinUI-grade
`iNKORE.UI.WPF.Modern` (`LGPL-2.1-or-later`, dynamically linked) templates on ClojureCLR WPF,
plus upgraded pill `ToggleSwitch` rendering for existing `:ui/switch`:

| Tag / Composite | Status & Host Backing | Props & Target Scenario |
|---|---|---|
| `:cloview/collapsible-drawer` | **Implemented** (`cloview.core.components/collapsible-drawer`, pure `v1-tags`) | `{:title :subtitle :expanded? :toggle-label :on-toggle :trailing}` + `& children` — bottom `:log` stream console drawer and collapsible inspector accordions. |
| `:cloview/diff-preview` | **Implemented** (`cloview.core.components/diff-preview`, pure `v1-tags`) | `{:path :diff :lines :max-height}` — reviewing proposed unified file edits or prompt/rule revisions before HITL approval. |
| `:ui/number-input` | Planned (`Spinner<Double>` / `iNKORE` `NumberBox`) | `{:value :min :max :step :precision :on-change}` — exact numeric parameter entry (thresholds, token caps, window lengths). |
| `:ui/tree-view` | Planned (`TreeView` / `TreeView`) | `{:roots :expanded-ids :selected-id :on-select :on-toggle}` — local repository file explorer, PDF corpus folders, and document heading outlines. |
| `:ui/file-drop-zone` | Planned (`StackPane` `DragEvent` / `Border` `AllowDrop` + `Drop`) | `{:accept-extensions ["pdf" "md" "csv"] :label :on-drop}` — drag-and-drop PDF paper and CSV ingestion directly onto the workbench. |
| `:cloview/breadcrumb-bar` | Planned (portable `:ui/row` composite) | `{:segments [{:id :label}] :on-navigate}` — corpus -> collection -> document -> section trail navigation. |
| `:cloview/command-palette` | Planned (inline overlay search card, airspace-safe) | `{:open? :query :commands :on-query :on-execute :on-dismiss}` — `Ctrl+K` keyboard-driven skill, document, and action launcher. |
| `:cloview/citation-chip` | Planned (portable `:ui/button` / `:ui/box` pill composite) | `{:doc-id :label :year :verified? :on-press}` — compact inline/footnote reference badge jumping directly to local PDF metadata or citation graph neighbors. |
