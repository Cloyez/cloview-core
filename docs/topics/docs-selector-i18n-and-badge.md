# Topic `docs/selector-i18n-and-badge`

Branch `docs/selector-i18n-and-badge` in `cloview-core`, opened on 2026-12-08 from `main`
at `a8acedd` ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Add a standalone vector live-preview badge (`docs/assets/selector-badge.svg`), wire the
clickable `htmlpreview.github.io` live configurator link into `README.md`, and add full
five-locale internationalization (`en`, `fr`, `zh-CN`, `zh-HK`, `zh-TW`) to
`docs/selector.html` with `htmlpreview.github.io` and offline compatibility:

1. **Local SVG badge & `README.md` live-preview embed (`docs/assets/selector-badge.svg`,
   `README.md`):**
   - Add a zero-dependency standalone XML SVG pill badge (`height="32"`,
     `docs/assets/selector-badge.svg`) styled in dark slate (`#1F2328`) and GitHub/Fluent
     blue (`#0969DA`) with accessible `role="img"` and `<title>`.
   - Embed the clickable live-preview badge at the top of `## Choosing your Target Host,
     OS and Design System` in `README.md`, and link the live configurator URL
     (`https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html`)
     alongside [`docs/selector.html`](../selector.html) in `### AI Prompt Builder
     (Vibe-Coding & Power-User Stacks)` and `## Documentation map`.
2. **Five-locale internationalization & interactive R plot prompt alignment
   (`docs/selector.html`):**
   - Add a five-button header language switcher (`English`, `Français`, `简体中文`,
     `繁體中文(香港)`, `繁體中文(台灣)`) next to the Dark/Light UI mode toggle, updating
     `<html lang="...">`, `document.title`, all filter sections and pills, token swatch
     labels, host recommendation cards, per-host default theme and caveat notices, and the
     entire AI Prompt Builder UI.
   - Localize both generated AI workflows (**Workflow 1: Vibe-Coding 4-Question Guided
     Interview** and **Workflow 2: Power-User Stack Constraint Block**) into the active
     locale while preserving exact Clojure/CLI identifiers (`bb init`, `CLAUDE.md`,
     `:design`, `:theme`, `cloview.core.theme`, `cloview.core.components`,
     `cloview.bridge.rplot/interactive-plot-view`, `:ui/interactive-plot`,
     `clojure -M:static-check`).
   - Maintain distinct regional IT vocabulary across `fr`, `zh-CN`, `zh-HK` (`軟件`, `組件`,
     `代碼`, `按需啟用`, `複製至剪貼簿`, `提示詞構建器`), and `zh-TW` (`軟體`, `元件`,
     `程式碼`, `依需啟用`, `複製到剪貼簿`, `提示詞產生器`).
   - Keep all CSS and JavaScript 100% inline with zero external CDN, font, or script
     requests, guard `localStorage` and `history.replaceState` with `try/catch`, support
     `#lang=` / `?lang=` / `navigator.language` detection, and initialize via
     `document.readyState === "loading"` check so asynchronous `document.write` injection
     under `htmlpreview.github.io` renders immediately.

## Out of scope

- Modifying any Clojure/ClojureCLR/ClojureDart module code or `cloview-examples`.
- External hosting or non-inline asset dependencies in `docs/selector.html`.

## Done when

- `docs/assets/selector-badge.svg` parses cleanly as standalone XML SVG with `0` external
  requests;
- `README.md` embeds the clickable `docs/assets/selector-badge.svg` badge targeting the
  exact `htmlpreview.github.io` Gist URL and contains `0` emoji;
- `docs/selector.html` passes JavaScript syntax verification, achieves 100% key parity and
  non-empty translations across `en`, `fr`, `zh-CN`, `zh-HK`, and `zh-TW` with distinct
  `zh-HK` vs `zh-TW` regional vocabulary, and includes `document.readyState` immediate-init
  guards with `0` external `<script src>` or `<link href>` dependencies;
- `clojure -M:static-check` passes with `0` problems in `cloview-core`.
