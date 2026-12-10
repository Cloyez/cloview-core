;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.markdown
  "Portable offline Markdown + allowlist-sanitized HTML document shell and theme CSS
  token bridge for `:ui/markdown-view` and `:ui/stream-view` (`:format :markdown`).

  Design highlights:
  - `sanitize-html`: pure `.cljc` culture-invariant allowlist HTML sanitizer stripping
    `<script>...</script>`, `<style>...</style>`, `<iframe>`, `<object>`, `<embed>`,
    `<form>`, inline `on*=` JS event attributes, and `javascript:` / `vbscript:` URIs
    while preserving semantic HTML (`details`/`summary`, `table`, `kbd`, `code`, `pre`,
    `blockquote`, headings, lists, `sup`/`sub`, `del`, `span`, `div`, `a`, `img`).
  - `palette-css-vars`: maps `cloview.core.theme/resolve-spec` (`:fluent`, `:gnome`,
    `:modern` in `:light` / `:dark`) to `--cv-*` CSS custom properties.
  - `shell-html`: 100% offline HTML5 document with strictly ES2018-compatible JS
    (OpenJFX 11/17/21+ WebKit and Chromium `WebView2`), block-frozen incremental
    streaming (`#cv-frozen` + `#cv-tail`), `< 24 px` Smart Follow-Bottom, `[Copy]` code
    buttons, GFM tables & alerts, `$...$` / `$$...$$` math blocks, and interactive
    `[domain:...]`, `[doc:...]`, `[ext:...]` reference chips.

  Pure .cljc: no reader conditionals, no host interop."
  (:require [clojure.string :as str]
            [cloview.core.order :as order]
            [cloview.core.text :as text]
            [cloview.core.theme :as theme]))

;; ---------------------------------------------------------------------------
;; Allowlist HTML sanitizer (pure .cljc, culture-invariant)

(def allowed-tags
  "Safe HTML element names preserved by `sanitize-html`."
  #{"details" "summary" "table" "thead" "tbody" "tfoot" "caption" "tr" "th" "td"
    "kbd" "code" "pre" "blockquote" "strong" "em" "b" "i" "ul" "ol" "li" "p"
    "br" "hr" "h1" "h2" "h3" "h4" "h5" "h6" "sup" "sub" "del" "span" "div" "a" "img"})

(def ^:private void-tags
  #{"br" "hr" "img"})

(def ^:private forbidden-block-tags
  "Paired container tags stripped together with their entire inner content."
  #{"script" "style" "iframe" "object" "form"})

(def ^:private allowed-attrs
  #{"href" "src" "title" "alt" "class" "id" "colspan" "rowspan" "align" "open"
    "width" "height" "rel" "dir" "lang" "role" "aria-label"})

(defn- ws-char? [ch]
  (or (= ch " ") (= ch "\t") (= ch "\n") (= ch "\r")))

(defn- name-start-char? [ch]
  (let [c (text/ascii-lower ch)]
    (and (= 1 (count c))
         (let [u (int (nth c 0))]
           (and (>= u 97) (<= u 122))))))

(defn- name-char? [ch]
  (let [c (text/ascii-lower ch)]
    (and (= 1 (count c))
         (let [u (int (nth c 0))]
           (or (and (>= u 97) (<= u 122))
               (and (>= u 48) (<= u 57))
               (= ch "-")
               (= ch "_")
               (= ch ":"))))))

(defn- skip-spaces [s i n]
  (loop [j i]
    (if (and (< j n) (ws-char? (subs s j (inc j))))
      (recur (inc j))
      j)))

(defn- find-tag-end
  "Index of closing `>` for tag starting at `i`, respecting quoted attribute strings,
  or -1 if unclosed."
  [s i n]
  (loop [j i, quote-ch nil]
    (if (>= j n)
      -1
      (let [ch (subs s j (inc j))]
        (cond
          (some? quote-ch)
          (recur (inc j) (if (= ch quote-ch) nil quote-ch))

          (or (= ch "\"") (= ch "'"))
          (recur (inc j) ch)

          (= ch ">")
          j

          :else
          (recur (inc j) nil))))))

(defn- find-closing-tag-end
  "Find matching `</tag-lower ...>` starting at or after `from-idx`. Returns index just
  past `>` of the closing tag, or `n` when unclosed for raw-text `script`/`style` tags,
  or -1 when no closing tag is present."
  [s from-idx n tag-lower]
  (let [needle (str "</" tag-lower)
        tlen (count needle)]
    (loop [j from-idx]
      (if (>= j n)
        (if (or (= tag-lower "script") (= tag-lower "style")) n -1)
        (let [lt (str/index-of s "<" j)]
          (if (nil? lt)
            (if (or (= tag-lower "script") (= tag-lower "style")) n -1)
            (if (and (<= (+ lt tlen) n)
                     (= needle (text/ascii-lower (subs s lt (+ lt tlen))))
                     (let [after-pos (+ lt tlen)]
                       (or (= after-pos n)
                           (let [ach (subs s after-pos (inc after-pos))]
                             (or (= ach ">") (ws-char? ach) (= ach "/"))))))
              (let [gt (str/index-of s ">" (+ lt tlen))]
                (if (some? gt) (inc gt) n))
              (recur (inc lt)))))))))

(defn- escape-attr [v]
  (-> (str v)
      (str/replace "&" "&amp;")
      (str/replace "\"" "&quot;")
      (str/replace "<" "&lt;")
      (str/replace ">" "&gt;")))

(def ^:private hex-val
  {"0" 0 "1" 1 "2" 2 "3" 3 "4" 4 "5" 5 "6" 6 "7" 7 "8" 8 "9" 9
   "a" 10 "b" 11 "c" 12 "d" 13 "e" 14 "f" 15})

(defn- decode-entity-token [ent]
  (let [low (text/ascii-lower ent)]
    (cond
      (= low "colon") ":"
      (= low "tab") ""
      (= low "newline") ""
      (= low "amp") "&"
      (str/starts-with? low "#x")
      (let [digits (subs low 2)]
        (if (and (pos? (count digits)) (<= (count digits) 6))
          (let [code (reduce (fn [acc i]
                               (when acc
                                 (when-some [d (get hex-val (subs digits i (inc i)))]
                                   (+ (* 16 acc) d))))
                             0
                             (range (count digits)))]
            (if (and code (<= code 127))
              (if (<= code 32) "" (str (char code)))
              ""))
          ""))
      (str/starts-with? low "#")
      (let [digits (subs low 1)]
        (if (and (pos? (count digits)) (<= (count digits) 7))
          (let [code (reduce (fn [acc i]
                               (when acc
                                 (let [d (get hex-val (subs digits i (inc i)))]
                                   (when (and d (< d 10))
                                     (+ (* 10 acc) d)))))
                             0
                             (range (count digits)))]
            (if (and code (<= code 127))
              (if (<= code 32) "" (str (char code)))
              ""))
          ""))
      :else (str "&" ent ";"))))

(defn- normalize-uri-for-scheme-check [raw]
  (let [s (str raw)
        n (count s)
        decoded (loop [i 0, out []]
                  (if (>= i n)
                    (str/join "" out)
                    (let [ch (subs s i (inc i))
                          code (int (nth s i))]
                      (cond
                        (<= code 32)
                        (recur (inc i) out)

                        (= ch "&")
                        (let [semi (str/index-of s ";" (inc i))]
                          (if (and (some? semi) (<= (- semi i) 12))
                            (recur (inc semi) (conj out (decode-entity-token (subs s (inc i) semi))))
                            (recur (inc i) (conj out ch))))

                        :else
                        (recur (inc i) (conj out ch))))))]
    (text/ascii-lower decoded)))

(defn- safe-uri? [attr-name raw-val]
  (let [norm (normalize-uri-for-scheme-check raw-val)]
    (cond
      (str/starts-with? norm "javascript:") false
      (str/starts-with? norm "vbscript:") false
      (str/starts-with? norm "data:")
      (and (= attr-name "src")
           (str/starts-with? norm "data:image/")
           (not (str/starts-with? norm "data:image/svg")))
      :else true)))

(defn- parse-and-sanitize-attrs [attr-str]
  (let [n (count attr-str)]
    (loop [i 0, out []]
      (let [i (skip-spaces attr-str i n)]
        (if (>= i n)
          out
          (let [ch (subs attr-str i (inc i))]
            (if (= ch "/")
              (recur (inc i) out)
              (let [name-end (loop [j i]
                               (if (and (< j n)
                                        (let [c (subs attr-str j (inc j))]
                                          (and (not (ws-char? c))
                                               (not= c "=")
                                               (not= c "/"))))
                                 (recur (inc j))
                                 j))]
                (if (= name-end i)
                  (recur (inc i) out)
                  (let [raw-name (subs attr-str i name-end)
                        aname (text/ascii-lower raw-name)
                        after-name (skip-spaces attr-str name-end n)
                        has-eq? (and (< after-name n) (= "=" (subs attr-str after-name (inc after-name))))
                        [aval next-i]
                        (if-not has-eq?
                          [nil after-name]
                          (let [vstart (skip-spaces attr-str (inc after-name) n)]
                            (if (>= vstart n)
                              ["" n]
                              (let [q (subs attr-str vstart (inc vstart))]
                                (if (or (= q "\"") (= q "'"))
                                  (let [qend (str/index-of attr-str q (inc vstart))]
                                    (if (some? qend)
                                      [(subs attr-str (inc vstart) qend) (inc qend)]
                                      [(subs attr-str (inc vstart) n) n]))
                                  (let [vend (loop [k vstart]
                                               (if (and (< k n) (not (ws-char? (subs attr-str k (inc k)))))
                                                 (recur (inc k))
                                                 k))]
                                    [(subs attr-str vstart vend) vend]))))))
                        keep-attr? (and (not (str/starts-with? aname "on"))
                                        (or (contains? allowed-attrs aname)
                                            (and (str/starts-with? aname "data-")
                                                 (> (count aname) 5)))
                                        (if (or (= aname "href") (= aname "src"))
                                          (safe-uri? aname (or aval ""))
                                          true))]
                    (recur next-i
                           (if keep-attr?
                             (conj out (if (nil? aval)
                                         aname
                                         (str aname "=\"" (escape-attr aval) "\"")))
                             out))))))))))))

(defn sanitize-html
  "Sanitize raw HTML string `s` using an explicit tag and attribute allowlist.
  Strips `<script>...</script>`, `<style>...</style>`, `<iframe>`, `<object>`, `<embed>`,
  `<form>`, HTML comments, disallowed tags, `on*=` event handlers, and `javascript:` /
  `vbscript:` URIs in `href`/`src`."
  [s]
  (let [s (str (or s ""))
        n (count s)]
    (loop [i 0, out []]
      (if (>= i n)
        (str/join "" out)
        (let [lt (str/index-of s "<" i)]
          (if (nil? lt)
            (str/join "" (conj out (subs s i n)))
            (let [out (if (> lt i) (conj out (subs s i lt)) out)]
              (cond
                ;; HTML comment <!-- ... -->
                (and (<= (+ lt 4) n) (= "<!--" (subs s lt (+ lt 4))))
                (let [cend (str/index-of s "-->" (+ lt 4))]
                  (recur (if (some? cend) (+ cend 3) n) out))

                ;; Closing tag </tag...>
                (and (<= (+ lt 3) n)
                     (= "/" (subs s (inc lt) (+ lt 2)))
                     (name-start-char? (subs s (+ lt 2) (+ lt 3))))
                (let [gt (find-tag-end s (+ lt 2) n)]
                  (if (neg? gt)
                    (recur (inc lt) (conj out "&lt;"))
                    (let [t-end (loop [j (+ lt 2)]
                                  (if (and (< j gt) (name-char? (subs s j (inc j))))
                                    (recur (inc j))
                                    j))
                          tname (text/ascii-lower (subs s (+ lt 2) t-end))]
                      (if (and (contains? allowed-tags tname)
                               (not (contains? void-tags tname)))
                        (recur (inc gt) (conj out (str "</" tname ">")))
                        (recur (inc gt) out)))))

                ;; Opening tag <tag...>
                (and (<= (+ lt 2) n)
                     (name-start-char? (subs s (inc lt) (+ lt 2))))
                (let [gt (find-tag-end s (inc lt) n)]
                  (if (neg? gt)
                    (recur (inc lt) (conj out "&lt;"))
                    (let [t-end (loop [j (inc lt)]
                                  (if (and (< j gt) (name-char? (subs s j (inc j))))
                                    (recur (inc j))
                                    j))
                          tname (text/ascii-lower (subs s (inc lt) t-end))
                          attr-part (subs s t-end gt)
                          self-closing? (str/ends-with? (str/trim attr-part) "/")]
                      (cond
                        (contains? forbidden-block-tags tname)
                        (if self-closing?
                          (recur (inc gt) out)
                          (let [close-end (find-closing-tag-end s (inc gt) n tname)]
                            (recur (if (pos? close-end) close-end (inc gt)) out)))

                        (contains? allowed-tags tname)
                        (let [attrs (parse-and-sanitize-attrs attr-part)
                              attr-suffix (if (seq attrs) (str " " (str/join " " attrs)) "")]
                          (recur (inc gt) (conj out (str "<" tname attr-suffix ">"))))

                        :else
                        (recur (inc gt) out)))))

                ;;<!DOCTYPE ...> or <?...?> declarations
                (and (<= (+ lt 2) n)
                     (let [c2 (subs s (inc lt) (+ lt 2))]
                       (or (= c2 "!") (= c2 "?"))))
                (let [gt (find-tag-end s (inc lt) n)]
                  (if (neg? gt)
                    (recur (inc lt) (conj out "&lt;"))
                    (recur (inc gt) out)))

                ;; Bare `<` in prose/math (e.g. `dist < 24`)
                :else
                (recur (inc lt) (conj out "&lt;"))))))))))

;; ---------------------------------------------------------------------------
;; Theme CSS custom properties

(defn palette-css-vars
  "Map `cloview.core.theme/resolve-spec` (`:fluent`, `:gnome`, `:modern` in `:light` or
  `:dark`) to the 10 `--cv-*` CSS custom properties consumed by `shell-html`."
  ([] (palette-css-vars nil nil))
  ([spec]
   (if (and (map? spec) (not (contains? spec :bg-canvas)))
     (palette-css-vars (:design spec) (or (:mode spec) (:theme spec)))
     (palette-css-vars nil spec)))
  ([design theme]
   (let [p (theme/resolve-spec design theme)]
     {"--cv-bg"      (:bg-canvas p)
      "--cv-surface" (:bg-surface p)
      "--cv-subtle"  (:bg-subtle p)
      "--cv-fg"      (:text-primary p)
      "--cv-muted"   (:text-secondary p)
      "--cv-border"  (:border-subtle p)
      "--cv-accent"  (:accent p)
      "--cv-success" (:success p)
      "--cv-warning" (:warning p)
      "--cv-danger"  (:danger p)})))

;; ---------------------------------------------------------------------------
;; Minimal portable JSON string encoder for embedding initial state in `<script>`

(defn- hex4 [n]
  (let [digits "0123456789abcdef"]
    (apply str (map (fn [shift]
                      (let [d (bit-and (bit-shift-right n shift) 15)]
                        (subs digits d (inc d))))
                    [12 8 4 0]))))

(defn- js-safe-json-str
  "Encode string `s` as a JSON string literal safe for embedding directly inside an HTML
  `<script>` block (escapes `<`, `>`, `&`, U+2028, U+2029, quotes, backslashes, and
  control characters)."
  [s]
  (let [s (str (or s ""))
        n (count s)]
    (loop [i 0, out ["\""]]
      (if (>= i n)
        (str/join "" (conj out "\""))
        (let [ch (subs s i (inc i))
              code (int (nth s i))]
          (recur
           (inc i)
           (conj out
                 (cond
                   (= ch "\"") "\\\""
                   (= ch "\\") "\\\\"
                   (= ch "\n") "\\n"
                   (= ch "\r") "\\r"
                   (= ch "\t") "\\t"
                   (= ch "<") "\\u003c"
                   (= ch ">") "\\u003e"
                   (= ch "&") "\\u0026"
                   (= code 8232) "\\u2028"
                   (= code 8233) "\\u2029"
                   (< code 32) (str "\\u" (hex4 code))
                   :else ch))))))))

(defn- css-vars->style-rules [vars]
  (str/join " "
            (map (fn [[k v]] (str k ": " v ";"))
                 (order/sort-by-str first vars))))

(defn- css-vars->json [vars]
  (str "{"
       (str/join ","
                 (map (fn [[k v]]
                        (str (js-safe-json-str k) ":" (js-safe-json-str v)))
                      (order/sort-by-str first vars)))
       "}"))

;; ---------------------------------------------------------------------------
;; Offline ES2018-compatible HTML5 document shell

(def ^:private preinit-shim-script
  "<script id=\"cloview-preinit-shim\">(function(){var w=window,q=w.__cloviewQueue=w.__cloviewQueue||[],c=w.cloview=w.cloview||{};c._listeners=c._listeners||[];if(typeof c.postMessage!=='function'){c.postMessage=function(p){var j=JSON.stringify(p===undefined?null:p);if(w.__cloviewHost&&typeof w.__cloviewHost.postMessage==='function'){w.__cloviewHost.postMessage(j);}else if(w.chrome&&w.chrome.webview&&typeof w.chrome.webview.postMessage==='function'){w.chrome.webview.postMessage(j);}else{q.push(j);}};}if(typeof c.onHostData!=='function'){c.onHostData=function(fn){if(typeof fn==='function'){c._listeners.push(fn);if(c.hostData!==undefined){try{fn(c.hostData);}catch(e){}}}};}if(typeof c._deliverHostData!=='function'){c._deliverHostData=function(d){c.hostData=d;var ls=c._listeners?c._listeners.slice():[];for(var i=0;i<ls.length;i++){try{ls[i](d);}catch(e){}}if(typeof c._onHostData==='function'){try{c._onHostData(d);}catch(e){}}try{w.dispatchEvent(new CustomEvent('cloview:host-data',{detail:d}));}catch(e){}};}})();</script>")

(def ^:private shell-css
  "html, body {
  margin: 0;
  padding: 0;
  background: var(--cv-surface);
  color: var(--cv-fg);
  font-family: -apple-system, BlinkMacSystemFont, \"Segoe UI\", \"Cantarell\", \"Inter\", Roboto, sans-serif;
  font-size: 13.5px;
  line-height: 1.58;
  word-wrap: break-word;
  overflow-wrap: break-word;
}
#cv-doc {
  padding: 12px 16px;
}
h1, h2, h3, h4, h5, h6 {
  margin: 14px 0 8px 0;
  font-weight: 600;
  line-height: 1.3;
  color: var(--cv-fg);
}
h1:first-child, h2:first-child, h3:first-child, p:first-child { margin-top: 0; }
h1 { font-size: 1.45em; border-bottom: 1px solid var(--cv-border); padding-bottom: 5px; }
h2 { font-size: 1.25em; border-bottom: 1px solid var(--cv-border); padding-bottom: 4px; }
h3 { font-size: 1.1em; }
h4, h5, h6 { font-size: 1.0em; }
p { margin: 0 0 10px 0; }
ul, ol { margin: 0 0 10px 0; padding-left: 22px; }
li { margin: 3px 0; }
hr { border: 0; border-top: 1px solid var(--cv-border); margin: 12px 0; }
blockquote {
  margin: 8px 0 10px 0;
  padding: 6px 12px;
  border-left: 3px solid var(--cv-border);
  background: var(--cv-subtle);
  color: var(--cv-muted);
  border-radius: 4px;
}
blockquote p:last-child { margin-bottom: 0; }
a {
  color: var(--cv-accent);
  text-decoration: none;
}
a:hover { text-decoration: underline; }
code {
  font-family: \"Cascadia Mono\", \"JetBrains Mono\", Consolas, \"Courier New\", monospace;
  font-size: 0.9em;
  background: var(--cv-subtle);
  border: 1px solid var(--cv-border);
  border-radius: 4px;
  padding: 1px 5px;
}
.cv-code-wrap {
  margin: 8px 0 12px 0;
  border: 1px solid var(--cv-border);
  border-radius: 6px;
  background: var(--cv-subtle);
  overflow: hidden;
}
.cv-code-hdr {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 10px;
  border-bottom: 1px solid var(--cv-border);
  font-size: 11px;
  color: var(--cv-muted);
  font-family: \"Cascadia Mono\", Consolas, monospace;
}
.cv-copy-btn {
  cursor: pointer;
  background: var(--cv-surface);
  color: var(--cv-fg);
  border: 1px solid var(--cv-border);
  border-radius: 4px;
  padding: 2px 8px;
  font-size: 11px;
  font-family: inherit;
}
.cv-copy-btn:hover {
  border-color: var(--cv-accent);
  color: var(--cv-accent);
}
.cv-code-wrap pre {
  margin: 0;
  padding: 10px 12px;
  overflow-x: auto;
}
.cv-code-wrap pre code {
  background: transparent;
  border: 0;
  padding: 0;
  font-size: 12.5px;
  line-height: 1.45;
}
table {
  border-collapse: collapse;
  width: 100%;
  margin: 8px 0 12px 0;
  font-size: 13px;
}
th, td {
  border: 1px solid var(--cv-border);
  padding: 6px 10px;
}
th {
  background: var(--cv-subtle);
  font-weight: 600;
}
kbd {
  font-family: Consolas, monospace;
  font-size: 11px;
  padding: 1px 5px;
  border: 1px solid var(--cv-border);
  border-radius: 4px;
  background: var(--cv-subtle);
}
details {
  margin: 8px 0 10px 0;
  padding: 6px 10px;
  border: 1px solid var(--cv-border);
  border-radius: 6px;
  background: var(--cv-subtle);
}
summary {
  cursor: pointer;
  font-weight: 600;
}
.cv-alert {
  margin: 8px 0 12px 0;
  padding: 8px 12px;
  border-left: 4px solid var(--cv-accent);
  background: var(--cv-subtle);
  border-radius: 4px;
}
.cv-alert-title {
  font-weight: 700;
  font-size: 11.5px;
  letter-spacing: 0.03em;
  margin-bottom: 4px;
}
.cv-alert-note, .cv-alert-important { border-left-color: var(--cv-accent); }
.cv-alert-note .cv-alert-title, .cv-alert-important .cv-alert-title { color: var(--cv-accent); }
.cv-alert-tip { border-left-color: var(--cv-success); }
.cv-alert-tip .cv-alert-title { color: var(--cv-success); }
.cv-alert-warning { border-left-color: var(--cv-warning); }
.cv-alert-warning .cv-alert-title { color: var(--cv-warning); }
.cv-alert-caution { border-left-color: var(--cv-danger); }
.cv-alert-caution .cv-alert-title { color: var(--cv-danger); }
.cv-chip {
  display: inline-block;
  cursor: pointer;
  background: var(--cv-subtle);
  color: var(--cv-accent);
  border: 1px solid var(--cv-border);
  border-radius: 10px;
  padding: 0 7px;
  margin: 0 2px;
  font-size: 11.5px;
  font-weight: 600;
  line-height: 1.5;
  font-family: inherit;
}
.cv-chip:hover {
  border-color: var(--cv-accent);
}
.cv-math-display {
  margin: 10px 0;
  padding: 8px 12px;
  background: var(--cv-subtle);
  border: 1px solid var(--cv-border);
  border-radius: 6px;
  font-family: \"Cambria Math\", \"Latin Modern Math\", \"Times New Roman\", serif;
  font-size: 1.06em;
  text-align: center;
  overflow-x: auto;
}
.cv-math-inline {
  font-family: \"Cambria Math\", \"Latin Modern Math\", \"Times New Roman\", serif;
  font-style: italic;
  padding: 0 2px;
}")

(def ^:private shell-js
  "(function(){
  var cfg = window.__cvInit || {};
  var allowHtml = cfg.allowHtml !== false;
  var mathEnabled = cfg.math !== false;
  var streamMode = !!cfg.stream;
  var followEnabled = cfg.followBottom !== false;
  var isPinned = true;
  var programmaticScroll = false;
  var tailBuffer = '';
  var rafPending = false;
  var codeStore = {};
  var codeSeq = 0;

  var frozenEl = document.getElementById('cv-frozen');
  var tailEl = document.getElementById('cv-tail');

  function postToHost(payload) {
    if (window.cloview && typeof window.cloview.postMessage === 'function') {
      window.cloview.postMessage(payload);
    } else if (window.chrome && window.chrome.webview && typeof window.chrome.webview.postMessage === 'function') {
      window.chrome.webview.postMessage(JSON.stringify(payload));
    }
  }

  function applyCssVars(vars) {
    if (!vars || typeof vars !== 'object') return;
    var rootStyle = document.documentElement.style;
    for (var k in vars) {
      if (Object.prototype.hasOwnProperty.call(vars, k) && vars[k] !== null && vars[k] !== undefined) {
        rootStyle.setProperty(k, String(vars[k]));
      }
    }
  }

  function escHtml(s) {
    return String(s === null || s === undefined ? '' : s)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/\"/g, '&quot;');
  }

  var ALLOWED_TAGS = {
    details:1, summary:1, table:1, thead:1, tbody:1, tfoot:1, caption:1, tr:1, th:1, td:1,
    kbd:1, code:1, pre:1, blockquote:1, strong:1, em:1, b:1, i:1, ul:1, ol:1, li:1, p:1,
    br:1, hr:1, h1:1, h2:1, h3:1, h4:1, h5:1, h6:1, sup:1, sub:1, del:1, span:1, div:1, a:1, img:1
  };
  var VOID_TAGS = {br:1, hr:1, img:1};
  var ALLOWED_ATTRS = {
    href:1, src:1, title:1, alt:1, 'class':1, id:1, colspan:1, rowspan:1, align:1, open:1,
    width:1, height:1, rel:1, dir:1, lang:1, role:1, 'aria-label':1
  };

  function isSafeUri(attr, val) {
    var dec = String(val || '').replace(/&#x([0-9a-f]+);?/gi, function(_, h) {
      var c = parseInt(h, 16);
      return isNaN(c) ? '' : String.fromCharCode(c);
    }).replace(/&#([0-9]+);?/g, function(_, d) {
      var c = parseInt(d, 10);
      return isNaN(c) ? '' : String.fromCharCode(c);
    }).replace(/&colon;?/gi, ':').replace(/[\\x00-\\x20]+/g, '').toLowerCase();
    if (dec.indexOf('javascript:') === 0 || dec.indexOf('vbscript:') === 0) return false;
    if (dec.indexOf('data:') === 0) {
      return attr === 'src' && dec.indexOf('data:image/') === 0 && dec.indexOf('data:image/svg') !== 0;
    }
    return true;
  }

  function sanitizeRawHtml(input) {
    var s = String(input || '');
    s = s.replace(/<!--[\\s\\S]*?-->/g, '');
    s = s.replace(/<(script|style|iframe|object|form)\\b[^>]*>[\\s\\S]*?<\\/\\1\\s*>/gi, '');
    s = s.replace(/<(script|style)\\b[^>]*>[\\s\\S]*/gi, '');
    s = s.replace(/<\\/?(iframe|object|embed|form)\\b[^>]*>/gi, '');
    return s.replace(/<(\\/?)([A-Za-z][A-Za-z0-9:-]*)([^>]*)>/g, function(_, slash, rawTag, rawAttrs) {
      var t = rawTag.toLowerCase();
      if (!ALLOWED_TAGS[t]) return '';
      if (slash) return VOID_TAGS[t] ? '' : ('</' + t + '>');
      var cleanAttrs = [];
      var attrRe = /([A-Za-z_:][A-Za-z0-9_.:-]*)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'=<>`]+)))?/g;
      var m;
      while ((m = attrRe.exec(rawAttrs)) !== null) {
        var an = m[1].toLowerCase();
        if (an.indexOf('on') === 0) continue;
        if (!ALLOWED_ATTRS[an] && an.indexOf('data-') !== 0) continue;
        var hasVal = m[2] !== undefined || m[3] !== undefined || m[4] !== undefined;
        var av = m[2] !== undefined ? m[2] : (m[3] !== undefined ? m[3] : (m[4] !== undefined ? m[4] : ''));
        if ((an === 'href' || an === 'src') && !isSafeUri(an, av)) continue;
        cleanAttrs.push(hasVal ? (an + '=\"' + escHtml(av) + '\"') : an);
      }
      return '<' + t + (cleanAttrs.length ? (' ' + cleanAttrs.join(' ')) : '') + '>';
    });
  }

  function formatTex(tex) {
    return escHtml(tex)
      .replace(/\\\\alpha\\b/g, 'alpha')
      .replace(/\\\\beta\\b/g, 'beta')
      .replace(/\\\\gamma\\b/g, 'gamma')
      .replace(/\\\\delta\\b/g, 'delta')
      .replace(/\\\\sigma\\b/g, 'sigma')
      .replace(/\\\\mu\\b/g, 'mu')
      .replace(/\\\\pi\\b/g, 'pi')
      .replace(/\\\\sum\\b/g, 'SUM')
      .replace(/\\\\times\\b/g, ' x ')
      .replace(/\\\\leq\\b/g, '<=')
      .replace(/\\\\geq\\b/g, '>=')
      .replace(/\\\\neq\\b/g, '!=')
      .replace(/\\\\rightarrow\\b/g, '->');
  }

  function renderInline(raw) {
    var tokens = [];
    function stash(html) {
      var idx = tokens.length;
      tokens.push(html);
      return '\\u0001T' + idx + 'T\\u0001';
    }

    var s = String(raw || '');

    // 1. Inline code spans `...`
    s = s.replace(/`([^`\\n]+)`/g, function(_, code) {
      return stash('<code>' + escHtml(code) + '</code>');
    });

    // 2. Display math $$...$$ and inline math $...$
    if (mathEnabled) {
      s = s.replace(/\\$\\$([^$]+)\\$\\$/g, function(_, tex) {
        return stash('<div class=\"cv-math-display\" data-math=\"display\">' + formatTex(tex.trim()) + '</div>');
      });
      s = s.replace(/\\$([^\\s$][^$\\n]*?[^\\s$]|[^\\s$])\\$/g, function(_, tex) {
        return stash('<span class=\"cv-math-inline\" data-math=\"inline\">' + formatTex(tex) + '</span>');
      });
    }

    // 3. Reference chips: [domain:example.com], [doc:id], [ext:id]
    s = s.replace(/\\[(domain|doc|ext):([^\\]]+)\\](?!\\()/g, function(_, kind, rawId) {
      var id = rawId.trim();
      var href = kind === 'domain'
        ? ((id.indexOf('http://') === 0 || id.indexOf('https://') === 0) ? id : ('https://' + id))
        : (kind + ':' + id);
      var label = kind === 'domain' ? id : (kind + ':' + id);
      return stash(
        '<button type=\"button\" class=\"cv-chip\" data-cv-citation=\"1\" data-kind=\"' +
        escHtml(kind) + '\" data-id=\"' + escHtml(id) + '\" data-href=\"' + escHtml(href) + '\">' +
        escHtml(label) + '</button>'
      );
    });

    // 4. Markdown images ![alt](src) and links [label](href)
    s = s.replace(/!\\[([^\\]]*)\\]\\(([^)\\s]+)\\)/g, function(_, alt, src) {
      if (!isSafeUri('src', src)) return escHtml(alt);
      return stash('<img src=\"' + escHtml(src) + '\" alt=\"' + escHtml(alt) + '\">');
    });
    s = s.replace(/\\[([^\\]]+)\\]\\(([^)\\s]+)\\)/g, function(_, label, href) {
      if (!isSafeUri('href', href)) return escHtml(label);
      return stash('<a href=\"' + escHtml(href) + '\">' + renderInline(label) + '</a>');
    });

    // 5. Sanitize or escape remaining HTML
    s = allowHtml ? sanitizeRawHtml(s) : escHtml(s);

    // 6. Bold, italic, strikethrough
    s = s.replace(/\\*\\*([^*\\n]+)\\*\\*/g, '<strong>$1</strong>');
    s = s.replace(/__([^_\\n]+)__/g, '<strong>$1</strong>');
    s = s.replace(/~~([^~\\n]+)~~/g, '<del>$1</del>');
    s = s.replace(/(^|[^*\\w])\\*([^*\\n]+)\\*(?!\\*)/g, '$1<em>$2</em>');
    s = s.replace(/(^|[^_\\w])_([^_\\n]+)_(?!_)/g, '$1<em>$2</em>');

    // 7. Restore stashed tokens
    s = s.replace(/\\u0001T(\\d+)T\\u0001/g, function(_, idx) {
      return tokens[parseInt(idx, 10)] || '';
    });
    return s;
  }

  function splitTableRow(line) {
    var t = line.trim();
    if (t.charAt(0) === '|') t = t.slice(1);
    if (t.charAt(t.length - 1) === '|') t = t.slice(0, -1);
    var parts = t.split('|');
    var out = [];
    for (var i = 0; i < parts.length; i++) out.push(parts[i].trim());
    return out;
  }

  function isTableSep(line) {
    var t = line.trim();
    if (t.indexOf('|') === -1 && t.indexOf('-') === -1) return false;
    var cells = splitTableRow(t);
    if (!cells.length) return false;
    for (var i = 0; i < cells.length; i++) {
      if (!/^:?-{3,}:?$/.test(cells[i])) return false;
    }
    return true;
  }

  function colAlign(spec) {
    var left = spec.charAt(0) === ':';
    var right = spec.charAt(spec.length - 1) === ':';
    if (left && right) return 'center';
    if (right) return 'right';
    if (left) return 'left';
    return '';
  }

  function makeCodeBlockHtml(lang, codeText) {
    var id = 'c' + (++codeSeq);
    codeStore[id] = {lang: lang || '', code: codeText};
    var langLabel = lang ? escHtml(lang) : 'text';
    return '<div class=\"cv-code-wrap\">' +
      '<div class=\"cv-code-hdr\"><span>' + langLabel + '</span>' +
      '<button type=\"button\" class=\"cv-copy-btn\" data-copy-id=\"' + id + '\">[Copy]</button></div>' +
      '<pre><code class=\"language-' + escHtml(lang || 'plain') + '\">' + escHtml(codeText) + '</code></pre></div>';
  }

  function renderMarkdown(md) {
    var src = String(md === null || md === undefined ? '' : md).replace(/\\r\\n?/g, '\\n');
    if (!src.trim()) return '';
    var lines = src.split('\\n');
    var out = [];
    var i = 0;
    var n = lines.length;

    while (i < n) {
      var line = lines[i];
      var trimmed = line.trim();

      if (!trimmed) {
        i++;
        continue;
      }

      // Fenced code block ```lang or ~~~lang
      var fenceMatch = /^ {0,3}(`{3,}|~{3,})\\s*([^\\s`~]*).*$/.exec(line);
      if (fenceMatch) {
        var fenceStr = fenceMatch[1];
        var fenceChar = fenceStr.charAt(0);
        var fenceLen = fenceStr.length;
        var lang = fenceMatch[2] || '';
        var codeLines = [];
        i++;
        var closeRe = new RegExp('^ {0,3}' + (fenceChar === '`' ? '`' : '~') + '{' + fenceLen + ',}\\\\s*$');
        while (i < n && !closeRe.test(lines[i])) {
          codeLines.push(lines[i]);
          i++;
        }
        if (i < n) i++;
        out.push(makeCodeBlockHtml(lang, codeLines.join('\\n')));
        continue;
      }

      // Multi-line display math block $$ ... $$
      if (mathEnabled && trimmed.indexOf('$$') === 0) {
        if (trimmed !== '$$' && trimmed.length > 4 && trimmed.slice(-2) === '$$') {
          out.push('<div class=\"cv-math-display\" data-math=\"display\">' + formatTex(trimmed.slice(2, -2).trim()) + '</div>');
          i++;
          continue;
        }
        var mathLines = [];
        if (trimmed.length > 2) mathLines.push(trimmed.slice(2));
        i++;
        while (i < n) {
          var ml = lines[i];
          var mt = ml.trim();
          if (mt.slice(-2) === '$$') {
            if (mt.length > 2) mathLines.push(mt.slice(0, -2));
            i++;
            break;
          }
          mathLines.push(ml);
          i++;
        }
        out.push('<div class=\"cv-math-display\" data-math=\"display\">' + formatTex(mathLines.join('\\n').trim()) + '</div>');
        continue;
      }

      // ATX Headings # .. ######
      var hMatch = /^ {0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$/.exec(line);
      if (hMatch) {
        var lvl = hMatch[1].length;
        out.push('<h' + lvl + '>' + renderInline(hMatch[2]) + '</h' + lvl + '>');
        i++;
        continue;
      }

      // Horizontal rule
      if (/^ {0,3}(?:-{3,}|\\*{3,}|_{3,})\\s*$/.test(line)) {
        out.push('<hr>');
        i++;
        continue;
      }

      // Blockquote or GFM Alert (> [!NOTE] | [!TIP] | [!IMPORTANT] | [!WARNING] | [!CAUTION])
      if (/^ {0,3}>\\s?/.test(line)) {
        var qLines = [];
        while (i < n && /^ {0,3}>\\s?/.test(lines[i])) {
          qLines.push(lines[i].replace(/^ {0,3}>\\s?/, ''));
          i++;
        }
        var alertMatch = /^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]\\s*(.*)$/i.exec((qLines[0] || '').trim());
        if (alertMatch) {
          var kindUp = alertMatch[1].toUpperCase();
          var kindLow = kindUp.toLowerCase();
          var bodyLines = [];
          if (alertMatch[2]) bodyLines.push(alertMatch[2]);
          for (var qi = 1; qi < qLines.length; qi++) bodyLines.push(qLines[qi]);
          out.push(
            '<div class=\"cv-alert cv-alert-' + kindLow + '\" data-alert=\"' + kindLow + '\">' +
            '<div class=\"cv-alert-title\">[' + kindUp + ']</div>' +
            renderMarkdown(bodyLines.join('\\n')) +
            '</div>'
          );
        } else {
          out.push('<blockquote>' + renderMarkdown(qLines.join('\\n')) + '</blockquote>');
        }
        continue;
      }

      // GFM Table
      if (line.indexOf('|') !== -1 && (i + 1) < n && isTableSep(lines[i + 1])) {
        var headers = splitTableRow(lines[i]);
        var aligns = splitTableRow(lines[i + 1]);
        i += 2;
        var tbl = '<table><thead><tr>';
        for (var hi = 0; hi < headers.length; hi++) {
          var al = hi < aligns.length ? colAlign(aligns[hi]) : '';
          tbl += '<th' + (al ? (' style=\"text-align:' + al + '\"') : '') + '>' + renderInline(headers[hi]) + '</th>';
        }
        tbl += '</tr></thead><tbody>';
        while (i < n && lines[i].trim() && lines[i].indexOf('|') !== -1) {
          var cells = splitTableRow(lines[i]);
          tbl += '<tr>';
          for (var ci = 0; ci < headers.length; ci++) {
            var cal = ci < aligns.length ? colAlign(aligns[ci]) : '';
            var cellVal = ci < cells.length ? cells[ci] : '';
            tbl += '<td' + (cal ? (' style=\"text-align:' + cal + '\"') : '') + '>' + renderInline(cellVal) + '</td>';
          }
          tbl += '</tr>';
          i++;
        }
        tbl += '</tbody></table>';
        out.push(tbl);
        continue;
      }

      // Unordered or ordered list
      var ulMatch = /^ {0,3}[-*+]\\s+(.*)$/.exec(line);
      var olMatch = !ulMatch ? /^ {0,3}\\d+\\.\\s+(.*)$/.exec(line) : null;
      if (ulMatch || olMatch) {
        var isOl = !!olMatch;
        var listTag = isOl ? 'ol' : 'ul';
        var itemRe = isOl ? /^ {0,3}\\d+\\.\\s+(.*)$/ : /^ {0,3}[-*+]\\s+(.*)$/;
        var itemsHtml = [];
        while (i < n) {
          var im = itemRe.exec(lines[i]);
          if (!im) break;
          var itemText = im[1];
          itemText = itemText.replace(/^\\[[xX]\\]\\s+/, '<strong>[DONE]</strong> ').replace(/^\\[ \\]\\s+/, '<code>[ ]</code> ');
          itemsHtml.push('<li>' + renderInline(itemText) + '</li>');
          i++;
        }
        out.push('<' + listTag + '>' + itemsHtml.join('') + '</' + listTag + '>');
        continue;
      }

      // Raw HTML block pass-through when allowHtml is enabled
      var htmlBlockMatch = allowHtml ? /^ {0,3}<(details|table|pre|div|blockquote)\\b/i.exec(line) : null;
      if (htmlBlockMatch) {
        var btag = htmlBlockMatch[1].toLowerCase();
        var closeTagRe = new RegExp('<\\/' + btag + '\\s*>', 'i');
        var openTagRe = new RegExp('<' + btag + '\\b', 'i');
        var depth = 0;
        var hLines = [];
        while (i < n) {
          var hl = lines[i];
          hLines.push(hl);
          if (openTagRe.test(hl)) depth++;
          if (closeTagRe.test(hl)) {
            depth--;
            if (depth <= 0) { i++; break; }
          }
          i++;
        }
        out.push(sanitizeRawHtml(hLines.join('\\n')));
        continue;
      }

      // Paragraph
      var pLines = [];
      while (i < n) {
        var pl = lines[i];
        var pt = pl.trim();
        if (!pt) break;
        if (/^ {0,3}(`{3,}|~{3,})/.test(pl)) break;
        if (/^ {0,3}#{1,6}\\s+/.test(pl)) break;
        if (/^ {0,3}>\\s?/.test(pl)) break;
        if (/^ {0,3}(?:[-*+]|\\d+\\.)\\s+/.test(pl)) break;
        if (/^ {0,3}(?:-{3,}|\\*{3,}|_{3,})\\s*$/.test(pl)) break;
        if (pl.indexOf('|') !== -1 && (i + 1) < n && isTableSep(lines[i + 1])) break;
        pLines.push(pt);
        i++;
      }
      out.push('<p>' + renderInline(pLines.join(' ')) + '</p>');
    }
    return out.join('\\n');
  }

  function hasNonEmptyAfter(lines, idx) {
    for (var k = idx + 1; k < lines.length; k++) {
      if (lines[k].trim() !== '') return true;
    }
    return false;
  }

  function splitFrozenAndTail(buf) {
    var norm = String(buf || '').replace(/\\r\\n?/g, '\\n');
    var lines = norm.split('\\n');
    var completed = [];
    var blockStart = 0;
    var fenceChar = null;
    var fenceLen = 0;
    var inMath = false;
    var htmlDepth = 0;

    for (var i = 0; i < lines.length; i++) {
      var line = lines[i];
      var trimmed = line.trim();

      if (fenceChar === null) {
        var fm = /^ {0,3}(`{3,}|~{3,})/.exec(line);
        if (fm) {
          fenceChar = fm[1].charAt(0);
          fenceLen = fm[1].length;
          continue;
        }
      } else {
        var closeRe = new RegExp('^ {0,3}' + (fenceChar === '`' ? '`' : '~') + '{' + fenceLen + ',}\\\\s*$');
        if (closeRe.test(line)) {
          fenceChar = null;
          fenceLen = 0;
        }
        continue;
      }

      if (mathEnabled && trimmed.indexOf('$$') === 0) {
        if (!(trimmed !== '$$' && trimmed.length > 4 && trimmed.slice(-2) === '$$')) {
          inMath = !inMath;
          continue;
        }
      } else if (inMath && trimmed.slice(-2) === '$$') {
        inMath = false;
        continue;
      }
      if (inMath) continue;

      if (allowHtml) {
        if (/<(details|table|pre|div)\\b/i.test(line)) htmlDepth++;
        if (/<\\/(details|table|pre|div)\\s*>/i.test(line) && htmlDepth > 0) htmlDepth--;
      }

      if (trimmed === '' && htmlDepth === 0 && hasNonEmptyAfter(lines, i)) {
        var chunk = lines.slice(blockStart, i).join('\\n');
        if (chunk.trim() !== '') {
          completed.push(chunk);
        }
        while ((i + 1) < lines.length && lines[i + 1].trim() === '') {
          i++;
        }
        blockStart = i + 1;
      }
    }

    return {
      completed: completed,
      tail: lines.slice(blockStart).join('\\n')
    };
  }

  function distanceFromBottom() {
    var docEl = document.documentElement;
    var body = document.body;
    var scrollTop = window.pageYOffset !== undefined ? window.pageYOffset : (docEl.scrollTop || (body ? body.scrollTop : 0));
    var clientH = window.innerHeight || docEl.clientHeight || 0;
    var scrollH = Math.max(docEl.scrollHeight || 0, body ? (body.scrollHeight || 0) : 0);
    return scrollH - (scrollTop + clientH);
  }

  function scrollToBottomIfPinned() {
    if (!followEnabled || !isPinned) return;
    programmaticScroll = true;
    var maxScroll = Math.max(
      document.documentElement.scrollHeight || 0,
      document.body ? (document.body.scrollHeight || 0) : 0
    );
    window.scrollTo(0, maxScroll);
    setTimeout(function() { programmaticScroll = false; }, 0);
  }

  window.addEventListener('scroll', function() {
    if (programmaticScroll) return;
    var nowPinned = distanceFromBottom() < 24;
    if (nowPinned !== isPinned) {
      isPinned = nowPinned;
      postToHost({type: 'follow-state', pinned: isPinned});
    }
  });

  function flushStreamFrame() {
    var parts = splitFrozenAndTail(tailBuffer);
    if (parts.completed.length > 0) {
      for (var i = 0; i < parts.completed.length; i++) {
        var html = renderMarkdown(parts.completed[i]);
        if (html) {
          var wrap = document.createElement('div');
          wrap.className = 'cv-frozen-block';
          wrap.innerHTML = html;
          frozenEl.appendChild(wrap);
        }
      }
    }
    tailBuffer = parts.tail;
    tailEl.innerHTML = tailBuffer ? renderMarkdown(tailBuffer) : '';
    scrollToBottomIfPinned();
  }

  function scheduleStreamRender() {
    if (rafPending) return;
    rafPending = true;
    var ran = false;
    var run = function() {
      if (ran) return;
      ran = true;
      rafPending = false;
      flushStreamFrame();
    };
    if (typeof window.requestAnimationFrame === 'function') {
      window.requestAnimationFrame(run);
    }
    setTimeout(run, 16);
  }

  function renderFullDoc(md) {
    tailBuffer = '';
    tailEl.innerHTML = '';
    frozenEl.innerHTML = renderMarkdown(md || '');
  }

  function handleHostMessage(msg) {
    if (!msg || typeof msg !== 'object') return;
    if (msg.cssVars) applyCssVars(msg.cssVars);
    if (typeof msg.allowHtml === 'boolean') allowHtml = msg.allowHtml;
    if (typeof msg.math === 'boolean') mathEnabled = msg.math;

    var t = msg.type;
    if (t === 'theme') {
      return;
    }
    if (t === 'doc') {
      streamMode = false;
      renderFullDoc(msg.markdown || '');
      return;
    }
    if (t === 'stream-reset') {
      streamMode = true;
      if (typeof msg.followBottom === 'boolean') followEnabled = msg.followBottom;
      if (followEnabled) isPinned = true;
      frozenEl.innerHTML = '';
      tailEl.innerHTML = '';
      tailBuffer = String(msg.text || '');
      flushStreamFrame();
      return;
    }
    if (t === 'stream-delta') {
      streamMode = true;
      var delta = String(msg.text || '');
      if (!delta) return;
      tailBuffer += delta;
      scheduleStreamRender();
      return;
    }
    if (t === 'follow') {
      followEnabled = !!msg.followBottom;
      if (followEnabled) {
        var changed = !isPinned;
        isPinned = true;
        scrollToBottomIfPinned();
        if (changed) postToHost({type: 'follow-state', pinned: true});
      }
    }
  }

  function onRawMessage(raw) {
    var msg = raw;
    if (typeof raw === 'string') {
      try { msg = JSON.parse(raw); } catch (e) { return; }
    }
    handleHostMessage(msg);
  }

  document.addEventListener('click', function(e) {
    var target = e.target;
    while (target && target !== document) {
      if (target.getAttribute && target.getAttribute('data-copy-id')) {
        e.preventDefault();
        var cid = target.getAttribute('data-copy-id');
        var entry = codeStore[cid] || {lang: '', code: ''};
        postToHost({type: 'copy-code', lang: entry.lang, code: entry.code});
        return;
      }
      if (target.getAttribute && target.getAttribute('data-cv-citation') === '1') {
        e.preventDefault();
        postToHost({
          type: 'citation-click',
          kind: target.getAttribute('data-kind') || '',
          id: target.getAttribute('data-id') || '',
          href: target.getAttribute('data-href') || ''
        });
        return;
      }
      if (target.tagName && target.tagName.toLowerCase() === 'a') {
        var href = target.getAttribute('href');
        if (href !== null && href !== undefined) {
          e.preventDefault();
          var low = href.toLowerCase();
          var ext = low.indexOf('http://') === 0 || low.indexOf('https://') === 0 || low.indexOf('mailto:') === 0;
          postToHost({type: 'link-click', href: href, external: ext});
          return;
        }
      }
      target = target.parentNode;
    }
  });

  window.__cvDeliver = onRawMessage;
  if (window.cloview && typeof window.cloview.onHostData === 'function') {
    window.cloview.onHostData(onRawMessage);
  } else {
    window.addEventListener('cloview:host-data', function(e) {
      if (e && e.detail) onRawMessage(e.detail);
    });
  }
  if (window.chrome && window.chrome.webview && typeof window.chrome.webview.addEventListener === 'function') {
    window.chrome.webview.addEventListener('message', function(e) {
      if (e && e.data !== undefined) onRawMessage(e.data);
    });
  }

  if (streamMode) {
    tailBuffer = String(cfg.initialMarkdown || '');
    flushStreamFrame();
  } else if (cfg.initialMarkdown) {
    renderFullDoc(cfg.initialMarkdown);
  }
})();")

(defn shell-html
  "Generate a complete, 100% offline ES2018-compatible HTML5 document for
  `:ui/markdown-view` (`:stream? false`) or `:ui/stream-view` (`:stream? true`)."
  ([] (shell-html {}))
  ([{:keys [design theme allow-html? math? stream? initial-markdown follow-bottom?]}]
   (let [vars (palette-css-vars design theme)
         allow? (if (nil? allow-html?) true (boolean allow-html?))
         math-on? (if (nil? math?) true (boolean math?))
         stream-on? (boolean stream?)
         follow-on? (if (nil? follow-bottom?) true (boolean follow-bottom?))
         init-md (str (or initial-markdown ""))]
     (str "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
          preinit-shim-script
          "<style>:root { " (css-vars->style-rules vars) " }\n"
          shell-css
          "</style></head><body>"
          "<div id=\"cv-doc\"><div id=\"cv-frozen\"></div><div id=\"cv-tail\"></div></div>"
          "<script>window.__cvInit = {"
          "allowHtml:" (if allow? "true" "false") ","
          "math:" (if math-on? "true" "false") ","
          "stream:" (if stream-on? "true" "false") ","
          "followBottom:" (if follow-on? "true" "false") ","
          "cssVars:" (css-vars->json vars) ","
          "initialMarkdown:" (js-safe-json-str init-md)
          "};\n"
          shell-js
          "</script></body></html>"))))

(defn markdown-view
  "Convenience hiccup constructor returning `[:ui/markdown-view props]`."
  [props]
  [:ui/markdown-view (or props {})])
