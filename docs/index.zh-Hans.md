---
home: true
title: cloview
heroText: cloview
tagline: "用 Clojure 以纯数据编写一次应用，在 JVM JavaFX 与 CLR WPF 上作为真正的非 Chromium 原生桌面软件运行。"
actionText: "快速开始 ->"
actionLink: /pages/guide-start/
postList: none
hideRightBar: true
features:
  - title: "双原生桌面宿主（40-220 MB 内存）"
    details: "将纯 .cljc Hiccup 数据直接渲染为操作系统原生控件，支持 Clojure/JVM JavaFX（Windows、macOS、Linux）与 ClojureCLR WPF（Windows 10/11 .NET 10），常规界面零浏览器捆绑。"
    link: /pages/guide-start/
  - title: "Mode A 同进程与 Mode B 多语言桥接"
    details: "业务逻辑既可在 JVM/CLR 同进程运行（Mode A），也可通过 cloview-bridge/1 JSON-RPC 2.0 驱动 Scicloj、R、Python、Go、Java 或 C# 独立工作进程，支持流式回传与取消。"
    link: /pages/guide-hybrid/
  - title: "通用设计系统、多语言、图表与流式视图"
    details: "内置 :fluent、:gnome、:modern 明暗设计系统、BCP 47 原生多语言、O(1) memo-view 120 Hz 高刷管线、Tier 1 60-120 fps 同步交互画布、Tier 2 WebView 孤岛与数据面流式视图。"
    link: /pages/ref-components/
  - title: "自包含桌面打包与离线 ES256 授权"
    details: "搭配 BellSoft Liberica Full JDK 21+ LTS 通过 jpackage 封装免装 JVM 的独立应用镜像，支持 Windows 原生 CloViewHost 分发及离线 ECDSA P-256 计次试用与密钥解锁。"
    link: /pages/guide-packaging/
---

## 桌面宿主战略概览：用谁的资源，去换谁的效率？

不同桌面技术栈并无绝对优劣，本质上是在研发速度、系统覆盖、常驻内存与企业内网合规之间做出不同取舍：

| 目标宿主 | 运行时与工具包 | 支持系统 | 典型常驻内存 | 核心战略定位 |
| --- | --- | --- | --- | --- |
| **JVM · JavaFX** (`modules/javafx`) | Clojure 1.12 + `cljfx`（推荐 Liberica Full JDK 21+ LTS） | Windows, macOS, Linux | **100-220 MB** | 跨平台桌面交付 + 同进程直连 JVM / Scicloj 算力生态 + `jpackage` 自包含分发 |
| **CLR · WPF** (`modules/wpf`) | ClojureCLR 1.12.6 + `CloViewHost`（`.NET 10`，兼容 9/8） | Windows 10 / 11 | **40-120 MB** | 亚秒级冷启动、DirectX / ClearType 原生字体、Win32/COM/Excel 互操作，以及禁装 JVM 的政企与金融内网 |
| **Electron** *（对照基线）* | Chromium + Node.js | Windows, macOS, Linux | 200-500+ MB | 全天候驻留的大型核心生产力中枢、强依赖完整 Web CSS/DOM 生态或与 Web SaaS 共享前端代码 |

![Chromium 与非 Chromium 原生桌面宿主取舍矩阵](/assets/tradeoff-chromium-vs-native-zh-hans.svg)

![JavaFX 与 WPF 战略定位矩阵及五维评分卡](/assets/tradeoff-javafx-vs-wpf-zh-hans.svg)

> [!TIP]
> **交互式宿主选型器与 AI 提示词构建器**
>
> 前往 **[宿主选型器](/selector.html)** 实时对比宿主权衡、预览 `:fluent` / `:gnome` / `:modern` 明暗色板令牌，并一键复制 `bb init` 命令与多语种 AI 初始化提示词。

## 60 秒快速上手

在 `cloview-core` 检出目录中通过 [Babashka](https://babashka.org/)（`bb`）或直接使用 `clojure -M:init` 生成新项目：

```bash
# 1. 初始化桌面项目（默认 JavaFX + Mode A；也可传入 --target wpf 或 --logic backend）
bb init ../notes-app
# Mode B 多语言后台 + 离线 ES256 授权示例：
# bb init ../quant-desk --target javafx --logic backend --backend java --with licensing

# 2. 运行高速无头单测并启动原生桌面窗口
cd ../notes-app
bb test
bb dev

# 3. 发版前按需增补第二桌面宿主
bb target:add wpf
```

在 `shared/src/<app>/core.cljc` 中，所有界面视图皆为纯 Clojure 数据：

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

欢迎继续查阅 **[开发指南](/pages/guide-catalogue/)**、**[技术参考](/pages/ref-catalogue/)**、MIT 协议开源的完整实战应用仓库 **[cloview-examples](https://github.com/EchoJustus/cloview-examples)**（`fitness`、`quant`、`analytics`、`fund`、`netledger`）以及 **[支持与帮助页面](https://cloyez.github.io/_sites/cloview/)**。
