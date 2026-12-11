;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
;;
;; Parts of this file (`git!`, `stand-in!` and the hook that refuses one push)
;; are adapted from test/portal_test.clj of EchoJustus/clogem-support, under
;; the MIT License:
;;
;;   Copyright 2026 EchoJustus
;;
;;   Permission is hereby granted, free of charge, to any person obtaining a
;;   copy of this software and associated documentation files (the
;;   "Software"), to deal in the Software without restriction, including
;;   without limitation the rights to use, copy, modify, merge, publish,
;;   distribute, sublicense, and/or sell copies of the Software, and to
;;   permit persons to whom the Software is furnished to do so, subject to
;;   the following conditions:
;;
;;   The above copyright notice and this permission notice shall be included
;;   in all copies or substantial portions of the Software.
;;
;;   THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS
;;   OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
;;   MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
;;   IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY
;;   CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT,
;;   TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE
;;   SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
(ns cloview.support-page-test
  "The support page (support/README.md): `bb support-page`
  (support/support_page.clj) from support/i18n/*.edn, five pages in five
  languages, each held to the site's publishing rules: no script, nothing
  loaded from elsewhere, exact SHA-256 CSP, pure-CSS theme and pure-HTML
  language switchers, WCAG-AA Ocean Teal-Cyan contrast, section order,
  standing copyright footer, per-page byte budget, 100% cross-language
  parity, font subsetting plan and LF script hygiene, and
  .github/workflows/support-page.yml tested against a local bare gh-pages
  git repository stand-in."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.walk :as walk]
            [support-page :as sp])
  (:import (java.io File)
           (java.net URI)
           (java.nio.charset StandardCharsets)
           (java.nio.file Files)
           (java.nio.file.attribute FileAttribute PosixFilePermissions)
           (java.security MessageDigest)
           (java.util Base64 Locale)
           (java.util.regex Pattern)))

(def langs
  "The page's languages, in the switcher's order: English first (default),
  then Traditional Chinese before Simplified."
  ["en" "zh-Hant" "zh-Hans" "pt-BR" "es-ES"])

(def base "https://cloyez.github.io/_sites/cloview/")
(defn- url-of [lang] (if (= lang "en") base (str base lang "/")))
(defn- path-of [lang] (if (= lang "en") "index.html" (str lang "/index.html")))
(def ^:private translations (rest langs))

(def ^:private wenkai-langs
  "The pages set in LXGW WenKai; pt-BR and es-ES keep the system's fonts."
  #{"en" "zh-Hant" "zh-Hans"})
(def ^:private system-langs ["pt-BR" "es-ES"])

(defn- slurp-utf8 [p]
  (slurp (io/file p) :encoding "UTF-8"))

(defn- slurp-lf [p]
  (str/replace (slurp-utf8 p) "\r\n" "\n"))

(defn- temp-dir ^File [prefix]
  (.toFile (Files/createTempDirectory prefix (make-array FileAttribute 0))))

(defn- delete-tree! [^File f]
  (when (and f (or (.exists f) (Files/isSymbolicLink (.toPath f))))
    (when (and (.isDirectory f) (not (Files/isSymbolicLink (.toPath f))))
      (doseq [^File child (or (.listFiles f) (make-array File 0))]
        (delete-tree! child)))
    (try (.setWritable f true) (catch Exception _))
    (Files/deleteIfExists (.toPath f))))

(defn- rel-files [^File root]
  (if-not (.isDirectory root)
    #{}
    (let [root-path (.toPath (.getCanonicalFile root))]
      (set (for [^File f (file-seq root)
                 :when (.isFile f)]
             (str/replace (str (.relativize root-path (.toPath (.getCanonicalFile f)))) "\\" "/"))))))

(def ^:private words
  "Each language's words, read directly here."
  (into {} (for [l langs] [l (edn/read-string (slurp-utf8 (str "support/i18n/" l ".edn")))])))

(def ^:private en (words "en"))
(def ^:private svg (sp/icon-svg))

(def ^:private built
  "What `sp/build!` writes: every file under cloview/, and each page."
  (let [dir (temp-dir "cloview-support-page-")]
    (try
      (let [result (sp/build! (str dir))
            root   (io/file dir "cloview")
            gdir   (io/file dir "glyphs")]
        {:result result
         :files  (rel-files root)
         :html   (into {} (for [l langs :let [f (io/file root (path-of l))] :when (.isFile f)]
                            [l (slurp-utf8 f)]))
         :glyphs (into {} (for [^File f (or (.listFiles gdir) (make-array File 0))
                                :when (and (.isFile f) (str/ends-with? (.getName f) ".txt"))]
                            [(str/replace (.getName f) #"\.txt$" "") (slurp-utf8 f)]))})
      (finally
        (delete-tree! dir)))))

(defn- html [lang] (get-in built [:html lang] ""))
(defn- style-of [h] (second (re-find #"(?s)<style>(.*?)</style>" h)))
(defn- without-faces [s] (str/replace (str s) #"@font-face\{[^}]*\}\n?" ""))
(def ^:private style (style-of (html "en")))
(def ^:private system-style (style-of (html "pt-BR")))

(defn- sha256-base64 [^String s]
  (.encodeToString (Base64/getEncoder)
                   (.digest (MessageDigest/getInstance "SHA-256") (.getBytes s StandardCharsets/UTF_8))))

(defn- hrefs-of [h]
  (map second (re-seq #"<a [^>]*\bhref=\"([^\"]*)\"" h)))

(defn- unescape [s]
  (-> s
      (str/replace "&apos;" "'")
      (str/replace "&quot;" "\"")
      (str/replace "&lt;" "<")
      (str/replace "&gt;" ">")
      (str/replace "&amp;" "&")))

(defn- esc [s]
  (-> s
      (str/replace "&" "&amp;")
      (str/replace "<" "&lt;")
      (str/replace ">" "&gt;")
      (str/replace "\"" "&quot;")
      (str/replace "'" "&apos;")))

(defn- switcher [h]
  (re-find #"(?s)<nav aria-label=\"[^\"]*\"><details class=\"langs\">.*?</details></nav>" h))

(defn- body-text [h]
  (-> (subs h (or (str/index-of h "<body>") 0))
      (str/replace #"(?s)<svg.*?</svg>" " ")
      (str/replace #"<[^>]+>" " ")
      unescape))

(defn- section-html [h id]
  (re-find (re-pattern (str "(?s)<section aria-labelledby=\"" id "-title\" id=\"" id "\">.*?</section>")) h))

(def sections ["about" "status" "start" "help" "privacy" "source"])

;; ---------------------------------------------------------------------------
;; Pure-Clojure WCAG 2.1 contrast & alpha compositing helpers

(defn- parse-css-color [c]
  (cond
    (map? c) c
    (str/starts-with? c "#")
    {:r (double (Long/parseLong (subs c 1 3) 16))
     :g (double (Long/parseLong (subs c 3 5) 16))
     :b (double (Long/parseLong (subs c 5 7) 16))
     :a 1.0}
    :else
    (let [[_ r g b a] (re-matches #"rgba\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*([0-9.]+)\s*\)" c)]
      {:r (parse-double r) :g (parse-double g) :b (parse-double b) :a (parse-double a)})))

(defn- color-over [fg bg]
  (let [f (parse-css-color fg)
        b (parse-css-color bg)
        a (:a f)
        i (- 1.0 a)]
    {:r (+ (* (:r f) a) (* (:r b) i))
     :g (+ (* (:g f) a) (* (:g b) i))
     :b (+ (* (:b f) a) (* (:b b) i))
     :a 1.0}))

(defn- srgb-linear [channel-255]
  (let [s (/ (double channel-255) 255.0)]
    (if (<= s 0.04045)
      (/ s 12.92)
      (Math/pow (/ (+ s 0.055) 1.055) 2.4))))

(defn- luminance [c]
  (let [{:keys [r g b]} (parse-css-color c)]
    (+ (* 0.2126 (srgb-linear r))
       (* 0.7152 (srgb-linear g))
       (* 0.0722 (srgb-linear b)))))

(defn- contrast-ratio [c1 c2]
  (let [l1 (luminance c1)
        l2 (luminance c2)]
    (/ (+ (max l1 l2) 0.05)
       (+ (min l1 l2) 0.05))))

;; ---------------------------------------------------------------------------
;; The five files

(deftest the-build-writes-five-pages-and-nothing-else
  (is (= #{"index.html" "zh-Hans/index.html" "zh-Hant/index.html" "pt-BR/index.html" "es-ES/index.html"}
         (:files built)))
  (testing "and each matches sp/page-html deterministically"
    (doseq [l langs]
      (is (= (html l) (sp/page-html words l svg)) l))))

;; ---------------------------------------------------------------------------
;; Security, CSP & self-containment

(deftest no-page-runs-anything
  (doseq [l langs :let [h (html l)]]
    (testing l
      (is (str/starts-with? h "<!doctype html>"))
      (is (not (str/includes? (str/lower-case h) "<script")))
      (is (not (re-find #"(?i)\son[a-z]+\s*=" h)) "no event handlers")
      (is (not (re-find #"(?i)\sstyle\s*=" h)) "no inline style attributes")
      (is (= 1 (count (re-seq #"<style>" h))) "one inline style"))))

(deftest every-head-is-the-hubs
  (doseq [l langs :let [h (html l) {:keys [title description]} (words l)]]
    (testing l
      (testing "CSP allows the one style by SHA-256, data: images, and font-src 'self' only on WenKai pages"
        (is (= (without-faces (if (wenkai-langs l) style system-style)) (without-faces (style-of h))))
        (let [content (some-> (re-find #"<meta content=\"([^\"]*)\" http-equiv=\"Content-Security-Policy\">" h) second unescape)]
          (is (= (str "default-src 'none'; style-src 'sha256-" (some-> (style-of h) sha256-base64) "'; "
                      "img-src data:; " (when (wenkai-langs l) "font-src 'self'; ") "base-uri 'none'; form-action 'none'")
                 content))
          (is (not (str/includes? (str content) "script-src")))
          (is (not (re-find #"https?:|\*|//" (str/replace (str content) #"'sha256-[A-Za-z0-9+/=]+'" "")))
              "no external origin in CSP")
          (if (wenkai-langs l)
            (is (= ["font-src 'self'"] (re-seq #"font-src[^;]*" (str content))))
            (is (not (str/includes? (str content) "font-src"))))))
      (doseq [tag [(str "<html lang=\"" l "\">")
                   "<meta content=\"no-referrer\" name=\"referrer\">"
                   "<meta content=\"light dark\" name=\"color-scheme\">"
                   "<meta content=\"#F4F6F9\" media=\"(prefers-color-scheme: light)\" name=\"theme-color\">"
                   "<meta content=\"#0D1117\" media=\"(prefers-color-scheme: dark)\" name=\"theme-color\">"
                   (str "<link href=\"" (url-of l) "\" rel=\"canonical\">")
                   "<meta charset=\"utf-8\">"
                   "<meta content=\"width=device-width, initial-scale=1\" name=\"viewport\">"
                   (str "<title>" (esc title) "</title>")
                   (str "<meta content=\"" (esc description) "\" name=\"description\">")]]
        (is (str/includes? h tag) tag))
      (is (>= (count description) 50))
      (testing "alternates cover all five tags, pt, es, and x-default"
        (let [alts (for [[_ href lang] (re-seq #"<link href=\"([^\"]*)\" hreflang=\"([^\"]*)\" rel=\"alternate\">" h)] [lang href])]
          (is (= [["en" (url-of "en")] ["zh-Hant" (url-of "zh-Hant")] ["zh-Hans" (url-of "zh-Hans")]
                  ["pt-BR" (url-of "pt-BR")] ["pt" (url-of "pt-BR")] ["es-ES" (url-of "es-ES")] ["es" (url-of "es-ES")]
                  ["x-default" (url-of "en")]]
                 alts))
          (doseq [[_ href] alts]
            (is ((:files built) (str (subs href (count base)) "index.html")) href)))))))

(deftest images-are-data-uris-with-alt-and-size
  (doseq [l langs :let [h (html l)]]
    (testing l
      (let [imgs (re-seq #"<img [^>]*>" h)]
        (is (seq imgs))
        (doseq [img imgs]
          (is (re-find #"\ssrc=\"data:image/(?:svg\+xml|webp|png);base64," img) img)
          (is (re-find #"\swidth=\"\d+\"" img))
          (is (re-find #"\sheight=\"\d+\"" img))))
      (is (every? #(str/starts-with? % "data:") (map second (re-seq #"\ssrc=\"([^\"]*)\"" h))))
      (is (re-find (re-pattern (str "<img alt=\"" (Pattern/quote (esc (:icon-alt (words l))))
                                    "\" class=\"mark\"[^>]*src=\"" (Pattern/quote (sp/data-uri svg)) "\""))
                   h))
      (testing "favicon matches portal.clj's app-icon data:image/svg+xml regex"
        (let [link (re-find #"<link\b[^>]*\brel=\"icon\"[^>]*>" h)]
          (is (some-> link (str/includes? (str "href=\"" (sp/data-uri svg) "\""))))
          (is (some-> link (str/includes? "type=\"image/svg+xml\"")))
          (is (= (sp/data-uri svg)
                 (some->> link (re-find #"\bhref=\"(data:image/svg\+xml;base64,[A-Za-z0-9+/]+={0,2})\"") second))))))))

(deftest nothing-is-loaded-from-elsewhere
  (doseq [l langs :let [h (html l) s (style-of h)]]
    (testing l
      (is (not (re-find #"<link [^>]*rel=\"stylesheet\"" h)))
      (is (= #{"canonical" "icon" "alternate"} (set (map second (re-seq #"<link [^>]*rel=\"([^\"]+)\"" h)))))
      (is (not (str/includes? (str s) "@import")))
      (is (not (re-find #"(?i)url\(\s*['\"]?(?!data:|#|(?:\.\./)?fonts/[a-z0-9-]+\.woff2\))" (str s))))
      (doseq [tag ["iframe" "embed" "object" "video" "audio" "source" "form" "base" "frame" "portal"]]
        (is (not (re-find (re-pattern (str "(?i)<" tag "\\b")) h)) tag))
      (let [pages (set (map url-of langs))
            refs  (for [[_ tag attrs] (re-seq #"<([a-z][a-z0-9]*)\b([^>]*)>" h)
                        [_ attr v] (re-seq #"\s([a-z-]+)=\"([^\"]*)\"" attrs)
                        :when (re-find #"(?i)^\s*(?:[a-z][a-z0-9+.-]*:|//)" v)
                        :when (not (str/starts-with? v "data:"))]
                    [tag attr v])]
        (is (seq refs))
        (is (every? (fn [[tag attr v]]
                      (or (and (= ["a" "href"] [tag attr]) (re-matches #"(?:https://|mailto:)\S+" v))
                          (and (= ["link" "href"] [tag attr]) (pages v))))
                    refs)))
      (is (every? #(re-matches #"https://\S+|mailto:\S+|#[a-z-]+|\./|\.\./|(?:\.\./)?[A-Za-z]{2}-[A-Za-z]{2,4}/" %)
                  (hrefs-of h))))))

;; ---------------------------------------------------------------------------
;; The icon

(deftest the-icon-is-a-plain-drawing
  (is (nil? (sp/icon-problem svg)))
  (is (str/starts-with? svg "<!-- SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later -->\n"))
  (is (str/includes? svg "viewBox=\"0 0 48 48\""))
  (is (str/includes? svg "width=\"48\" height=\"48\""))
  (testing "every gradient ID is prefixed with cv-"
    (let [ids (map second (re-seq #"\bid=\"([^\"]+)\"" svg))]
      (is (seq ids))
      (is (every? #(str/starts-with? % "cv-") ids) (pr-str ids))))
  (testing "unsafe or disallowed SVG constructs are rejected"
    (doseq [[what s] {"a script"        "<svg><script>alert(1)</script></svg>"
                      "a handler"       "<svg onload=\"alert(1)\"></svg>"
                      "inline style"    "<svg style=\"fill:red\"></svg>"
                      "a filter"        "<svg><filter id=\"cv-f\"/></svg>"
                      "a text node"     "<svg><text>hi</text></svg>"
                      "a link out"      "<svg><use href=\"https://elsewhere.example/a.svg#x\"/></svg>"
                      "an image"        "<svg><image href=\"#x\"/></svg>"
                      "foreign content" "<svg><foreignObject/></svg>"
                      "a url() outside" "<svg><rect fill=\"url(https://elsewhere.example/p)\"/></svg>"
                      "not an SVG"      "<html></html>"}]
      (is (some? (sp/icon-problem s)) what)))
  (testing "internal gradient references are allowed"
    (is (nil? (sp/icon-problem "<svg><defs><linearGradient id=\"cv-g\"/></defs><rect fill=\"url(#cv-g)\"/><use href=\"#cv-g\"/></svg>")))))

;; ---------------------------------------------------------------------------
;; Theme and language switchers

(defn- attrs [s] (into {} (for [[_ k v] (re-seq #"([a-z-]+)=\"([^\"]*)\"" s)] [k v])))

(deftest the-theme-switcher-takes-no-script
  (doseq [l langs :let [h (html l) {:keys [theme]} (words l)]]
    (testing l
      (let [radios (re-seq #"<input [^>]*name=\"theme\"[^>]*>" h)
            id     #(second (re-find #"id=\"([^\"]+)\"" %))]
        (is (= ["theme-system" "theme-light" "theme-dark"] (map id radios)))
        (is (every? #(str/includes? % "type=\"radio\"") radios))
        (is (= ["theme-system"] (keep #(when (re-find #"\schecked\b" %) (id %)) radios)))
        (is (str/includes? h (str "<fieldset class=\"theme\"><legend>" (esc (:legend theme)) "</legend>")))
        (doseq [k [:system :light :dark] :let [[label title] (theme k)]]
          (is (re-find (re-pattern (str "<label for=\"theme-" (name k) "\" title=\"" (Pattern/quote (esc title))
                                        "\"><svg[^>]*>.*?</svg>" (Pattern/quote (esc label)) "</label>"))
                       h)
              (str k))))))
  (is (str/includes? style "@media (prefers-color-scheme:dark){:root:not(:has(#theme-light:checked)){color-scheme:dark;--bg:#0D1117"))
  (is (str/includes? style ":root:has(#theme-dark:checked){color-scheme:dark;--bg:#0D1117"))
  (is (str/includes? style ":root:has(#theme-light:checked){color-scheme:light}"))
  (is (str/includes? style ":root{color-scheme:light dark;--bg:#F4F6F9"))
  (is (str/includes? style "@supports not selector(:has(*)){.theme{display:none}}")))

(deftest the-language-switcher
  (doseq [l langs :let [h (html l) nav (switcher h) {:keys [lang-name lang-label langs-label]} (words l)]]
    (testing l
      (is (some? nav))
      (is (= 1 (count (re-seq #"<details[^>]*class=\"langs\"" h))))
      (is (= (esc langs-label) (second (re-find #"aria-label=\"([^\"]*)\"" (str nav)))))
      (is (not (contains? (attrs (second (re-find #"<details([^>]*)>" (str nav)))) "open")))
      (let [summary (second (re-find #"(?s)<summary>(.*?)</summary>" (str nav)))]
        (is (str/includes? (str summary) (str "<span class=\"vh\">" (esc lang-label) " </span>")))
        (is (str/includes? (str summary) (str "<span>" (esc lang-name) "</span>")))
        (is (= 2 (count (re-seq #"<svg[^>]*>" (str summary))))))
      (let [links (for [[_ a inner] (re-seq #"(?s)<a ([^>]*)>(.*?)</a>" (str nav))]
                    (assoc (attrs a)
                           :text (unescape (str/replace inner #"<[^>]+>" ""))
                           :own-lang (second (re-find #"^<span lang=\"([^\"]+)\">" inner))))
            order (cons l (remove #{l} langs))
            mine  (words l)]
        (is (= order (map #(get % "hreflang") links)))
        (is (= order (map :own-lang links)))
        (is (= (for [t order]
                 (str (:lang-name (words t))
                      (when-not (= t l)
                        (str/replace (:lang-gloss mine) "{{name}}" (get-in mine [:lang-names t])))))
               (map :text links)))
        (is (= [l] (keep #(when (= "page" (get % "aria-current")) (get % "hreflang")) links)))
        (is (re-find #"(?s)<ul><li class=\"current\"><a aria-current=\"page\"" (str nav)))
        (doseq [{target "hreflang" href "href"} links]
          (let [resolved (str (.resolve (URI. (url-of l)) (str href)))]
            (is (= (url-of target) resolved) (str href))
            (is ((:files built) (str (subs resolved (count base)) "index.html")))))))))

(deftest layout-and-short-code-rules
  (is (str/includes? style "@media (min-width:30rem){h1{white-space:nowrap}}"))
  (doseq [l langs] (is (str/includes? (html l) "<h1>cloview</h1>") l))
  (is (str/includes? style ".nw{white-space:nowrap}"))
  (doseq [l langs
          [_ a code] (re-seq #"<code( class=\"nw\")?>([^<]*)</code>" (str/replace (html l) #"(?s)<pre>.*?</pre>" ""))
          :let [n (count (unescape code))]]
    (if (<= n sp/short-code)
      (is a (str l ": " code))
      (is (nil? a) (str l ": " code)))))

;; ---------------------------------------------------------------------------
;; Fonts & glyph lists

(def ^:private plan (edn/read-string (slurp-utf8 "support/fonts.edn")))

(deftest the-font-plan
  (is (= #{:wenkai} (set (keys (:fonts plan)))))
  (let [{:keys [family repo tag faces licence]} (get-in plan [:fonts :wenkai])]
    (is (= "LXGW WenKai" family))
    (is (= "https://github.com/lxgw/LxgwWenKai" repo))
    (is (= "v1.530" tag))
    (is (= #{400 500} (set (keys faces))))
    (doseq [[w {:keys [url sha256]}] faces]
      (is (str/starts-with? url (str repo "/releases/download/" tag "/")) (str w))
      (is (re-matches #"[0-9a-f]{64}" sha256) (str w)))
    (is (= (str "https://raw.githubusercontent.com/lxgw/LxgwWenKai/" tag "/OFL.txt") (:url licence)))
    (is (re-matches #"[0-9a-f]{64}" (:sha256 licence)))
    (is (= "OFL-LXGW-WenKai.txt" (:as licence))))
  (is (= wenkai-langs (set (:pages plan))))
  (is (= #{"wenkai-latin-400" "wenkai-latin-500" "wenkai-sc-400" "wenkai-sc-500"
           "wenkai-hant-400" "wenkai-hant-500" "wenkai-names-500"}
         (set (keys (:subsets plan)))))
  (doseq [[id {:keys [font weight cap]}] (:subsets plan)]
    (is (get-in plan [:fonts font :faces weight]) id)
    (is (pos-int? cap) id))
  (is (= plan (sp/font-plan)))
  (let [lines (sp/font-plan-lines)
        by    (group-by first (map #(str/split % #" ") lines))]
    (is (= 2 (count (by "font"))))
    (is (= ["OFL-LXGW-WenKai.txt"] (map #(nth % 4) (by "licence"))))
    (is (= (set (keys (:subsets plan))) (set (map second (by "subset")))))))

(def ^:private void-tags #{"meta" "link" "img" "input" "br" "hr" "source"})

(defn- text-runs [h]
  (let [body (-> (subs h (str/index-of h "<body>"))
                 (str/replace #"(?s)<svg.*?</svg>" ""))
        root {:tag "html" :class #{} :lang (second (re-find #"<html lang=\"([^\"]+)\"" h))}]
    (loop [[[tok close tag as text] & more] (re-seq #"<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>|([^<]+)" body)
           stack [root]
           out   []]
      (cond
        (nil? tok) out
        text (let [in?    (fn [pred] (some pred stack))
                   tags   (set (map :tag stack))
                   has    (fn [t cls] (in? #(and (= t (:tag %)) ((:class %) cls))))
                   medium (boolean (or (tags "strong")
                                       (in? #(some (:class %) ["chip" "button" "eyebrow"]))
                                       (and (tags "label") (has "fieldset" "theme"))
                                       (and (tags "summary") (has "details" "langs"))
                                       (and (tags "a") (or (has "details" "langs") (has "nav" "jump")))))]
               (recur more stack
                      (if (some tags ["h1" "h2" "h3" "code" "pre"])
                        out
                        (let [t (unescape text)
                              t (if (in? #(some (:class %) ["chip"])) (str t (str/upper-case t)) t)]
                          (conj out [(some :lang (rseq stack)) medium t])))))
        (seq close) (recur more (pop stack) out)
        (void-tags tag) (recur more stack out)
        :else (let [a (attrs as)]
                (recur more (conj stack {:tag tag :class (set (str/split (get a "class" "") #" ")) :lang (get a "lang")}) out))))))

(defn- subset-of [page lang medium? cp]
  (let [w (if medium? 500 400)]
    (cond (not (wenkai-langs page))                           nil
          (re-find #"^(?:pt|es)(?:-|$)" lang)                 nil
          (and (= cp 0x2026) (not (str/starts-with? lang "zh"))) nil
          (and (= cp 0x2026) (= page "en"))                   nil
          (and (< cp 0x2E80) (not= cp 0x2026))                (str "wenkai-latin-" w)
          (= page "zh-Hans")                                  (str "wenkai-sc-" w)
          (= page "zh-Hant")                                  (str "wenkai-hant-" w)
          :else                                               (str "wenkai-names-" w))))

(defn- cps [s] (set (.toArray (.codePoints ^String s))))
(def ^:private ascii (set (range 0x20 0x7F)))

(defn- used-subsets [l]
  (apply merge-with into {}
         (for [[lang medium? text] (text-runs (html l))
               cp (cps text) :when (>= cp 0x20)
               :let [id (subset-of l lang medium? cp)] :when id]
           {id #{cp}})))

(deftest the-character-lists-and-font-faces
  (let [lists (update-vals (:glyphs built) cps)]
    (is (= (set (keys (:subsets plan))) (set (keys lists))))
    (is (not-any? #(str/includes? % "glyphs") (:files built)))
    (doseq [l wenkai-langs
            [lang medium? text] (text-runs (html l))
            cp (cps text)
            :when (>= cp 0x20)
            :let [id (subset-of l lang medium? cp)]
            :when id]
      (is (contains? (get lists id) cp) (str l " U+" (format "%04X" cp) " in " id)))
    (is (= (cps "简体中文繁體中文") (lists "wenkai-names-500"))
        "English dropdown's 繁體中文 and 简体中文 live in wenkai-names-500")
    (doseq [l system-langs :let [h (html l) s (style-of h)]]
      (is (empty? (used-subsets l)) l)
      (is (not (str/includes? s "@font-face")) l)
      (is (not (re-find #"(?i)\.woff2|fonts/" h)) l)
      (is (not (re-find #"WenKai" s)) l))))

;; ---------------------------------------------------------------------------
;; Contrast: WCAG AA in both themes

(defn- token-pairs [t]
  (let [chip-on (fn [ground] (color-over (t "--chip") (t ground)))
        grounds ["--bg" "--surface" "--surface-2"]]
    (concat
     (for [fg ["--text" "--heading" "--muted" "--link"] g grounds]
       [(str fg " on " g) (t fg) (t g) 4.5])
     (for [g ["--surface" "--bg"]]
       [(str "--chip-ink on --chip on " g) (t "--chip-ink") (chip-on g) 4.5])
     [["--surface on --chip-ink (hovered button)" (t "--surface") (t "--chip-ink") 4.5]]
     (for [fg ["--focus" "--control"] g grounds]
       [(str fg " on " g) (t fg) (t g) 3.0])
     (for [fg ["--focus" "--control"]]
       [(str fg " on --chip on --surface") (t fg) (chip-on "--surface") 3.0]))))

(deftest every-colour-pair-is-wcag-aa
  (doseq [[theme tokens] {"light" sp/light "dark" sp/dark}
          [what fg bg minimum] (token-pairs tokens)]
    (let [c (contrast-ratio fg bg)]
      (is (>= c minimum) (format "%s: %s is %.2f:1, under %.1f:1" theme what c minimum))))
  (doseq [[k v] sp/light]
    (is (re-find (re-pattern (str ":root\\{[^}]*" k ":" (Pattern/quote v) "[;}]")) style) k))
  (doseq [[k v] sp/dark]
    (is (str/includes? style (str k ":" v)) k))
  (is (< (contrast-ratio "#0E87A8" "#FFFFFF") 4.5))
  (is (< (luminance (sp/light "--link")) (luminance "#0E87A8") (luminance (sp/dark "--link")))))

;; ---------------------------------------------------------------------------
;; Structure & standing copyright rule

(deftest the-sections-and-footer-copyright
  (doseq [l langs :let [h (html l) page (words l)]]
    (testing l
      (is (= sections (map second (re-seq #"<section aria-labelledby=\"[^\"]+\" id=\"([^\"]+)\">" h))))
      (is (= sections (map :id (:sections page))))
      (doseq [{:keys [id title]} (:sections page)]
        (is (str/includes? h (str "<section aria-labelledby=\"" id "-title\" id=\"" id "\"><h2 id=\"" id "-title\"><a class=\"anchor\" href=\"#" id "\">" (esc title) "</a></h2>"))
            id))
      (let [{:keys [href label]} (:docs page)]
        (is (= "https://cloyez.github.io/_sites/cloview-core/" href))
        (is (re-find (re-pattern (str "<a class=\"button hero-docs\" href=\"" (Pattern/quote href) "\"><svg[^>]*>.*?</svg>" (Pattern/quote (esc label)) "<span aria-hidden=\"true\">→</span></a>"))
                     h)))
      (let [levels (map #(parse-long (second %)) (re-seq #"<h([1-6])\b" h))]
        (is (= 1 (count (filter #{1} levels))))
        (is (= 1 (first levels)))
        (is (every? (fn [[a b]] (<= b (inc a))) (partition 2 1 levels)))
        (is (every? #(<= % 3) levels)))))
  (is (= "EchoJustus (Jiapeng Ji)" sp/copyright-holder))
  (doseq [l langs
          :let [h      (html l)
                footer (str (second (re-find #"(?s)<footer>(.*)</footer>" h)))
                vis    (str/replace footer #"<[^>]*>" "")
                fname  ({"en" "LXGW WenKai" "zh-Hans" "霞鹜文楷" "zh-Hant" "霞鶩文楷"} l)]]
    (testing l
      (is (= "© 2026 EchoJustus (Jiapeng Ji). cloview."
             (some-> (re-find #"^<p>(.*?)</p>" footer) second (str/replace #"<[^>]*>" ""))))
      (is (str/starts-with? footer "<p>© 2026 <span class=\"nw\">EchoJustus (Jiapeng Ji)</span>. <span class=\"nw\">cloview</span>.</p>"))
      (is (= 1 (count (re-seq #"©" h))))
      (is (every? #{" (Jiapeng Ji)"} (map second (re-seq #"EchoJustus(.{0,13})" vis))))
      (is (str/includes? footer "EPL-2.0 OR GPL-2.0-or-later"))
      (if fname
        (do (is (str/includes? footer (str "<a href=\"https://github.com/lxgw/LxgwWenKai\">" fname "</a>")))
            (is (str/includes? footer "SIL Open Font License 1.1")))
        (is (not (re-find #"lxgw|WenKai|Open Font License" footer))))))
  (doseq [l langs]
    (is (not (re-find #"©|Jiapeng" (slurp-utf8 (str "support/i18n/" l ".edn")))) l))
  (is (str/includes? (slurp-utf8 "support/README.md") "`© 2026 EchoJustus (Jiapeng Ji). cloview.`")))

(deftest main-prose-fills-the-page-width
  ;; Standing rule in cloyez/_sites CLAUDE.md: .page (62rem) is the sole width
  ;; bound inside <main>; direct section prose must never be capped flush-left
  ;; narrower than .cards, pre, and footer.
  (doseq [l langs :let [s (style-of (html l))]]
    (testing l
      (is (re-find #"(?:^|[}\n])main\{[^}]*grid-template-columns:minmax\(0,1fr\)" s))
      (is (re-find #"(?:^|[}\n])section\{[^}]*min-width:0" s))
      (is (not (re-find #"(?:^|[}\n])[^{}]*section>(?:p|ul|ol|h3)[^{}]*\{[^}]*max-width:" s))
          "no narrower max-width cap on direct <main> <section> prose blocks"))))

;; ---------------------------------------------------------------------------
;; Cross-language parity, English-only notes, language varieties & escaping

(deftest every-language-has-englishs-shape-and-is-translated
  (is (empty? (sp/parity-problems words)) (pr-str (sp/parity-problems words)))
  (doseq [l translations :let [page (words l)]]
    (testing l
      (is (= (url-of l) (:url page)))
      (let [strings (atom [])]
        (walk/postwalk #(do (when (string? %) (swap! strings conj %)) %) page)
        (is (seq @strings))
        (is (every? seq @strings)))
      (let [content (fn [h] (str/replace h (or (switcher h) "") ""))
            font    #(if (wenkai-langs l) % (remove #{"https://github.com/lxgw/LxgwWenKai"} %))]
        (is (= (frequencies (font (hrefs-of (content (html "en")))))
               (frequencies (hrefs-of (content (html l))))))
        (is (= (re-seq #"(?s)<pre>.*?</pre>" (html "en"))
               (re-seq #"(?s)<pre>.*?</pre>" (html l)))))
      (doseq [k [:title :description :lead :subtitle :icon-alt :jump-label :langs-label :lang-label :lang-name]]
        (is (not= (en k) (page k)) (str k)))
      (doseq [[{a :title} {b :title}] (map vector (:sections en) (:sections page))]
        (is (not= a b) a))))
  (testing "parity-problems catches drift"
    (doseq [[what f] {"a link target" #(assoc-in % ["pt-BR" :sections 2 :blocks 0 2 1] "https://babashka.org/other")
                      "a command"     #(assoc-in % ["zh-Hans" :sections 2 :blocks 1 1] "bb build")
                      "a section"     #(update-in % ["es-ES" :sections] pop)
                      "a key"         #(update % "zh-Hant" dissoc :jump-label)}]
      (is (seq (sp/parity-problems (f words))) what))))

(deftest english-only-links-carry-hreflang-and-note
  (doseq [l translations :let [h (html l) note (:en-note (words l))]]
    (testing l
      (let [links (for [[_ a] (re-seq #"<a ([^>]*)>" h)] (attrs a))
            ours  (filter #(sp/english-only (get % "href")) links)]
        (is (= (count sp/english-only) (count (distinct (map #(get % "href") ours)))))
        (is (every? #(= "en" (get % "hreflang")) ours)))
      (doseq [href sp/english-only]
        (is (re-find (re-pattern (str "href=\"" (Pattern/quote href) "\" hreflang=\"en\">[^<]*</a><span class=\"en-note\">"
                                      (Pattern/quote (esc note)) "</span>"))
                     h)
            href))))
  (is (not (str/includes? (html "en") "class=\"en-note\""))))

(deftest language-varieties-and-hygiene
  (let [hant (slurp-utf8 "support/i18n/zh-Hant.edn")
        hans (slurp-utf8 "support/i18n/zh-Hans.edn")
        pt   (str/lower-case (body-text (html "pt-BR")))
        es   (str/lower-case (body-text (html "es-ES")))]
    (testing "zh-Hant: Taiwan usage and full-width punctuation"
      (doseq [w ["软件" "軟件" "程序代碼" "網絡" "内存" "剪贴板" "標識"]]
        (is (not (str/includes? hant w)) w))
      (doseq [w ["軟體" "程式碼" "資料夾" "網路" "連結" "預設" "設定" "原始碼" "授權" "資訊" "商標"]]
        (is (str/includes? hant w) w))
      (is (not (re-find #"[\u4e00-\u9fff][,.:;!?]|[,.:;!?][\u4e00-\u9fff]" hant))))
    (testing "zh-Hans: Simplified usage and full-width punctuation"
      (doseq [c ["軟" "體" "網" "連" "結" "設" "預" "資" "訊" "碼" "標識"]]
        (is (not (str/includes? hans c)) c))
      (is (str/includes? hans "商标"))
      (is (not (re-find #"[\u4e00-\u9fff][,.:;!?]|[,.:;!?][\u4e00-\u9fff]" hans))))
    (testing "pt-BR: Brazilian Portuguese"
      (doseq [w ["você" "arquivo" "baixa" "aplicativo"]] (is (str/includes? pt w) w))
      (doseq [w [#"ficheiro" #"ecrã" #"utilizador" #"\bpartilh" #"\bequipa" #"contacto" #"está a "]]
        (is (not (re-find w pt)) (str w)))
      (is (not (re-find #"(?i)fonte|tipograf" (body-text (str (section-html (html "pt-BR") "privacy")))))))
    (testing "es-ES: Spain Spanish (tú)"
      (doseq [w ["ordenador" "archivo" "carpeta" "enlace" "descarga" "correo electrónico" "necesitas"]]
        (is (str/includes? es w) w))
      (doseq [w ["computadora" "usted" "vosotros" "descargue"]]
        (is (not (str/includes? es w)) w))
      (is (not (re-find #"(?i)fuente|tipograf" (body-text (str (section-html (html "es-ES") "privacy"))))))))
  (testing "short pill labels, distinct button actions, help links, and single email address"
    (doseq [l langs
            {:keys [blocks]} (:sections (words l))
            [tag & cards] blocks :when (= tag :cards)
            {:keys [chip title action href]} cards]
      (is (<= (count chip) 24) (str l ": " chip))
      (when action
        (is (<= (count action) 21) (str l ": " action))
        (is (not= (str/lower-case title) (str/lower-case action)))
        (when (str/includes? href "/discussions")
          (is (re-find #"GitHub|Discussions" action) (str l ": " action)))))
    (doseq [l langs :let [hrefs (set (hrefs-of (html l)))]]
      (is (hrefs "https://github.com/EchoJustus/cloview-core/issues"))
      (is (hrefs "https://github.com/EchoJustus/cloview-core/pulls"))
      (is (hrefs "https://github.com/Cloyez/cloview-core/discussions/new?category=q-a"))
      (is (hrefs "https://github.com/Cloyez/cloview-core/discussions/new?category=ideas"))
      (is (hrefs "mailto:EchoJustus.Studio@outlook.com?subject=cloview"))))
  (testing "zero emoji across all support files and workflow"
    (doseq [f (concat ["support/cloview.svg" "support/fonts.edn" "support/fonts.sh"
                       "support/support_page.clj" "support/README.md"
                       "support/test/cloview/support_page_test.clj"
                       ".github/workflows/support-page.yml"]
                      (for [l langs] (str "support/i18n/" l ".edn")))
            :let [s   (slurp-utf8 f)
                  bad (filter #(or (<= 0x2600 % 0x27BF) (>= % 0x1F000)) (.toArray (.codePoints s)))]]
      (is (empty? bad) (str f ": emoji codepoints " (pr-str bad))))))

(deftest words-are-text-never-markup
  (doseq [l langs]
    (is (empty? (sp/check-page (words l) l)) l))
  (let [hostile (-> en
                    (assoc :lead "<script>alert(1)</script> & more")
                    (assoc-in [:sections 0 :blocks 0] [:p "<b>bold</b>" [:a "https://example.com/\"onmouseover=\"x" "a <i>link</i>"]]))
        out     (sp/page-html (assoc words "en" hostile) "en" svg)]
    (is (str/includes? out "&lt;script&gt;alert(1)&lt;/script&gt; &amp; more"))
    (is (str/includes? out "&lt;b&gt;bold&lt;/b&gt;"))
    (is (str/includes? out "a &lt;i&gt;link&lt;/i&gt;"))
    (is (not (str/includes? (str/lower-case out) "<script")))
    (is (not (re-find #"\sonmouseover=" out))))
  (doseq [[problem f l] [["unknown piece :b"              #(assoc-in % [:sections 0 :blocks 0] [:p [:b "x"]]) "en"]
                         ["unknown piece :script"         #(assoc-in % [:sections 0 :blocks 0] [:p [:script "x"]]) "en"]
                         ["unknown block :div"            #(assoc-in % [:sections 0 :blocks 0] [:div "x"]) "en"]
                         ["https:// or mailto:"           #(assoc-in % [:sections 0 :blocks 0] [:p [:a "javascript:alert(1)" "x"]]) "en"]
                         [":url must be"                  #(assoc % :url "http://cloyez.github.io/_sites/cloview/") "en"]
                         [":docs must be"                 #(assoc % :docs {:href "http://cloyez.github.io/_sites/cloview-core/" :label "Manual"}) "en"]
                         [":en-note must be text"         #(dissoc % :en-note) "pt-BR"]
                         [":lang-gloss must hold {{name}}" #(assoc % :lang-gloss " (name)") "en"]
                         [":footer :font"                 #(update % :footer dissoc :font) "en"]
                         [":footer :font"                 #(assoc-in % [:footer :font] (get-in en [:footer :font])) "pt-BR"]]]
    (let [problems (sp/check-page (f (words l)) l)]
      (is (some #(str/includes? % problem) problems) problem))))

;; ---------------------------------------------------------------------------
;; Budget, SPDX headers, MIT attributions & fonts.sh LF line endings

(deftest every-page-keeps-its-budget
  (let [sizes  (into {} (for [l langs] [l (alength (.getBytes ^String (html l) StandardCharsets/UTF_8))]))
        fmt    #(String/format Locale/ROOT "%,d" (object-array [%]))
        total  (reduce + (vals sizes))
        readme (slurp-utf8 "support/README.md")]
    (is (= 65536 sp/budget))
    (doseq [l langs]
      (is (< 10000 (sizes l) sp/budget) (str l ": " (sizes l)))
      (is (str/includes? readme (str "| `cloview/" (path-of l) "` | " (fmt (sizes l)) " bytes |"))
          (str "support/README.md documents " l " byte size " (fmt (sizes l)))))
    (is (= (sort (map :bytes (:result built))) (sort (vals sizes))))
    (is (str/includes? readme (str "**" (fmt total) " bytes** in all")))))

(deftest licences-and-lf-script-hygiene
  (doseq [f (concat ["support/support_page.clj" "support/test/cloview/support_page_test.clj" "support/fonts.edn"]
                    (for [l langs] (str "support/i18n/" l ".edn")))]
    (is (str/starts-with? (slurp-lf f) ";; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later\n") f))
  (is (str/starts-with? (slurp-lf "support/cloview.svg") "<!-- SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later -->\n"))
  (is (str/starts-with? (slurp-lf "support/fonts.sh") "#!/usr/bin/env bash\n# SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later\n"))
  (is (str/starts-with? (slurp-lf ".github/workflows/support-page.yml") "# SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later\n"))
  (testing "MIT notice crediting EchoJustus/clogem-support in adapted files"
    (doseq [[f c] [["support/support_page.clj" ";;"]
                   ["support/test/cloview/support_page_test.clj" ";;"]
                   [".github/workflows/support-page.yml" "#"]]
            :let [src (slurp-lf f)]]
      (is (str/includes? src (str c "   Copyright 2026 EchoJustus\n")) f)
      (is (str/includes? src "Permission is hereby granted, free of charge") f)
      (is (str/includes? src "The above copyright notice and this permission notice shall be included") f)
      (is (str/includes? src "OTHER DEALINGS IN THE SOFTWARE.") f)))
  (testing "support/fonts.sh uses strict LF (\\n) line endings with zero CR bytes and pinned tools"
    (let [raw-bytes (Files/readAllBytes (.toPath (io/file "support/fonts.sh")))
          sh        (String. raw-bytes StandardCharsets/UTF_8)]
      (is (not-any? #(= 13 %) raw-bytes) "support/fonts.sh must contain zero \\r (CR) bytes")
      (is (re-find #"(?m)^set -euo pipefail$" sh))
      (is (str/includes? sh "support-fonts)"))
      (is (str/includes? sh "curl --fail --location --proto '=https'"))
      (is (str/includes? sh "sha256sum -c"))
      (is (str/includes? sh "--require-hashes --no-deps"))
      (is (re-find #"fonttools==\d+\.\d+\.\d+ \\\n(?:\s+--hash=sha256:[0-9a-f]{64}(?: \\)?\n)+" sh))
      (is (re-find #"brotli==\d+\.\d+\.\d+ \\\n(?:\s+--hash=sha256:[0-9a-f]{64}(?: \\)?\n)+" sh))
      (is (str/includes? sh "--flavor=woff2"))
      (is (re-find #"getBestCmap\(\)" sh)))))

;; ---------------------------------------------------------------------------
;; Workflow invariants & live local bare gh-pages git stand-in publishing test

(def ^:private workflow-file ".github/workflows/support-page.yml")

(defn- extract-yaml-block
  "Extracts an indented literal block (`key: |`) starting after `marker-regex`."
  [text marker-regex]
  (when-let [m (re-find marker-regex text)]
    (let [s     (if (vector? m) (first m) m)
          idx   (+ (str/index-of text s) (count s))
          lines (str/split-lines (subs text idx))
          first-non-empty (first (remove str/blank? lines))
          indent (count (re-find #"^\s*" (or first-non-empty "")))]
      (->> lines
           (take-while #(or (str/blank? %) (>= (count (re-find #"^\s*" %)) indent)))
           (map #(if (str/blank? %) "" (subs % indent)))
           (str/join "\n")))))

(deftest the-workflow-invariants
  (let [text       (slurp-lf workflow-file)
        build-part (subs text (str/index-of text "  build:") (str/index-of text "  publish:"))
        pub-part   (subs text (str/index-of text "  publish:"))
        live-part  (subs pub-part (str/index-of pub-part "- name: Wait for the live page"))
        pub-step   (subs pub-part 0 (str/index-of pub-part "- name: Wait for the live page"))
        pub-run    (extract-yaml-block pub-step #"id: publish[\s\S]*?run: \|\n")
        live-run   (extract-yaml-block live-part #"run: \|\n")
        known      (extract-yaml-block pub-step #"KNOWN_HOSTS: \|\n")]
    (testing "triggers on push to main and workflow_dispatch only; never pull_request"
      (is (not (re-find #"pull_request" text)))
      (is (re-find #"(?m)^on:\n  push:\n    branches: \[main\]\n    paths:\n      - support/\*\*\n      - \.github/workflows/support-page\.yml\n      - bb\.edn\n  workflow_dispatch:" text))
      (is (re-find #"(?m)^permissions:\n  contents: read$" text))
      (is (= 1 (count (re-seq #"(?m)^\s*permissions:" text))))
      (is (re-find #"(?m)^concurrency:\n  group: support-page\n  cancel-in-progress: false$" text)))
    (testing "every action is pinned by 40-char commit SHA"
      (is (= #{"actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1"
               "DeLaGuardo/setup-clojure@6d46099eae24853c33c0482f2bb54edf4f1a4c74"
               "actions/cache@55cc8345863c7cc4c66a329aec7e433d2d1c52a9"
               "actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9"
               "actions/download-artifact@9000827ccba6bdab643e8b6fd33ac0654aef8333"}
             (set (map second (re-seq #"uses:\s*(\S+)" text))))))
    (testing "build job holds no secret, persists no credentials, caches fonts, and uploads dist-support/cloview/"
      (is (not (str/includes? build-part "secrets.")))
      (is (str/includes? build-part "persist-credentials: false"))
      (is (str/includes? build-part "run: bb test:support-page"))
      (is (str/includes? build-part "run: bb support-page"))
      (is (str/includes? build-part "path: ~/.cache/cloview/fonts"))
      (is (str/includes? build-part "hashFiles('support/fonts.edn')"))
      (is (str/includes? build-part "run: bash support/fonts.sh"))
      (is (str/includes? build-part "path: dist-support/cloview/")))
    (testing "publish job runs zero third-party code, checks fonts, stages cloview/ alone, and never force-pushes"
      (is (str/includes? pub-part "needs: build"))
      (is (str/includes? pub-part "URL: https://cloyez.github.io/_sites/cloview/"))
      (doseq [x [#"\bpip3?\b" #"pyftsubset" #"(?m)^\s*(?:run:\s*)?(?:bash\s+|\./)?support/fonts\.sh" #"lxgw" #"python" #"actions/checkout" #"setup-clojure" #"\bbb "]]
        (is (not (re-find x (str/replace pub-part #"#.+" ""))) (str x)))
      (is (re-find #"ls dist-support/cloview/fonts/\*\.woff2[^\n]*\|\|\s*\{[^\n]*::error::[^\n]*exit 1" pub-run))
      (is (str/includes? pub-run "git -C pages add -- cloview"))
      (is (str/includes? pub-run "grep -v '^cloview/'"))
      (is (not (re-find #"add\s+(?:[^\n]*\s)?(?:--all|-A|\.)(?:\s|$)" pub-run)))
      (is (not (re-find #"git[^\n]*(?:--force|\s-f\b|\s\+[A-Za-z]|:\+|push[^\n]*\+)" pub-run)))
      (is (str/includes? pub-run "for attempt in 1 2 3"))
      (is (str/includes? pub-run "Publish cloview's support page"))
      (is (= ["${{ secrets.CLOGEM_SUPPORT_DEPLOY_KEY }}"] (re-seq #"\$\{\{\s*secrets\.[^}]*\}\}" text)))
      (is (not (re-find #"set -x|xtrace|ssh-keyscan" text)))
      (doseq [o ["chmod 600" "-o IdentitiesOnly=yes" "-o StrictHostKeyChecking=yes" "-o UserKnownHostsFile="]]
        (is (str/includes? pub-run o) o)))
    (testing "GitHub SSH KNOWN_HOSTS fingerprints match published docs"
      (let [lines (str/split-lines (str/trim known))
            fp    (fn [l]
                    (let [k (.decode (Base64/getDecoder) ^String (nth (str/split l #" ") 2))]
                      (str/replace (str "SHA256:" (.encodeToString (Base64/getEncoder)
                                                                   (.digest (MessageDigest/getInstance "SHA-256") k)))
                                   #"=+$" "")))]
        (is (= {"ssh-ed25519"         "SHA256:+DiY3wvvV6TuJJhbpZisF/zLDA0zPMSvHdkr4UvCOqU"
                "ecdsa-sha2-nistp256" "SHA256:p2QAMXNIC1TJYWeIOttrVc98/R1BUFWu3/LiyKgUfQM"
                "ssh-rsa"             "SHA256:uNiVztksCsDhcc0u9e8BujQXVUpKZIDTMczCvj3tD2s"}
               (into {} (for [l lines] [(second (str/split l #" ")) (fp l)]))))
        (is (every? #(str/starts-with? % "github.com ") lines))))
    (testing "live-page polling waits up to 10 minutes and only ever warns"
      (is (str/includes? live-part "if: steps.publish.outputs.published == 'true'"))
      (is (str/includes? live-part "timeout-minutes: 12"))
      (is (str/includes? live-part "continue-on-error: true"))
      (is (str/includes? live-run "cmp -s live.html dist-support/cloview/index.html"))
      (is (not (re-find #"exit [1-9]|::error" live-run)))
      (is (str/includes? live-run "::warning::")))))

(defn- windows? []
  (str/includes? (str/lower-case (System/getProperty "os.name" "")) "win"))

(defn- which-on-path [^String exe-name]
  (let [entries (str/split (or (System/getenv "PATH") "") (re-pattern (Pattern/quote File/pathSeparator)))]
    (some (fn [dir]
            (when-not (str/blank? dir)
              (let [f (io/file dir exe-name)]
                (when (.isFile f) (.getAbsoluteFile f)))))
          entries)))

(defn- bash-exe []
  (if (windows?)
    (or (when-let [^File g (or (which-on-path "git.exe") (which-on-path "git.cmd"))]
          (let [root (.getParentFile (.getParentFile g))]
            (some (fn [^File candidate] (when (.isFile candidate) (.getAbsolutePath candidate)))
                  [(io/file root "bin" "bash.exe")
                   (io/file root "usr" "bin" "bash.exe")])))
        "bash")
    "bash"))

(defn- run-proc! [^File dir extra-env cmd]
  (let [pb  (ProcessBuilder. ^java.util.List (mapv str cmd))
        _   (.directory pb dir)
        env (.environment pb)]
    (doseq [[k v] extra-env]
      (.put env (str k) (str v)))
    (let [p   (.start pb)
          out (future (String. (.readAllBytes (.getInputStream p)) StandardCharsets/UTF_8))
          err (future (String. (.readAllBytes (.getErrorStream p)) StandardCharsets/UTF_8))
          rc  (.waitFor p)]
      {:exit rc :out @out :err @err})))

(defn- git! [dir & args]
  (let [r (run-proc! (io/file dir) {}
                     (into ["git" "-c" "user.name=Test" "-c" "user.email=test@example.invalid"] args))]
    (when-not (zero? (:exit r))
      (throw (ex-info (str "git " (str/join " " args) ": " (:err r)) r)))
    (str/trim (:out r))))

(defn- stand-in! []
  (let [root   (temp-dir "cloview-gh-pages-")
        remote (io/file root "remote.git")
        seed   (io/file root "seed")
        work   (io/file root "work")]
    (.mkdirs work)
    (git! root "init" "--quiet" "--bare" "--initial-branch" "gh-pages" (str remote))
    (git! root "init" "--quiet" "--initial-branch" "gh-pages" (str seed))
    (spit (io/file seed "index.html") "<!doctype html>\n<title>Cloyez</title>\n" :encoding "UTF-8")
    (spit (io/file seed "404.html") "<!doctype html>\n<title>Page not found</title>\n" :encoding "UTF-8")
    (spit (io/file seed ".nojekyll") "" :encoding "UTF-8")
    (.mkdirs (io/file seed "clogem-press"))
    (spit (io/file seed "clogem-press" "index.html") "<!doctype html>\n<title>clogem-press</title>\n" :encoding "UTF-8")
    (git! seed "add" "--all")
    (git! seed "commit" "--quiet" "-m" "Hub front page and sibling project")
    (git! seed "push" "--quiet" (str remote) "gh-pages")
    (sp/build! (str (io/file work "dist-support")))
    (let [fonts (io/file work "dist-support" "cloview" "fonts")]
      (.mkdirs fonts)
      (spit (io/file fonts "wenkai-latin-400.woff2") "wOF2 a stand-in" :encoding "UTF-8")
      (spit (io/file fonts "OFL-LXGW-WenKai.txt") "Copyright LXGW. SIL Open Font License 1.1\n" :encoding "UTF-8"))
    {:root root :remote remote :seed seed :work work}))

(defn- publish-script []
  (let [text     (slurp-lf workflow-file)
        pub-part (subs text (str/index-of text "  publish:"))
        pub-step (subs pub-part 0 (str/index-of pub-part "- name: Wait for the live page"))]
    {:known-hosts (extract-yaml-block pub-step #"KNOWN_HOSTS: \|\n")
     :run         (extract-yaml-block pub-step #"id: publish[\s\S]*?run: \|\n")}))

(defn- to-bash-path [^File f]
  (str/replace (.getAbsolutePath f) "\\" "/"))

(defn- publish!
  [{:keys [^File root ^File remote ^File work]} & {:keys [key] :or {key "a stand-in, not a key"}}]
  (let [{:keys [known-hosts run]} (publish-script)
        tmp    (io/file root "runner-temp")
        script (io/file tmp "run-publish.sh")]
    (.mkdirs tmp)
    (spit script (str/replace run "\r\n" "\n") :encoding "UTF-8")
    (run-proc! work
               {"URL"                 base
                "REMOTE"              (to-bash-path remote)
                "DEPLOY_KEY"          key
                "KNOWN_HOSTS"         known-hosts
                "RUNNER_TEMP"         (to-bash-path tmp)
                "GITHUB_OUTPUT"       (to-bash-path (io/file tmp "output"))
                "GIT_CONFIG_GLOBAL"   "/dev/null"
                "GIT_CONFIG_NOSYSTEM" "1"}
               [(bash-exe) "-e" (to-bash-path script)])))

(defn- tree [remote] (set (str/split-lines (git! remote "ls-tree" "-r" "--name-only" "gh-pages"))))
(defn- show [remote path] (git! remote "show" (str "gh-pages:" path)))

(deftest the-workflow-publishes-its-folder-alone
  (let [{:keys [^File root remote seed work] :as s} (stand-in!)]
    (try
      (let [before (git! remote "rev-parse" "gh-pages")
            others (fn [] (into {} (for [f ["index.html" "404.html" ".nojekyll" "clogem-press/index.html"]]
                                     [f (show remote f)])))
            theirs (others)]
        (testing "first publication adds the five cloview pages and fonts, leaving sibling folders untouched"
          (let [r (publish! s)]
            (is (zero? (:exit r)) (str (:out r) (:err r)))
            (is (= (into #{"index.html" "404.html" ".nojekyll" "clogem-press/index.html"
                           "cloview/fonts/wenkai-latin-400.woff2" "cloview/fonts/OFL-LXGW-WenKai.txt"}
                         (for [l langs] (str "cloview/" (path-of l))))
                   (tree remote)))
            (is (= "wOF2 a stand-in" (show remote "cloview/fonts/wenkai-latin-400.woff2")))
            (is (= theirs (others)))
            (is (= before (git! remote "rev-parse" "gh-pages~1")))
            (doseq [l langs]
              (is (= (str/trim (slurp-utf8 (io/file work "dist-support" "cloview" (path-of l))))
                     (show remote (str "cloview/" (path-of l))))
                  l))
            (is (= "github-actions[bot] <41898282+github-actions[bot]@users.noreply.github.com>"
                   (git! remote "log" "-1" "--format=%an <%ae>" "gh-pages")))))
        (testing "rerun with unchanged pages pushes nothing"
          (let [tip (git! remote "rev-parse" "gh-pages")
                r   (publish! s)]
            (is (zero? (:exit r)) (str (:out r) (:err r)))
            (is (str/includes? (:out r) "unchanged"))
            (is (= tip (git! remote "rev-parse" "gh-pages")))))
        (testing "concurrent sibling commit is preserved and refused push retries cleanly without force"
          (git! seed "pull" "--quiet" (str remote) "gh-pages")
          (spit (io/file seed "clogem-press" "index.html") "<!doctype html>\n<title>clogem-press newer</title>\n" :encoding "UTF-8")
          (git! seed "commit" "--quiet" "-am" "Update sibling support page")
          (git! seed "push" "--quiet" (str remote) "gh-pages")
          (spit (io/file work "dist-support" "cloview" "index.html") "<!doctype html>\n<title>cloview newer</title>\n" :encoding "UTF-8")
          (let [hook  (io/file remote "hooks" "pre-receive")
                newer (git! remote "rev-parse" "gh-pages")
                sib   (show remote "clogem-press/index.html")]
            (spit hook "#!/bin/sh\nif [ ! -f refused-once ]; then touch refused-once; echo 'refused for test' >&2; exit 1; fi\n" :encoding "UTF-8")
            (when-not (windows?)
              (Files/setPosixFilePermissions (.toPath hook) (PosixFilePermissions/fromString "rwxr-xr-x")))
            (let [r (publish! s)]
              (is (zero? (:exit r)) (str (:out r) (:err r)))
              (is (str/includes? (:out r) "attempt 1 of 3"))
              (is (.exists (io/file remote "refused-once")))
              (is (= newer (git! remote "rev-parse" "gh-pages~1")))
              (is (= sib (show remote "clogem-press/index.html")))
              (is (str/includes? (show remote "cloview/index.html") "cloview newer")))))
        (testing "temporary deploy key file is deleted by EXIT trap"
          (is (empty? (filter #(str/includes? (.getName ^File %) "key")
                              (or (.listFiles (io/file root "runner-temp")) (make-array File 0)))))))
      (finally
        (delete-tree! root)))))

(deftest a-folder-without-its-fonts-is-not-published
  (let [{:keys [^File root remote work] :as s} (stand-in!)]
    (try
      (let [before (git! remote "rev-parse" "gh-pages")]
        (delete-tree! (io/file work "dist-support" "cloview" "fonts"))
        (let [r (publish! s)]
          (is (not (zero? (:exit r))))
          (is (re-find #"::error::[^\n]*fonts" (:out r)) (:out r))
          (is (= before (git! remote "rev-parse" "gh-pages")))))
      (finally
        (delete-tree! root)))))

(deftest without-the-secret-the-page-is-built-but-not-published
  (let [{:keys [^File root remote] :as s} (stand-in!)]
    (try
      (let [before (git! remote "rev-parse" "gh-pages")
            r      (publish! s :key "")]
        (is (zero? (:exit r)) (str (:out r) (:err r)))
        (is (re-find #"::notice::[^\n]*built[^\n]*not published" (:out r)) (:out r))
        (is (= before (git! remote "rev-parse" "gh-pages"))))
      (finally
        (delete-tree! root)))))
