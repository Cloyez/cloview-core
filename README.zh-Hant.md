# cloview-core

**用 Clojure 以純數據編寫一次應用，作為真正的原生桌面軟件運行。**

[English](README.md) | **繁體中文** | [简体中文](README.zh-Hans.md)

**[官方手冊](https://cloyez.github.io/cloview-core/zh-Hant/)** | **[宿主選型器與 AI 提示詞構建器](https://cloyez.github.io/cloview-core/selector.html)** | **[支援頁面](https://cloyez.github.io/_sites/cloview/zh-Hant/)** | **[參考案例庫 (MIT)][cloview-examples]**

cloview 是一套使用 `.cljc` 編寫的聲明式桌面 UI 與應用架構層：常規介面直接渲染為操作系統底層工具包的原生控件，無需捆綁龐大的瀏覽器內核。本倉庫 **cloview-core** 是框架核心，涵蓋各宿主適配器、通用設計系統、原生多語言國際化、高頻流式視圖、互動圖表、跨語言後台進程橋接（Mode B）、離線加密授權以及 `bb init` 項目初始化工具。可直接運行的完整參考應用與作品畫廊位於配套的 MIT 授權倉庫 [cloview-examples]。

| 宿主目標 (Host) | 語言運行時 | 原生 UI 技術棧 | 核心模組 |
|---|---|---|---|
| JVM · JavaFX | Clojure 1.12 | JavaFX，基於 [cljfx](https://github.com/cljfx/cljfx)（Windows、macOS、Linux） | `modules/javafx` |
| CLR · WPF | ClojureCLR 1.12.6 | 基於 `.NET 10` 的 WPF（Windows 10 / 11） | `modules/wpf` |

**按需選用的功能凍結目標 — Flutter (ClojureDart)：** `modules/flutter` 覆蓋核心基礎控件、標準宿主副作用、桌面端 Mode B 橋接、離線授權、`bb init --target flutter` 以及 `greeter`、`fitness`、`quant`，並在 `main` 分支持續保持全綠；現時桌面新特性持續演進聚焦於 **JVM (JavaFX)** 與 **CLR (WPF)** 雙桌面宿主。背景說明與運行命令見 **[Flutter 凍結目標參考](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-flutter/)**（[`docs/02.Reference/60.flutter-baseline.zh-Hant.md`](docs/02.Reference/60.flutter-baseline.zh-Hant.md)）。

## 桌面技術棧戰略權衡：為何選擇 Cloview，以及如何選型 Target Host？

Electron、WPF 與 JavaFX 並非「優劣之分」，它們本質上是在用不同方式回答同一道資源配置命題——**「用誰的資源，去換誰的效率」**：

- **Electron (Chromium + Node.js)** 用終端用家的記憶體（RAM）、硬碟與手提電腦續航力，換取極致的研發起步速度、無上限的 Web 視覺表現力與跨渠道程式碼重用紅利。
- **WPF (`.NET` / ClojureCLR)** 用放棄 macOS 與 Linux 覆蓋，換取 Windows 平台極致的原生整合度、亞秒級冷啟動、極低的常駐記憶體（`40-120 MB`）以及免裝 JVM 的企業內聯網合規准入。
- **JavaFX (`JVM` / `cljfx`)** 居於戰略中位：在不捆綁完整瀏覽器的前提下提供覆蓋 Windows、Linux 與 macOS 的跨平台交付（`100-220 MB` 記憶體），並直接坐擁完整的 JVM 與數據科學算力生態。

在落手寫第一行程式碼之前，每位桌面軟件開發者都需要依次回答兩個架構選型問題。

### 決策一：Chromium (`Electron`) vs. 非 Chromium 原生宿主 (`Cloview`)

#### 張力 1 — 開發者視角：首日研發速度 vs. 複雜度拐點落在哪裏

- **Electron 的難度拐點出現在中後期，痛點集中在「工程外圍」。** 在項目起步階段，HTML/CSS（`Flexbox`、`Grid`、`Tailwind`）、Chrome DevTools 熱重載以及大模型對 Web 前端斷層領先的一次生成通過率幾乎無可匹敵。但隨著桌面軟件複雜度上升，阻力會迅速向工程外圍聚集：多平台打包與系統證書簽名、主進程與渲染進程非同步 IPC 序列化拆包、原生 C/C++ 插件編譯（`node-gyp` / N-API）、頻繁跟進 Chromium 安全漏洞修補（CVE），以及多視窗記憶體洩漏治理。
- **傳統原生框架（WPF / JavaFX）則把痛點前置在「UI 表達本身」。** 同進程直調系統 API 與本地算力極為順暢，但為了寫出網頁三行 CSS 就能做到的圓角卡片、懸停過渡或高刷新率跟手體驗，往往要對抗繁重的 XAML `ControlTemplate` 樣板程式碼，或受限於 JavaFX `-fx-*` CSS 子集、`Skin` 重寫與預設 60 Hz 脈衝鎖幀。**Cloview 的核心價值正是抹平這層原生 UI 表達成本**：開發者只需編寫一套純 `.cljc` Hiccup 數據樹，框架即自動映射至內置 `:fluent` / `:gnome` / `:modern` 設計系統、`120 Hz` 脈衝幀率與 `O(1)` `memo-view` 子樹短路管線。

#### 張力 2 — 用家視角：高淨值核心生產力中樞 vs. `40-200 MB` 單一小工具悖論

- **用家樂意為全天候核心生產力軟件分配記憶體。** 對於知識工作者每日重度駐留的核心工作台——例如 **Google Antigravity**、**Claude**、**VS Code**、**GitHub Desktop**、**RemNote**——付出 `300-800+ MB` 記憶體完全物有所值，Chromium 獨立 GPU 合成執行緒在 120 Hz 高刷螢幕上的絲滑體驗亦確實討好。
- **但沒有用家希望自己的電腦同時被 5-8 個 Electron 輔助小工具吃光記憶體。** 審視一下當代重度用家的真實桌面基線負載：背景常駐 **Google Antigravity**，至少同時開啟 **2 套大型創作或開發套件**（Adobe 家族 / Visual Studio / JetBrains），開著 **50+ 分頁的 Chrome**，背景常駐 **2 個以上基於 Electron 的即時通訊軟件**（如 Slack、WeChat、Telegram），再加上日常的日曆、筆記、視像會議與辦公文件軟件。而一個空白的 Windows x64 Electron 應用單是底座就接近 ~385 MB 硬碟空間與 ~279 MB 進程記憶體（[公開基準實測](https://github.com/Elanis/web-to-desktop-framework-comparison)）。
- **由此推導出的反直覺產品定律：** 對於**功能專一、領域聚焦、非全天候持續使用的軟件**，在滿足同等業務功能的前提下，用家潛意識裏的隱含訴求其實是——*這款軟件能否不要是一個佔用 200+ MB 硬碟、哪怕閒置掛在背景也 200-500 MB 記憶體起跳的形態？* 將常駐記憶體控制在 **`40-200 MB`** 區間內，正是消除用家安裝與留存心理壓力的「無感舒適區」。

![Chromium 與非 Chromium 原生桌面宿主取捨矩陣](docs/assets/tradeoff-chromium-vs-native-zh-hant.svg)

> [!IMPORTANT]
> **取捨結論 1 — 應該揀 Electron，還是進入非 Chromium 原生路線？**
>
> **符合以下任何一項時，毫無疑問選擇 Electron：**
> 1. 強依賴豐富的現成 Web 前端組件生態，或核心賣點在於極致靈活的現代 Web 視覺動效、以及 Web SaaS 與桌面端共用前端程式碼；
> 2. 團隊或個人的主要技術積累集中在 Web 前端生態，且長遠無意深入涉獵 Java/JVM、C#/.NET 或原生 Windows 開發；
> 3. 交付對象並非真實留存用家（例如課程設計、短期視覺互動展示原型或內部演示 Release），且接收方對打包體積不敏感（僅需留意功課提交系統或電郵附件的容量上限）。
>
> **反之，若上述三種情況皆不適用，便必須直面用家記憶體預算帶來的戰略壓力：** 在技術選型階段便要誠實評估——你的應用功能場景（乃至品牌知名度）是否有資格在用家已常駐 Antigravity、Adobe/Visual Studio、50+ Chrome 分頁與 2+ 通訊軟件的電腦上再索取 `200-500 MB` 記憶體？若答案是否定的，以 **`40-200 MB`** 的原生輕量形態交付同等能力，便能直接進入用家的無感容忍區間。

---

### 決策二：不選 Chromium 之後 — `Clojure/JVM · JavaFX` 還是 `ClojureCLR · WPF`？

跨出 Chromium 體系意味著主動接受受限的 UI 樣式自由度（不再追求花巧的網頁級消費動效，而是**聚焦業務結果、高資訊密度與領域方法的可靠交付**）。在此前提下，進一步權衡主要取決於跨平台範圍、企業內聯網合規要求與既有程式語言相容性。

| 評估維度 | Electron (Chromium + Node.js) | WPF (`.NET 10` / ClojureCLR) | JavaFX (`JVM 21+` / `cljfx`) |
|---|---|---|---|
| **研發體驗 · UI 表達** | 完整 HTML/CSS（`Flexbox` / `Grid` / Web 生態）；DevTools + HMR 極快 | 原生 XAML 模板較重；Cloview 將 `.cljc` 數據直連 `.NET 10` 內置 Fluent `ThemeMode` 與 `:design` 令牌 | 原生 `-fx-*` CSS 子集受限；Cloview 將 `.cljc` 數據映射至原生 `Modena` 或 `:modern` / `:fluent` / `:gnome` |
| **研發體驗 · 系統與算力互操作** | 主進程/渲染進程非同步 IPC 拆包 + `node-gyp` / N-API 原生插件編譯門檻高 | 同進程零拷貝直調 `.NET`、Win32、COM/Excel、`System.IO` + Cloview Mode B 進程橋接 | 同進程零拷貝直調 JVM / Scicloj 算力生態 + Cloview Mode B 進程橋接 |
| **研發體驗 · AI 與 Vibe-Coding** | 原始 Web UI 生成率最高，但需自行搭建 IPC、繪圖畫布與桌面工程外圍 | 靜態符號與參數檢查（`clj -M:static-check`）+ 開箱即用 Mode B、聯動圖表、`WebView2` 與 ES256 授權 | 同一套 `.cljc` 詞表檢查（`clj -M:static-check`）+ 開箱即用 Mode B、聯動圖表、`WebView` 與 ES256 授權 |
| **用家體驗 · 安裝包與冷啟動** | 安裝包 `150-385 MB`；多進程冷啟動 | `5-75 MB`（依賴系統 `.NET` 至自包含發布）；冷啟動 `< 1 秒` | `jpackage` 自包含運行環境約 `60-130 MB`；冷啟動 `1-2.5 秒` |
| **用家體驗 · 閒置/典型常駐記憶體** | `200-500+ MB` 起跳（隨渲染與輔助進程增長） | **`40-120 MB`**（Windows 下最低常駐開銷） | **`100-220 MB`**（穩定可控的 JVM 工作集） |
| **用家體驗 · 高刷跟手度與輸入法** | 獨立 GPU 合成執行緒原生跑滿 120 Hz；多語言輸入法開箱即用 | DirectX / Milcore 原生渲染，ClearType 字體銳利，Windows 中文輸入法契合度極高 | Cloview 預設解鎖 `120 Hz` 脈衝 + `O(1)` `memo-view` + 原生 Canvas 互動圖表疊層 |
| **組織與商業 · 生態重用 ROI** | Web 人才供給最大；可直接重用 Web SaaS 組件 | 重用 `.NET` / C# 企業資產 + ~85-90% Cloview `.cljc` 跨宿主共享程式碼 | 重用 JVM / Scicloj 資產 + ~85-90% Cloview `.cljc` 跨 Windows/macOS/Linux 共享程式碼 |
| **組織與商業 · 內聯網合規與審計** | 需頻繁跟進 Chromium 安全修補，內聯網分發包體偏大 | **零 JVM 的 Windows 原生 `.NET` 軟件** — 在嚴禁私裝 JVM 的企業與金融內聯網免額外白名單審批 | 推薦搭配 **BellSoft Liberica Full JDK 21+ LTS**（`GPLv2+CE`，內置 OpenJFX）與 `jpackage` 自包含打包，規避終端機裝 JVM 與 Oracle 商業審計風險 |

#### 決定 `JavaFX` 與 `WPF` 走向的三股現實力量

1. **Windows 原生質素與「靜默 .NET 企業內聯網 / 金融桌面場景」（`ClojureCLR · WPF`）：** 常駐記憶體僅 `40-120 MB`、冷啟動不到 1 秒、預設啟用 `.NET 9 / .NET 10` 官方內置 Fluent `ThemeMode`，並能同進程零拷貝調用 `.NET`、Win32、COM/Excel 與高速 `System.IO`。更關鍵的是，在不少**金融、量化交易、貿易、製造業及微軟技術棧企業的 Windows 內聯網環境中，出於 IT 安全白名單管控或對 Oracle 商用 Java 授權審計的顧忌，員工終端機嚴禁私自安裝獨立 JVM**——依託系統原生 `.NET` 的 WPF 程式在這類場景下具備最低的合規落地阻力。
2. **跨平台桌面交付與 JVM 算力生態（`Clojure/JVM · JavaFX`）：** 一套程式碼覆蓋 **Windows、Linux 與 macOS**（`100-220 MB` 記憶體，`60-130 MB` `jpackage` 自包含套件），天然銜接 Java 與 Scicloj 數據科學生態。**JDK 選型與合規建議：** 選用 JavaFX 時，推薦使用 **BellSoft Liberica Full JDK（建議 21+ LTS 版本）**——該發行版採用開源 `GPLv2+CE` 授權，出廠即完整內置與 JDK 版本嚴格對齊的 LTS OpenJFX 模組（涵蓋 `javafx.controls`、`javafx.web`、`jdk.jsobject`）——並透過 `jpackage` 封裝自包含運行環境映像分發，既無需終端用家安裝獨立 JVM，亦徹底免除 Oracle 商業 Java 審計風險。
3. **Vibe-Coding 與既有程式碼快速產品化槓桿（雙端共享核心優勢）：** 兩個宿主均已配備完全跑通的實戰參考案例（`Fitness`、`Quant`、`Analytics`、`Fund`、`NetLedger`）、持續維護的複合組件庫、`bb init` 工程模板與現成的桌面工程基建——無論既有業務邏輯或實驗腳本是用 **R、Python、Go、Scicloj、Java 還是 .NET** 編寫，均可透過 **Mode B** 標準進程橋接直接整合，免去從零造輪子處理進程通訊、多圖區間同步縮放、雙向 `WebView`、離線授權、混合 Markdown+HTML 閱讀器（`:ui/markdown-view`）、高頻環形緩衝流式視圖（`:ui/stream-view`）以及工作流審批複合組件（`:cloview/task-steps`、`:cloview/approval-banner`、`:cloview/diff-preview`）。

![JavaFX 與 WPF 戰略定位矩陣及五維評分卡](docs/assets/tradeoff-javafx-vs-wpf-zh-hant.svg)

> [!TIP]
> **取捨結論 2 — `JavaFX` 與 `WPF` 最終點揀？（切忌前期過度糾結）**
>
> - **強烈追求跨平台交付（`Windows + Linux + macOS`）** -> 選擇 **`Clojure/JVM · JavaFX`**（推薦搭配 **BellSoft Liberica Full JDK 21+ LTS**，配合內置 `:liberica-full` 零 EA 依賴別名、`bb package:javafx` 自包含私有運行環境封裝，以及按需選用的 `:oracle-jdk` `:ignore` / `:warn` / `:forbid-commercial` / `:forbid` 運行期合規守衛）。
> - **跨平台不重要、只要 Windows 高質素跑起來即可（尤其是企業內聯網、金融/交易台等禁裝獨立 JVM 的 Windows 環境）** -> 優先選擇 **`ClojureCLR · WPF`**。
> - **不特別講究操作系統範圍與視覺細節** -> 直接選用你最熟悉的宿主生態（**Java / JVM** 或 **C# / .NET CLR**）。
> - **最重要是不必在起步時糾結：** Cloview 應用約 85-90% 的程式碼均為純 `.cljc` 數據與純函數，先選任一宿主將業務邏輯搭出可互動 Demo 睇實機效果；後續切換或增補另一宿主（`bb target:add wpf` 或 `bb target:add javafx`）只需數分鐘，切換代價極低。

## 適用對象與場景

1. **一人公司與獨立開發者**：沒有專職 Web 前端團隊，但希望以單人精力交付質素紮實的原生桌面軟件。
2. **各領域專業人士、研究者與學習者**：為自身工作打造專業分析台、內部增效工具、量化投研終端或本地 AI 知識庫軟件。
3. **多語言重業務邏輯桌面軟件**：核心計算、統計繪圖或模型推理沉澱在 Clojure / Scicloj、R、Python、Go、Java 或 C#/.NET 中，同時要求桌面介面輕量、靈敏且具原生質感。

## 設計哲學

- **一套聲明式前端，多端原生執行。** 視圖只是返回 Hiccup 數據的純 `.cljc` 函數，由各宿主直接渲染為真實原生控件。
- **預留逃生艙，而非畫地為牢。** 當通用標籤不足以應付定製繪製時，可透過 `:ui/native`、`:ui/interactive-plot`（60-120 fps 原生畫布互動疊層）與 `:ui/webview`（`window.cloview` 雙向橋接孤島）無縫下沉。
- **務實的語義等價。** 各宿主保持完全一致的狀態機、彈性佈局規則（`effective-grow`）與事件語義，同時尊重各操作系統的原生字體、控件度量與互動直覺，不強求像素級複製。
- **原生契合 AI 輔助開發。** 標籤詞表（`cloview.core.tree/all-tags`）、事件向量與副作用映射全部是可內省的數據，在開啟 GUI 視窗前即可透過 `clj -M:static-check` 完成跨平台符號與參數靜態檢查。
- **業務邏輯放在最合適的位置。** 預設在同進程 `.cljc` 中運行（Mode A），亦可透過 JSON-RPC 2.0 標準輸入輸出驅動任意語言編寫的獨立工作進程（[Mode B](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-bridge/)）。

## 快速導覽 (Quick Tour)

```clojure
(def store (st/create-store {:db {:name "" :greeting nil}}))

(def handlers
  {:events-db {:app/set-name (fn [db [_ s]] (assoc db :name s))
               :app/greet    (fn [db _] (assoc db :greeting (str "Hello, " (:name db) "!")))}})

(defn register! [] (components/register!) (st/register-handlers! handlers))

(defn root [db]
  [:ui/column {:gap 8 :style {:padding 16}}
   [:ui/text-input {:value (:name db) :placeholder "Your name" :on-change [:app/set-name]}]
   [:ui/button {:label "Greet" :variant :primary :disabled? (empty? (:name db)) :on-press [:app/greet]}]
   (when-some [g (:greeting db)] [:ui/text {:key :greeting :test-id "greeting" :text g}])])
```

| 能力分組 | 代表標籤與模組 |
|---|---|
| 核心佈局與基礎控件 | `:ui/column`、`:ui/row`、`:ui/grid`（支援 `{:fr w}` 比例列）、`:ui/wrap`、`:ui/scroll`、`:ui/box`、`:ui/align`、`:ui/spacer`、`:ui/text`（含 `:selectable?`）、`:ui/button`（含 `:variant`）、`:ui/text-input`、`:ui/checkbox`、`:ui/switch`、`:ui/toggle`、`:ui/select`、`:ui/image`（含 `:on-error`）、`:ui/split-view`、`:ui/tabs` / `:ui/tab`、`:ui/modal`、`:ui/native`、桌面端 `:context-menu` |
| 桌面擴展與富互動控件 | `:ui/progress`、`:ui/slider`、`:ui/divider`、`:ui/text-area`、`:ui/interactive-plot`（Tier 1 60-120 fps 原生畫布）、`:ui/webview`（Tier 2 `window.cloview`）、`:ui/markdown-view`（混合 Markdown+HTML 視圖）、`:ui/stream-view` + `cloview.core.stream` |
| 設計系統與導航複合組件 | `cloview.core.components`（`card`、`stat-card`、`badge`、`section-header`、`callout`、`chip-group`、`month-grid`、`header-bar`、`view-switcher`、`preference-group`、`action-row`、`locale-switcher`）+ `cloview.core.i18n` |
| 工作流、審批與流式複合組件 | `:cloview/task-steps`、`:cloview/approval-banner`、`:cloview/diff-preview`、`:cloview/collapsible-drawer`、`cloview.bridge.plot` / `plot-r`、`cloview.licensing` |

> **完整開發指南與參考：** 請瀏覽線上 **[官方手冊](https://cloyez.github.io/cloview-core/zh-Hant/)**——建議從
> **[快速上手](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-start/)**、
> **[Mode A 與 Mode B 混合開發](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-hybrid/)**、
> **[主題、多語言與介面效能](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-ui-ux/)** 及
> **[組件、主題與宿主副作用參考](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-components/)** 開始閱讀。

## Target Host、操作系統與設計系統選型參考

[![啟動互動式宿主選型器與 AI 提示詞構建器](docs/assets/selector-badge.svg)](https://cloyez.github.io/cloview-core/selector.html)

```mermaid
flowchart TD
  Start["需要支援哪些平台與視覺風格？"] --> WinOnly{"僅面向 Windows 桌面？"}
  WinOnly -- "是 (.NET 10 / Windows 11)" --> WPF["ClojureCLR · WPF (modules/wpf)
預設：內置 WPF Fluent ThemeMode
高階：:design :fluent / :gnome / :modern"]
  WinOnly -- "否：Windows + Linux + macOS" --> CrossLook{"偏好哪種跨平台視覺體系？"}
  CrossLook -- "原生預設或 Web / GitHub Primer 風格" --> JFX["Clojure/JVM · JavaFX (modules/javafx)
預設：JavaFX 原生 Modena
按需選用：:design :modern / :fluent / :gnome 或 :stylesheets"]
  CrossLook -- "Linux / GNOME HIG 優先" --> HIG["現時：JavaFX (:design :gnome + HIG 複合組件)
後續參考宿主：JDK Panama · GTK 4 / Libadwaita (modules/gtk)"]
  Start --> Mobile{"按需選用的功能凍結 AOT / 流動端目標？"}
  Mobile -- "僅按需選用" --> FL["ClojureDart · Flutter (modules/flutter，功能凍結)"]
```

### 各宿主開箱預設主題 vs. 按需選用通用設計系統

每個 Target Host 開箱均保留其底層工具包的原生預設主題；同時 `cloview.core.theme` 提供三套跨宿主通用設計系統（`:fluent`、`:gnome`、`:modern`，均支援 `:light` 與 `:dark` 明暗模式），並為未來的 `:apple` 預留了 `:planned` 槽位：

1. **ClojureCLR · WPF (`modules/wpf`，僅限 Windows)：** 預設自動開啟 `.NET 9 / .NET 10` 官方內置 `PresentationFramework.Fluent` `ThemeMode`（`:fluent? true`，可透過 `:fluent? false` 或 `--no-fluent` 關閉），支援按需切換 `:design :fluent | :gnome | :modern`。
2. **Clojure/JVM · JavaFX (`modules/javafx`，Windows / Linux / macOS)：** 未指定 `:design` 時預設保持純淨的 JavaFX 原生 **`Modena`** 樣式表；可顯式啟用 `:design :fluent | :gnome | :modern`（`:theme :light | :dark`）或傳入自訂 `:stylesheets`。
3. **JDK Panama · GTK 4 + GNOME (`Libadwaita`，`modules/gtk` — 後續規劃)：** 未來的 `:gnome` HIG 參考宿主（在 Libadwaita 架構下改用非 HIG 主題屬於盡力兼容，可能需自行精修）。現時 `:design :gnome` 及配套 HIG 複合組件已可在 JavaFX 與 WPF 上零第三方依賴直接運行。
4. **Apple HIG (`:apple` — 預留規劃)：** 已在 `cloview.core.theme/design-systems` 中預留，供後續專門面向 macOS / iOS 的設計系統擴展使用。

### Target Host × 操作系統 × 設計系統對照矩陣

<table>
  <thead>
    <tr>
      <th>Target Host</th>
      <th>支援操作系統</th>
      <th>開箱預設主題</th>
      <th>通用設計系統 (<code>:design</code>)</th>
      <th>底層技術棧與狀態</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><strong>Clojure/JVM · JavaFX</strong><br/><sub><code>modules/javafx</code></sub></td>
      <td>Windows, Linux, macOS</td>
      <td><strong>原生 <code>Modena</code></strong><br/><sub>(未指定時不覆蓋預設 CSS)</sub></td>
      <td>
        按需選用：<code>:modern</code> (GitHub Primer / AtlantaFX)、<code>:fluent</code>、<code>:gnome</code> (Adwaita HIG) 或自訂 <code>:stylesheets</code>
      </td>
      <td>Clojure 1.12 + <code>cljfx</code> (推薦 BellSoft Liberica Full 21+ LTS)<br/><strong>主力活躍維護</strong></td>
    </tr>
    <tr>
      <td><strong>ClojureCLR · WPF</strong><br/><sub><code>modules/wpf</code></sub></td>
      <td>Windows 10 / 11</td>
      <td><strong>內置 WPF Fluent</strong><br/><sub>(<code>ThemeMode</code>；<code>--no-fluent</code> 可關)</sub></td>
      <td>
        <code>:fluent</code> (預設)，按需選用 <code>:modern</code>、<code>:gnome</code>
      </td>
      <td>ClojureCLR 1.12.6 + <code>CloViewHost</code> (<code>.NET 10</code>，兼容 9/8)<br/><strong>主力活躍維護</strong></td>
    </tr>
    <tr>
      <td><strong>JDK Panama · GTK 4 / GNOME</strong><br/><sub><code>modules/gtk</code></sub></td>
      <td>Linux, Windows, macOS<br/><sub>(分階段：Win -&gt; Linux -&gt; macOS)</sub></td>
      <td><strong>GNOME <code>HIG</code></strong><br/><sub>(原生 <code>Libadwaita</code>)</sub></td>
      <td>
        <code>:gnome</code> (最佳支援)；<code>:modern</code> 與 <code>:fluent</code> 為盡力兼容（可能需應用層微調）
      </td>
      <td>JDK 22+/25 Panama FFM (<code>java-gi</code>) + <code>HostOps</code><br/><strong>後續規劃</strong></td>
    </tr>
    <tr>
      <td><strong>ClojureDart · Flutter</strong><br/><sub><code>modules/flutter</code></sub></td>
      <td>Windows, Linux, macOS, Android, iOS</td>
      <td>Material 3 核心控件適配層</td>
      <td>核心基礎控件與標準 <code>:style</code> 子集（不含桌面擴展控件）</td>
      <td>Flutter &ge; 3.35 + ClojureDart <code>0.9.20261002</code><br/><strong>按需選用，功能凍結</strong></td>
    </tr>
  </tbody>
</table>

### 互動式選型器與 AI 提示詞構建器

支援多維度篩選宿主、即時預覽 `:fluent` / `:gnome` / `:modern` 明暗色板令牌，並一鍵生成可直接複製的 `bb init` 命令、入口程式碼以及多語言 AI 初始化提示詞（**模式一：Vibe-Coding 四問引導式提示詞**；**模式二：高階用家技術棧約束塊**）：

- **瀏覽器線上開啟：** **[啟動互動式宿主選型器與 AI 提示詞構建器](https://cloyez.github.io/cloview-core/selector.html)**
- **本地離線開啟：** 直接用任何瀏覽器開啟倉庫內的 **[`docs/public/selector.html`](docs/public/selector.html)**（零外部網絡請求）
- **快速上手與命令列詳解：** **[快速上手指南](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-start/)**

## 初始化新項目

<a id="requirements"></a>
在 `cloview-core` 檢出目錄中透過 [babashka](https://babashka.org)（未安裝 babashka 時可用 `clojure -M:init`）一鍵生成：

```bash
bb init ../notes-app                                   # 預設：JavaFX + Mode A 同進程 .cljc
bb init ../notes-app --target wpf                      # 以 WPF (ClojureCLR) 作為主開發宿主
bb init ../engine-app --logic backend --backend java   # Mode B：原生 GUI + Java 獨立後台（或 csharp）
bb init ../pro-app --with licensing                    # 啟用離線 ES256 試用與商業授權模組

cd ../notes-app
bb test            # 在 JVM 上高速無頭運行共享業務邏輯測試
bb dev             # 在所選主目標宿主上啟動桌面視窗
bb target:add wpf  # 準備發布時再按需增補第二桌面宿主
```

| 生成路徑 | 說明 |
|---|---|
| `cloview.edn` | 項目清單：應用名稱、`:targets {:primary ... :enabled [...]}`、邏輯模式與啟用模組 |
| `shared/` | 承載 85-90%+ 的應用程式碼：不可變 Store、純事件處理器（`register!`）、副作用、視圖與單測 |
| `javafx/` 或 `wpf/` | 極薄的宿主啟動入口（初始僅生成所選主目標；`wpf/host` 存放 `CloViewHost` C# 宿主） |
| `backend/` | 僅 Mode B 生成：`backend-manifest.json` 及可運行的 `cloview-bridge/1` 後台程式 |
| `bb.edn`, `bb/` | 項目任務腳本（執行 `bb tasks` 查看全部命令，可自由修改） |

> **單一主目標日常開發提示：** 日常迭代請始終只在一個主 GUI 宿主（`javafx` 或 `wpf`）上開發運行，僅在發版前透過 `bb target:add` 啟用第二宿主做構建校驗。完整工具鏈要求、BellSoft Liberica Full JDK / `.NET 10` 配置以及自包含桌面打包方式，詳見 **[快速上手](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-start/)** 與 **[桌面打包與 JDK 合規](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-packaging/)**。

## 標竿案例與作品展示 (Showcase)

配套倉庫 **[cloview-examples]** 採用寬鬆的 **MIT 授權條款** 開源——歡迎在商業或開源軟件中直接複製其中的架構模式或完整模組。

| 應用案例 | 核心能力展示 | 支援宿主 | 程式碼位置 |
|---|---|---|---|
| **Fitness**（Mode A 旗艦） | 五分頁健身追蹤工作台（約 90% 程式碼位於 `shared/`）：帶鍵列表、多選篩選標籤、訓練計劃編排、心率匯入、月曆及 `:ui/native` 肌肉熱力圖/雷達圖，嚴格通過 37 項凍結業務預言檢查 | JavaFX, WPF（+ 凍結 Flutter） | [`apps/fitness`][fitness] (MIT) |
| **Quant**（Mode B + 商業授權） | 量化模擬工作台：單文件 Java JSON-RPC 2.0 後台進程（`$/progress`、`$/stream` 蒙特卡洛分批流與取消）+ 3 次計次免費試用與離線 ES256 金鑰解鎖（`cloview.licensing`） | JavaFX, WPF（+ 凍結 Flutter） | [`apps/quant`][quant] (MIT) |
| **Analytics**（多語言視覺化工作台） | 支援運行期熱切換 **R**（`ggplot2` + `plotly`）、**Scicloj**（`Kindly` Vega-Lite + Java2D）與 **Python 3** 三套後台進程（`:backend/stop` 單進程紀律），涵蓋 Tier 1 60-120 fps `:ui/interactive-plot` 框選迴歸聯動與 Tier 2 `:ui/webview` 雙向互動島 | JavaFX, WPF | [`apps/analytics`][analytics] (MIT) |
| **Fund**（量化信號與多圖同步） | 零未來函數 8 步基金/ETF 信號引擎（支援 **Scicloj**、**R**、**Python 3** 切換），實現 **3 子圖橫軸日期區間同步縮放**（對齊 `coordmap` 的 `:ui/interactive-plot` + 三行共享橫軸 `:ui/webview`）、多源基金/ETF 數據抓取（Eastmoney/DayFund/`fundgz`/Yahoo/Stooq）與 CSV 數據管理台 | JavaFX, WPF | [`apps/fund`][fund] (MIT) |
| **NetLedger**（Go Mode B + 工作流複合組件） | 域名級端雲網絡流量台賬：零 CGO Go 1.22+ `netledgerd` JSON-RPC 2.0 後台守護進程，結合 `cloview.core.stream` 即時日誌檢視、多步驟任務追蹤、差異審閱與原生多語言切換 | JavaFX, WPF | [`apps/netledger`][netledger] (MIT) |
| **Greeter** | 最小完整示例 + 覆蓋全部規範標籤的 Kitchen Sink 冒煙基準 | JavaFX, WPF（+ 凍結 Flutter） | [`examples/greeter`](examples/greeter) (EPL-2.0 OR GPL-2.0-or-later) |

用 cloview 開發了自己的桌面軟件？歡迎提交至社群畫廊 [`cloview-examples/showcase/`](https://github.com/echojustus/cloview-examples/tree/main/showcase)。

## 文件導航

完整三語官方手冊已發布於 **[cloyez.github.io/cloview-core/zh-Hant/](https://cloyez.github.io/cloview-core/zh-Hant/)**（[English](https://cloyez.github.io/cloview-core/) · [繁體中文](https://cloyez.github.io/cloview-core/zh-Hant/) · [简体中文](https://cloyez.github.io/cloview-core/zh-Hans/)），並配備五語種 **[支援頁面](https://cloyez.github.io/_sites/cloview/zh-Hant/)**。

| 指南 / 技術參考 | 線上官方手冊 | 倉庫源文件 |
|---|---|---|
| **快速上手**（宿主選型、環境要求、`bb init`、運行與測試） | [指南 -> 快速上手](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-start/) | [`docs/01.Guide/10.getting-started.zh-Hant.md`](docs/01.Guide/10.getting-started.zh-Hant.md) |
| **Mode A 與 Mode B 混合開發**（同進程邏輯 vs R、Python、Go、Java、C# JSON-RPC 2.0 工作進程） | [指南 -> 混合架構](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-hybrid/) | [`docs/01.Guide/20.hybrid-mode-a-and-b.zh-Hant.md`](docs/01.Guide/20.hybrid-mode-a-and-b.zh-Hant.md) |
| **主題、多語言與介面效能**（`:fluent`/`:gnome`/`:modern`、`cloview.core.i18n`、`memo-view` `O(1)`、120 Hz） | [指南 -> 主題與效能](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-ui-ux/) | [`docs/01.Guide/30.themes-i18n-and-perf.zh-Hant.md`](docs/01.Guide/30.themes-i18n-and-perf.zh-Hant.md) |
| **桌面打包與 JDK 合規**（`jpackage`、`:liberica-full`、`:oracle-jdk` 守衛、WPF `.NET` 分發） | [指南 -> 打包與合規](https://cloyez.github.io/cloview-core/zh-Hant/pages/guide-packaging/) | [`docs/01.Guide/40.packaging-and-jdk.zh-Hant.md`](docs/01.Guide/40.packaging-and-jdk.zh-Hant.md) |
| **核心架構**（不可變 Store、純視圖樹、樣式歸一化、JavaFX `cljfx` vs WPF `HostOps`） | [參考 -> 核心架構](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-architecture/) | [`docs/02.Reference/10.architecture.zh-Hant.md`](docs/02.Reference/10.architecture.zh-Hant.md) |
| **組件、主題與宿主副作用**（核心基礎控件、桌面擴展控件、16 款複合組件、`:fx` 副作用） | [參考 -> 組件目錄](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-components/) | [`docs/02.Reference/20.components.zh-Hant.md`](docs/02.Reference/20.components.zh-Hant.md) |
| **多語言橋接協議 (`cloview.bridge`)**（`backend-manifest.json`、NDJSON JSON-RPC 2.0、流式幀與二進位幀） | [參考 -> 橋接協議](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-bridge/) | [`docs/02.Reference/30.polyglot-bridge.zh-Hant.md`](docs/02.Reference/30.polyglot-bridge.zh-Hant.md) |
| **互動圖表、WebView 與流式管線**（`cloview.bridge.plot`、`coordmap`、`window.cloview`、`cloview.core.stream`） | [參考 -> 圖表與流式](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-plots-stream/) | [`docs/02.Reference/40.plots-webview-stream.zh-Hant.md`](docs/02.Reference/40.plots-webview-stream.zh-Hant.md) |
| **離線商業授權 (`cloview.licensing`)**（ES256 金鑰格式、裝置指紋碼、計次試用、簽發 CLI） | [參考 -> 離線授權](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-licensing/) | [`docs/02.Reference/50.licensing.zh-Hant.md`](docs/02.Reference/50.licensing.zh-Hant.md) |
| **Flutter 凍結目標參考**（按需選用的功能凍結 ClojureDart 宿主、靜態檢查守衛與命令） | [參考 -> Flutter 目標](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-flutter/) | [`docs/02.Reference/60.flutter-baseline.zh-Hant.md`](docs/02.Reference/60.flutter-baseline.zh-Hant.md) |
| **互動式宿主選型器與 AI 提示詞構建器**（支援線上與單文件離線使用） | [宿主選型器](https://cloyez.github.io/cloview-core/selector.html) | [`docs/public/selector.html`](docs/public/selector.html) |
| **Windows 驗證套件與歷史工程檔案**（桌面驗證指南及歷次設計決策歸檔） | — | [`VERIFY_ON_WINDOWS.md`](VERIFY_ON_WINDOWS.md) · [`history/README.md`](history/README.md) |

## 倉庫目錄結構

```
cloview-core/
├── deps.edn  bb.edn          JVM 別名與 babashka 任務定義（運行 bb tasks 查看全部）
├── modules/
│   ├── core/       .cljc     tree, store, reconcile (HostOps + 帶鍵調和器 + MockHostOps),
│   │                         style, theme, color, components, i18n, stream, plot, order, memo, text
│   ├── fx/         .cljc     JVM 與 CLR（+ 凍結 Dart）副作用執行器、CSV/JSON 編解碼、區域網同步
│   ├── javafx/     .clj      cljfx 轉換、自訂生命週期、主題 CSS、plot_canvas、webview、markdown、jpackage
│   ├── wpf/        .cljr     WPF HostOps、Dispatcher、GIF、plot_canvas、WebView2、markdown、應用外殼
│   │   └── host-template/    CloViewHost.csproj + Program.cs ([STAThread] C# 宿主模板)
│   ├── flutter/    .cljd     Flutter 適配層與外殼（按需選用，功能凍結）
│   ├── bridge/     .cljc     Mode B：協議、清單、客戶端、進程啟動器、loopback、plot 與 plot-r
│   │   └── backends/         參考後台實現：Java、C#、R（+ Dart）
│   └── licensing/  .cljc     功能門禁、計次試用、ES256 授權金鑰校驗、裝置碼、解鎖對話框
│       └── tool/             開發者金鑰簽發工具（keygen / issue / inspect），僅運行於 JVM
├── starter/                  bb init 項目生成器與工程模板
├── examples/greeter/         最小冒煙應用 + 全標籤 Kitchen Sink（JavaFX、WPF 及凍結 Flutter）
├── verify/                   run-windows-checks.ps1、static_check.clj、跨平台測試運行器、bb 任務
├── support/                  五語種靜態支援頁面生成器（cloyez.github.io/_sites/cloview/）
├── docs/                     三語 clogem-press 官方手冊站點（site.edn、content/、assets/、public/）
├── history/                  歷史工程決策記錄、可行性研究與主題檔案歸檔
├── ops/                      本地驗證工單、結果歸檔器、CI 匯總與會話引導提示詞
├── CLAUDE.md  AGENTS.md      面向 Claude Code 與本地執行代理的協作契約
├── LICENSE                   EPL-2.0（含 GPL-2.0-or-later 次級授權 Exhibit A 聲明）
└── VERIFY_ON_WINDOWS.md
```

## 開源授權條款 (License)

© 2026 EchoJustus (Jiapeng Ji)

`cloview-core` 整體採用 [Eclipse Public License 2.0](LICENSE) 授權，並指定 **GNU General Public License 第 2 版或（由你選擇的）任何更高版本作為次級授權條款（Secondary License）**。以 SPDX 標識表示為：`EPL-2.0 OR GPL-2.0-or-later`（法律效力以英文 [`LICENSE`](LICENSE) 原文為準）。[`LICENSE`](LICENSE) 末尾已填妥的 Exhibit A 次級授權聲明原文如下：

> "This Source Code may also be made available under the following Secondary Licenses
> when the conditions for such availability set forth in the Eclipse Public License,
> v. 2.0 are satisfied: GNU General Public License as published by the Free Software
> Foundation, either version 2 of the License, or (at your option) any later version."

框架中的 Clojure、PowerShell、Python 與 SVG 源文件均帶有 `SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later` 標識；`bb init` 複製到新項目中的模板文件（工程模板、WPF 宿主模板與參考後台）同樣受該授權條款管轄，僅省略單文件頭註釋。此安排遵循 Clojure 生態慣例（與 Leiningen 生成的 EPL-2.0 Exhibit A 聲明一致，但未額外附加 GNU Classpath Exception）。

兩條授權路徑簡述（僅供工程理解，不構成法律意見）：

- **商業閉源軟件（預設走 EPL-2.0）：** EPL-2.0 屬於文件級弱傳染（weak copyleft）條款——你自行編寫的業務程式碼文件可保持完全閉源並採用任何商業授權。分發應用時，只需將所使用的 `cloview-core` 文件（連同你對這些框架文件所作的修改）繼續以 EPL-2.0 提供原碼獲取途徑並加以說明（EPL-2.0 §3.1）；每位貢獻者同時授予明確的專利許可。注意：`bb init` 由模板生成的文件屬於 `cloview-core` 模板文件的修改副本，適用同一規則。
- **GPL 開源項目（走次級授權條款）：** 純 EPL 與 GPL 並不直接兼容；憑藉 Exhibit A 聲明，當 `cloview-core` 與 GPL 授權程式碼組合分發時，可按 GPL v2 或更高版本分發（EPL-2.0 §3.2 與 Exhibit A）。需留意 Clojure 各運行時本身（Clojure、ClojureCLR、ClojureDart）採用 EPL-1.0，FSF 認為其與 GPL 不兼容，本聲明未額外增設跨運行時連結豁免。

示例應用與社群作品庫位於獨立的 [cloview-examples] 倉庫並採用 **MIT 授權條款**，僅覆蓋該倉庫自身程式碼，可自由複製與商用。

---

## 參與貢獻與驗證

### 開發與自測 `cloview-core`

```bash
clj -M:test                          # JVM 單測：可移植核心套件、金鑰工具、初始化器、cljfx 與 static_check
clj -M:static-check                  # 5 遍跨平台符號/參數個數、架構邊界與可移植性靜態檢查
clj -M:smoke-javafx                  # JavaFX 離屏冒煙 -> verify/out/03-jvm-cljfx-smoke.json
clj -M:run-javafx                    # 在 JavaFX 上互動運行 Greeter + 全控件 Kitchen Sink
clj -M:license keygen --kid 2026-1   # 生成離線授權簽名金鑰對
bb docs:doctor                       # 檢查三語 clogem-press 官方手冊站點
bb docs:build                        # 構建官方手冊站點至 dist-docs/
bb support-page && bb test:support-page
```

安裝 babashka 後可透過 `bb tasks` 調用 `bb test:clr`、`bb smoke:wpf` 與 `bb run:wpf`。在 Windows 上運行完整桌面驗證套件：

```powershell
powershell -ExecutionPolicy Bypass -File .\verify\run-windows-checks.ps1 -SkipFlutter
```

### 面向維護者與 AI 編碼會話的倉庫準則

Claude Code 會話請先閱讀 [`CLAUDE.md`](CLAUDE.md)；執行驗證工單的本地代理請閱讀 [`AGENTS.md`](AGENTS.md)。歷史協作規範、架構決策記錄與 Windows 實機驗證報告歸檔於 [`history/README.md`](history/README.md)。

- **跨宿主可移植性紅線（[核心架構參考](https://cloyez.github.io/cloview-core/zh-Hant/pages/ref-architecture/)）：** 禁止對字面量期望值使用 `compare-and-set!`（改用 `swap-vals!`）、字串排序統一走 `cloview.core.order`、UI 與 JSON 中禁止直接對浮點數調 `str`、ASCII 識別符大小寫轉換走 `cloview.core.text`、`.cljr` 中禁止對值類型 `struct` 局部變量加類型提示。共享核心模組（`core`、`fx`、`flutter`、`bridge`、`licensing`）、`starter/templates` 與 `examples/greeter` 亦須遵守 ClojureDart 符號白名單與讀取器條件分支約束（`verify/cljd/cljd-publics.edn`）。
- **每次改動必須保持全綠：** `clj -M:test`、`clj -M:static-check` 與 `clj -M:smoke-javafx`（Windows 下外加 `bb test:clr` 與 `bb smoke:wpf`；修改公共模組 API 時須同步確認 `cloview-examples` 全綠）。
- **刻意區分的雙倉授權邊界：** `cloview-core` 為 `EPL-2.0 OR GPL-2.0-or-later`；`cloview-examples` 為純 `MIT`。切勿將 EPL/GPL 文件頭拷入 `cloview-examples`，亦不要合併兩倉授權條款。

[cloview-examples]: https://github.com/echojustus/cloview-examples
[fitness]: https://github.com/echojustus/cloview-examples/tree/main/apps/fitness
[quant]: https://github.com/echojustus/cloview-examples/tree/main/apps/quant
[analytics]: https://github.com/echojustus/cloview-examples/tree/main/apps/analytics
[fund]: https://github.com/echojustus/cloview-examples/tree/main/apps/fund
[netledger]: https://github.com/echojustus/cloview-examples/tree/main/apps/netledger
