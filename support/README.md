# Support Page

cloview's page on the Clogem support site,
**https://cloyez.github.io/_sites/cloview/**: what cloview is,
what it does today, how to get started, where to ask for help, its privacy
policy, and its source licences, in five languages.

Each page follows the Clogem Support Hub architecture: one self-contained HTML
file per language, zero JavaScript, zero cookies, nothing loaded from external
sites, a strict SHA-256 `Content-Security-Policy` allowing only its own inline
stylesheet, `data:` SVG images, and (on the three pages set in LXGW WenKai)
same-origin subsetted WOFF2 fonts, plus a pure-CSS Auto / Light / Dark theme
switcher and a pure-HTML `<details>` language dropdown.

```bash
bb support-page             # builds dist-support/cloview/ (5 pages) + dist-support/glyphs/
bash support/fonts.sh       # subsets LXGW WenKai v1.530 into dist-support/cloview/fonts/ (Python 3.12 or 3.13)
bb support-fonts            # prints the pinned font and subset plan read by support/fonts.sh
bb test:support-page        # runs the support page contract and workflow publishing tests on Babashka
clojure -M:test support     # runs cloview.support-page-test on the JVM (also included in clojure -M:test)
```

| Language | Address | Built file | Size |
| --- | --- | --- | --- |
| English (default) | [`cloview/`](https://cloyez.github.io/_sites/cloview/) | `cloview/index.html` | 39,363 bytes |
| 繁體中文 (Traditional Chinese, Taiwan wording) | [`cloview/zh-Hant/`](https://cloyez.github.io/_sites/cloview/zh-Hant/) | `cloview/zh-Hant/index.html` | 40,975 bytes |
| 简体中文 (Simplified Chinese) | [`cloview/zh-Hans/`](https://cloyez.github.io/_sites/cloview/zh-Hans/) | `cloview/zh-Hans/index.html` | 40,885 bytes |
| Português (Brasil) | [`cloview/pt-BR/`](https://cloyez.github.io/_sites/cloview/pt-BR/) | `cloview/pt-BR/index.html` | 40,284 bytes |
| Español (España) | [`cloview/es-ES/`](https://cloyez.github.io/_sites/cloview/es-ES/) | `cloview/es-ES/index.html` | 40,584 bytes |

- **Source of words and markup**: all translatable prose lives in
  `support/i18n/<tag>.edn` (`en.edn`, `zh-Hant.edn`, `zh-Hans.edn`,
  `pt-BR.edn`, `es-ES.edn`). `support/support_page.clj` is dependency-free
  standard Clojure (running identically under Babashka and pure JVM
  `org.clojure/clojure 1.12.6`) and adds HTML5 markup and Ocean Teal-Cyan CSS
  only. `support/cloview.svg` is the self-contained 48-unit master icon
  embedded as a `data:image/svg+xml;base64,...` URI in both the header and the
  page favicon.
- **Language parity and links**: `support-page/parity-problems` enforces 100%
  parity across all five language files—every section ID, block layout, link
  target, inline `[:code ...]`, and `[:pre ...]` command block must match
  `en.edn`. Links to English-only pages (`support-page/english-only`) carry
  `hreflang="en"` and a localized note (`[:span.en-note ...]`) on non-English
  pages.
- **Typography and font subsetting**:
  - `en`, `zh-Hant`, and `zh-Hans` set body text, controls, and pills in
    [LXGW WenKai](https://github.com/lxgw/LxgwWenKai) (`v1.530`, Regular `400`
    and Medium `500`, SIL Open Font License 1.1), while keeping system sans
    fonts for headings and monospace fonts for code.
  - `pt-BR` and `es-ES` keep the system sans-serif stacks throughout, declare
    zero `@font-face` rules, load zero font files, omit `font-src` from their
    `Content-Security-Policy`, and omit any font credit from their footers.
    Portuguese and Spanish labels in the language switcher on WenKai pages also
    resolve to system sans stacks via `:lang(pt)` and `:lang(es)`.
  - `support/fonts.edn` pins the exact release URLs, SHA-256 digests,
    `OFL-LXGW-WenKai.txt` licence file, and per-subset byte caps (`wenkai-latin-400`,
    `wenkai-latin-500`, `wenkai-hant-400`, `wenkai-hant-500`, `wenkai-sc-400`,
    `wenkai-sc-500`, `wenkai-names-500`). `support/fonts.sh` (LF line endings)
    verifies every SHA-256 digest, installs hash-pinned `fonttools==4.66.1`
    and `brotli==1.2.0` into an isolated Python 3.12/3.13 virtualenv outside
    the repository, subsets each WOFF2 file from `dist-support/glyphs/*.txt`,
    verifies full glyph cmap coverage, and enforces every subset's byte cap.
- **Standing footer copyright rule**: every page's footer opens with the exact
  unsplit line `© 2026 EchoJustus (Jiapeng Ji). cloview.` across all five
  languages (`support-page/copyright-holder`, following `CLAUDE.md` in
  `cloyez/_sites`). No translation file holds or alters the
  copyright notice.
- **Standing `<main>` content width rule**: `.page` (`max-width: 62rem`,
  centered) is the single column-width bound for `<main>`. Direct prose blocks
  inside `<main> <section>` (`section > p`, `section > ul`, `section > h3`)
  span `100%` of the section width with no narrower flush-left `max-width` cap,
  aligning edge-to-edge with `.cards`, `<pre>`, and `<footer>` (`main` uses
  `grid-template-columns: minmax(0, 1fr)` and `section` uses `min-width: 0`,
  following `CLAUDE.md` in `cloyez/_sites`). Only `<header>`'s `.lead` keeps
  its own hero deck measure.
- **Output budget**: built pages are written to `dist-support/cloview/`
  (git-ignored and cleaned by `bb clean`), totalling **202,091 bytes** in all,
  with every page held under the 64 KB (`65,536`-byte) per-page budget.
- **Publishing workflow**: `.github/workflows/support-page.yml` runs on pushes
  to `main` touching `support/**`, `.github/workflows/support-page.yml`, or
  `bb.edn`, and on manual `workflow_dispatch` (never on `pull_request`).
  - `build` (no secrets, `persist-credentials: false`) runs
    `bb test:support-page`, `bb support-page`, and `bash support/fonts.sh`
    (with `~/.cache/cloview/fonts` cached by `hashFiles('support/fonts.edn')`),
    then uploads `dist-support/cloview/` as an artifact.
  - `publish` downloads the artifact without checking out repository code or
    installing packages, verifies `fonts/*.woff2` are present, clones
    `gh-pages` of `cloyez/_sites` over SSH using pinned GitHub
    `KNOWN_HOSTS` fingerprints, replaces `cloview/` alone, verifies no path
    outside `cloview/` is staged, and pushes `HEAD:gh-pages` without `--force`
    (retrying from a fresh clone up to 3 times on concurrent hub updates). If
    `CLOGEM_SUPPORT_DEPLOY_KEY` is unset, `publish` exits `0` with a notice.

## One-time deploy-key setup (`CLOGEM_SUPPORT_DEPLOY_KEY`)

1. Generate a dedicated passwordless Ed25519 SSH key pair for this repository:
   `ssh-keygen -t ed25519 -N "" -C "cloview-core support page" -f cloview-support-deploy`
2. In **`cloyez/_sites` > Settings > Deploy keys** (with Deploy keys enabled in
   **`Cloyez` > Organization Settings > Member privileges**), add the public
   key (`cloview-support-deploy.pub`) with **Allow write access** enabled.
3. In **`Cloyez/cloview-core` > Settings > Secrets and variables > Actions**,
   create a repository secret named `CLOGEM_SUPPORT_DEPLOY_KEY` containing the
   full private key (`cloview-support-deploy`), then delete the local key files.
