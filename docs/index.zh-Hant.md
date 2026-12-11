---
home: true
title: cloview
heroText: cloview
tagline: "用 Clojure 以純數據編寫一次應用，在 JVM JavaFX 與 CLR WPF 上作為真正的非 Chromium 原生桌面軟件運行。"
actionText: "快速開始 ->"
actionLink: /pages/guide-start/
postList: none
hideRightBar: true
features:
  - title: "雙原生桌面宿主（40-220 MB 記憶體）"
    details: "將純 .cljc Hiccup 數據直接渲染為操作系統原生控件，支援 Clojure/JVM JavaFX（Windows、macOS、Linux）與 ClojureCLR WPF（Windows 10/11 .NET 10），常規介面零瀏覽器捆綁。"
    link: /pages/guide-start/
  - title: "Mode A 同進程與 Mode B 多語言橋接"
    details: "業務邏輯既可在 JVM/CLR 同進程運行（Mode A），亦可透過 cloview-bridge/1 JSON-RPC 2.0 驅動 Scicloj、R、Python、Go、Java 或 C# 獨立工作進程，支援流式回傳與取消。"
    link: /pages/guide-hybrid/
  - title: "通用設計系統、多語言、圖表與流式視圖"
    details: "內置 :fluent、:gnome、:modern 明暗設計系統、BCP 47 原生多語言、O(1) memo-view 120 Hz 高刷管線、Tier 1 60-120 fps 同步互動畫布、Tier 2 WebView 孤島與數據面流式視圖。"
    link: /pages/ref-components/
  - title: "自包含桌面封裝與離線 ES256 授權"
    details: "搭配 BellSoft Liberica Full JDK 21+ LTS 透過 jpackage 封裝免裝 JVM 的獨立應用映像，支援 Windows 原生 CloViewHost 分發及離線 ECDSA P-256 計次試用與金鑰解鎖。"
    link: /pages/guide-packaging/
---

## 桌面宿主戰略概覽：用誰的資源，去換誰的效率？

不同桌面技術棧並無絕對優劣，本質上是在研發速度、系統覆蓋、常駐記憶體與企業內聯網合規之間作出不同取捨：

| 目標宿主 | 運行時與工具包 | 支援系統 | 典型常駐記憶體 | 核心戰略定位 |
| --- | --- | --- | --- | --- |
| **JVM · JavaFX** (`modules/javafx`) | Clojure 1.12 + `cljfx`（推薦 Liberica Full JDK 21+ LTS） | Windows, macOS, Linux | **100-220 MB** | 跨平台桌面交付 + 同進程直連 JVM / Scicloj 算力生態 + `jpackage` 自包含分發 |
| **CLR · WPF** (`modules/wpf`) | ClojureCLR 1.12.6 + `CloViewHost`（`.NET 10`，兼容 9/8） | Windows 10 / 11 | **40-120 MB** | 亞秒級冷啟動、DirectX / ClearType 原生字體、Win32/COM/Excel 互操作，以及禁裝 JVM 的企業與金融內聯網 |
| **Electron** *（對照基線）* | Chromium + Node.js | Windows, macOS, Linux | 200-500+ MB | 全天候駐留的大型核心生產力中樞、強依賴完整 Web CSS/DOM 生態或與 Web SaaS 共用前端程式碼 |

![Chromium 與非 Chromium 原生桌面宿主取捨矩陣](/assets/tradeoff-chromium-vs-native-zh-hant.svg)

![JavaFX 與 WPF 戰略定位矩陣及五維評分卡](/assets/tradeoff-javafx-vs-wpf-zh-hant.svg)

> [!TIP]
> **互動式宿主選型器與 AI 提示詞構建器**
>
> 前往 **[宿主選型器](/selector.html)** 即時對比宿主權衡、預覽 `:fluent` / `:gnome` / `:modern` 明暗色板令牌，並一鍵複製 `bb init` 命令與多語言 AI 初始化提示詞。

## 60 秒快速上手

在 `cloview-core` 檢出目錄中透過 [Babashka](https://babashka.org/)（`bb`）或直接使用 `clojure -M:init` 生成新項目：

```bash
# 1. 初始化桌面項目（預設 JavaFX + Mode A；亦可傳入 --target wpf 或 --logic backend）
bb init ../notes-app
# Mode B 多語言後台 + 離線 ES256 授權示例：
# bb init ../quant-desk --target javafx --logic backend --backend java --with licensing

# 2. 運行高速無頭單測並啟動原生桌面視窗
cd ../notes-app
bb test
bb dev

# 3. 發版前按需增補第二桌面宿主
bb target:add wpf
```

在 `shared/src/<app>/core.cljc` 中，所有介面視圖皆為純 Clojure 數據：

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

歡迎繼續查閱 **[開發指南](/pages/guide-catalogue/)**、**[技術參考](/pages/ref-catalogue/)**、MIT 授權的完整實戰應用倉庫 **[cloview-examples](https://github.com/EchoJustus/cloview-examples)**（`fitness`、`quant`、`analytics`、`fund`、`netledger`）以及 **[支援與幫助頁面](https://cloyez.github.io/_sites/cloview/)**。
