;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.markdown-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [cloview.core.markdown :as md]))

(deftest sanitize-html-allowlist-and-xss-stripping
  (testing "strips script, style, iframe, object, embed, form, and comments"
    (is (= "<p>Hello</p>"
           (md/sanitize-html "<script>alert('xss')</script><p>Hello</p>")))
    (is (= "<p>Safe</p>"
           (md/sanitize-html "<SCRIPT type=\"module\">\nwindow.pwn = 1;\n</SCRIPT><STYLE>body{display:none}</STYLE><p>Safe</p>")))
    (is (= "<p>After</p>"
           (md/sanitize-html "<iframe src=\"https://evil.test\">inner</iframe><object data=\"x\">obj</object><embed src=\"y.swf\"><form action=\"/x\"><input name=\"pw\"></form><!-- hidden --><p>After</p>")))
    (is (= "Before"
           (md/sanitize-html "Before<script>unclosed()"))))

  (testing "strips inline on* event handlers and javascript:/vbscript: URIs including entity-encoded schemes"
    (is (= "<a title=\"ok\">Click</a>"
           (md/sanitize-html "<a href=\"javascript:alert(1)\" onclick=\"steal()\" title=\"ok\">Click</a>")))
    (is (= "<a>Encoded</a>"
           (md/sanitize-html "<a href=\"&#x6A;avascript:alert(1)\">Encoded</a>")))
    (is (= "<a>VB</a>"
           (md/sanitize-html "<a HREF=\"  vbscript:msgbox(1)\">VB</a>")))
    (is (= "<img alt=\"diagram\">"
           (md/sanitize-html "<img src=\"javascript:evil()\" onerror=\"alert(1)\" alt=\"diagram\">")))
    (is (= "<a href=\"https://clojure.org\" class=\"ext\">Clojure</a>"
           (md/sanitize-html "<a href=\"https://clojure.org\" onmouseover=\"bad()\" class=\"ext\">Clojure</a>"))))

  (testing "preserves allowlisted semantic tags and bare `<` comparisons"
    (let [rich (str "<details open><summary> Architecture </summary>"
                    "<table><thead><tr><th>Key</th></tr></thead><tbody><tr><td><kbd>Ctrl+K</kbd></td></tr></tbody></table>"
                    "<p><strong>Bold</strong> <em>em</em> <del>old</del> x<sub>1</sub><sup>2</sup> <code>(+ 1 2)</code></p>"
                    "<blockquote><ul><li>a &lt; 24 and dist < 24</li></ul></blockquote>"
                    "</details>")
          clean (md/sanitize-html rich)]
      (is (str/includes? clean "<details open><summary>"))
      (is (str/includes? clean "<table><thead><tr><th>Key</th></tr></thead>"))
      (is (str/includes? clean "<kbd>Ctrl+K</kbd>"))
      (is (str/includes? clean "<sub>1</sub><sup>2</sup>"))
      (is (str/includes? clean "dist &lt; 24")))))

(deftest palette-css-vars-across-designs-and-modes
  (let [expected-keys #{"--cv-bg" "--cv-surface" "--cv-subtle" "--cv-fg" "--cv-muted"
                        "--cv-border" "--cv-accent" "--cv-success" "--cv-warning" "--cv-danger"}]
    (doseq [design [:fluent :gnome :modern]
            mode [:light :dark]]
      (let [vars (md/palette-css-vars design mode)]
        (is (= expected-keys (set (keys vars))))
        (is (every? #(and (string? %) (str/starts-with? % "#")) (vals vars)))))
    (is (= "#FFFFFF" (get (md/palette-css-vars :fluent :light) "--cv-surface")))
    (is (= "#161B22" (get (md/palette-css-vars {:design :modern :mode :dark}) "--cv-surface")))
    (is (= "#303030" (get (md/palette-css-vars :gnome :dark) "--cv-surface")))))

(deftest shell-html-offline-es2018-and-feature-wiring
  (let [html (md/shell-html {:design :modern
                             :theme :dark
                             :stream? true
                             :allow-html? true
                             :math? true
                             :initial-markdown "# Synthesis\n\nCheck `</script>` & [doc:p42]."})]
    (is (str/starts-with? html "<!DOCTYPE html>"))
    (is (str/includes? html "id=\"cloview-preinit-shim\""))
    (is (str/includes? html "--cv-surface: #161B22;"))
    (is (str/includes? html "<div id=\"cv-frozen\"></div><div id=\"cv-tail\"></div>"))
    (is (not (str/includes? html "</script>`"))
        "embedded initialMarkdown escapes `<` so `</script>` inside Markdown never breaks HTML parsing")
    (is (not (re-find #"https?://cdn\.|<script[^>]+src=" html))
        "100% offline HTML5 shell with zero external network scripts")
    ;; Verify ES2018 compatibility: no optional chaining `?.` or nullish coalescing `??`
    (is (not (str/includes? html "?.")))
    (is (not (str/includes? html "??")))
    ;; Verify inbound & outbound protocol hooks
    (is (str/includes? html "citation-click"))
    (is (str/includes? html "link-click"))
    (is (str/includes? html "copy-code"))
    (is (str/includes? html "follow-state"))
    (is (str/includes? html "stream-delta"))
    (is (str/includes? html "stream-reset"))))
