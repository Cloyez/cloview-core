---
home: true
title: cloview
heroText: cloview
tagline: "Write the app once, in Clojure, as data. Run it as a genuine non-Chromium native desktop app on JVM JavaFX and CLR WPF."
actionText: "Get Started ->"
actionLink: /pages/guide-start/
postList: none
hideRightBar: true
features:
  - title: "Dual Native Hosts (40-220 MB RAM)"
    details: "Render pure .cljc hiccup data as real OS toolkit controls on Clojure/JVM JavaFX (Windows, macOS, Linux) and ClojureCLR WPF (.NET 10 on Windows 10/11) without bundling a browser for ordinary UI."
    link: /pages/guide-start/
  - title: "Mode A & Polyglot Mode B Bridge"
    details: "Run domain logic in-process on JVM/CLR (Mode A) or drive out-of-process JSON-RPC 2.0 workers in Scicloj, R, Python, Go, Java, or C# over cloview-bridge/1 with live streaming and cancellation."
    link: /pages/guide-hybrid/
  - title: "Design Systems, i18n, Plots & Streams"
    details: "Ship :fluent, :gnome, and :modern in Light/Dark modes, built-in BCP 47 i18n, O(1) memo-view 120 Hz responsiveness, Tier 1 60-120 fps synced Canvas plots, Tier 2 WebView islands, and Data-Plane stream views."
    link: /pages/ref-components/
  - title: "Self-Contained Packaging & ES256 Keys"
    details: "Bundle zero-JVM-install jpackage app images with BellSoft Liberica Full JDK 21+ LTS, ship native Windows CloViewHost executables, and gate Pro features offline with ECDSA P-256 trials and keys."
    link: /pages/guide-packaging/
---

## Strategic Host Overview: Whose Resources Pay for Whose Efficiency?

Desktop UI stacks are not "good versus bad" — they trade developer velocity, OS reach, resident memory, and enterprise compliance differently:

| Host | Runtime & Toolkit | OS Reach | Typical Idle RAM | Strategic Sweet Spot |
| --- | --- | --- | --- | --- |
| **JVM · JavaFX** (`modules/javafx`) | Clojure 1.12 + `cljfx` (Liberica Full JDK 21+ LTS recommended) | Windows, macOS, Linux | **100-220 MB** | Cross-platform desktop delivery + in-process JVM / Scicloj compute + self-contained `jpackage` bundles |
| **CLR · WPF** (`modules/wpf`) | ClojureCLR 1.12.6 + `CloViewHost` (`.NET 10`, 9/8 fallback) | Windows 10 / 11 | **40-120 MB** | Sub-second cold start, DirectX / ClearType native polish, Win32/COM/Excel interop, and strict zero-JVM corporate intranets |
| **Electron** *(reference baseline)* | Chromium + Node.js | Windows, macOS, Linux | 200-500+ MB | All-day core Web hubs requiring unbounded CSS/DOM ecosystems or direct Web SaaS frontend sharing |

![Chromium vs Non-Chromium Native Trade-off Matrix](/assets/tradeoff-chromium-vs-native-en.svg)

![JavaFX vs WPF Strategic Positioning & Scorecard](/assets/tradeoff-javafx-vs-wpf-en.svg)

> [!TIP]
> **Interactive Target Host Selector & AI Prompt Builder**
>
> Compare host trade-offs, preview `:fluent` / `:gnome` / `:modern` Light & Dark palette tokens, and generate ready-to-paste `bb init` commands and AI prompts in **[Host Selector](/selector.html)**.

## 60-Second Quick Start

From a `cloview-core` checkout with [Babashka](https://babashka.org/) (`bb`), or using `clojure -M:init` directly on the JVM:

```bash
# 1. Scaffold a new desktop project (JavaFX Mode A by default; or --target wpf, --logic backend)
bb init ../notes-app
# Mode B polyglot example with offline ES256 licensing:
# bb init ../quant-desk --target javafx --logic backend --backend java --with licensing

# 2. Run fast headless unit tests and launch the native desktop window
cd ../notes-app
bb test
bb dev

# 3. Add a second desktop host at release time, or bundle a self-contained app image
bb target:add wpf
```

And every view in `shared/src/<app>/core.cljc` is pure Clojure data:

```clojure
(def store (st/create-store {:db {:name "" :greeting nil}}))

(def handlers
  {:events-db {:app/set-name (fn [db [_ s]] (assoc db :name s))
               :app/greet    (fn [db _] (assoc db :greeting (str "Hello, " (:name db) "!")))}})

(defn register! []
  (components/register!)
  (st/register-handlers! handlers))

(defn root [db]
  [:ui/column {:gap 8 :style {:padding 16}}
   [:ui/text-input {:value (:name db) :placeholder "Your name" :on-change [:app/set-name]}]
   [:ui/button {:label "Greet" :variant :primary :disabled? (empty? (:name db)) :on-press [:app/greet]}]
   (when-some [g (:greeting db)]
     [:ui/text {:key :greeting :test-id "greeting" :text g :selectable? true}])])
```

Explore the **[Developer Guides](/pages/guide-catalogue/)**, **[Technical Reference](/pages/ref-catalogue/)**, MIT-licensed production reference apps in **[cloview-examples](https://github.com/EchoJustus/cloview-examples)** (`fitness`, `quant`, `analytics`, `fund`, `netledger`), and the **[Support Page](https://cloyez.github.io/_sites/cloview/)**.
