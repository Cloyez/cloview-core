# cloview-core

**用 Clojure 以纯数据编写一次应用，作为真正的原生桌面软件运行。**

[English](README.md) | [繁體中文](README.zh-Hant.md) | **简体中文**

cloview 是一套使用 `.cljc` 编写的声明式桌面 UI 与应用架构层：常规界面直接渲染为操作系统底层工具包原生控件，无需捆绑庞大的浏览器内核。本仓库 **cloview-core** 是框架核心，包含各宿主适配器、通用设计系统、跨语言后台进程桥接（Mode B）、离线加密授权以及 `bb init` 项目脚手架。可直接运行的完整参考应用与社区作品展位于配套的 MIT 协议仓库 [cloview-examples]。

| 宿主目标 (Host) | 语言运行时 | 原生 UI 技术栈 | 核心模块 |
|---|---|---|---|
| JVM · JavaFX | Clojure 1.12 | JavaFX，基于 [cljfx](https://github.com/cljfx/cljfx)（Windows、macOS、Linux） | `modules/javafx` |
| CLR · WPF | ClojureCLR 1.12.6 | 基于 `.NET 10` 的 WPF（Windows 10 / 11） | `modules/wpf` |

**按需启用、特性冻结的目标 — Flutter (ClojureDart)：** `modules/flutter` 完整保留了 V1 对齐基线（`core`、`fx`、桌面端 `bridge`、`licensing`、`bb init --target flutter` 以及 `greeter`、`fitness`、`quant`），并在 `main` 分支保持全绿；Stage 3+ 的活跃演进聚焦于 **JVM (JavaFX)** 与 **CLR (WPF)** 双桌面宿主。背景说明与运行命令见 [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md)。

## 桌面技术栈战略权衡：为什么是 Cloview，以及如何选型 Target Host？

Electron、WPF 与 JavaFX 并非“优劣之分”，它们本质上是在用不同的方式回答同一道资源配置命题——**“用谁的资源，去换谁的效率”**：

- **Electron (Chromium + Node.js)** 用终端用户的内存、磁盘与笔记本续航，换取极致的研发起步速度、无上限的 Web 视觉表现力与跨渠道代码复用红利。
- **WPF (`.NET` / ClojureCLR)** 用放弃 macOS 与 Linux 覆盖，换取 Windows 平台极致的原生集成度、亚秒级冷启动、极低的常驻内存（`40-120 MB`）以及免装 JVM 的企业内网合规准入。
- **JavaFX (`JVM` / `cljfx`)** 居于战略中位：在不捆绑完整浏览器的前提下提供覆盖 Windows、Linux 与 macOS 的跨平台交付（`100-220 MB` 内存），并直接坐拥完整的 JVM 与数据科学算力生态。

在动手写第一行代码前，每一个桌面工具开发者都需要依次回答两个架构选型问题。

### 决策一：Chromium (`Electron`) vs. 非 Chromium 原生宿主 (`Cloview`)

#### 张力 1 — 开发者视角：首日研发速度 vs. 复杂度拐点落在哪里

- **Electron 的难度拐点出现在中后期，痛苦集中在“工程外围”。** 在项目起步阶段，HTML/CSS（`Flexbox`、`Grid`、`Tailwind`）、Chrome DevTools 热重载以及大模型对 Web 前端断层领先的一次生成通过率几乎无可匹敌。但随着软件复杂度上升，痛点迅速向工程外围聚集：多平台安装包与证书签名、主进程与渲染进程异步 IPC 序列化拆包、原生 C/C++ 插件编译（`node-gyp` / N-API）、高频跟随 Chromium 修复安全漏洞（CVE），以及多窗口内存泄漏治理。
- **传统原生框架（WPF / JavaFX）则把痛苦前置在“UI 表达本身”。** 同进程直调系统 API 与本地算力极为顺畅，但为了写出网页三行 CSS 就能实现的圆角卡片、悬停过渡或高刷跟手体验，往往要对抗厚重的 XAML `ControlTemplate` 样板代码或 JavaFX `-fx-*` CSS 子集、`Skin` 重写与默认 60 Hz 脉冲锁帧。**Cloview 的核心价值正是抹平这层原生 UI 表达税**：开发者只写一套纯 `.cljc` Hiccup 数据树，框架自动映射至内置 `:fluent` / `:gnome` / `:modern` 设计系统、`120 Hz` 脉冲帧率与 `O(1)` `memo-view` 子树短路管线。

#### 张力 2 — 用户视角：高净值核心生产力工具 vs. `40-200 MB` 单一工具悖论

- **用户乐意为全天候核心生产力中枢分配内存。** 对于知识工作者每天重度驻留的核心工作台——例如 **Google Antigravity**、**Claude**、**VS Code**、**GitHub Desktop**、**RemNote**——付出 `300-800+ MB` 内存完全物有所值，Chromium 独立 GPU 合成线程在 120 Hz 高刷屏上的丝滑质感也确实讨喜。
- **但没有任何用户希望自己的电脑同时被 5-8 个 Electron 辅助小工具吃空内存。** 审视一下当代重度用户的真实桌面基线：后台常驻 **Google Antigravity**，至少同时运行 **2 套大型创作或研发套件**（Adobe 家族 / Visual Studio / JetBrains），开启 **50+ 标签页的 Chrome**，常驻 **2 个以上基于 Electron 的即时通讯软件**（如 Slack、WeChat、Telegram），再加上日常的日程、笔记、会议与办公文档软件。而一个空白的 Windows x64 Electron 应用仅底座就接近 ~385 MB 磁盘占用与 ~279 MB 进程内存（[公开基准实测](https://github.com/Elanis/web-to-desktop-framework-comparison)）。
- **由此导出的反直觉产品定律：** 对于**功能专一、领域聚焦、非全天候高频驻留的应用**，在满足同等业务功能的前提下，用户潜意识里的隐含诉求其实是——*这个软件能不能不要是一个占用 200+ MB 硬盘、哪怕空闲挂着也 200-500 MB 内存起步的庞然大物？* 将常驻内存控制在 **`40-200 MB`** 区间内，正是消除用户安装与留存心理阻力的“无感舒适区”。

![Chromium 与非 Chromium 原生桌面宿主取舍矩阵](docs/assets/tradeoff-chromium-vs-native-zh-hans.svg)

> [!IMPORTANT]
> **取舍结论 1 — 应该选 Electron，还是进入非 Chromium 原生路线？**
>
> **满足以下任意一条时，毫无疑问选择 Electron：**
> 1. 强依赖海量现成 Web 前端组件库，或核心卖点在于极致自由的现代 Web 视觉动效、以及 Web SaaS 与桌面端共享前端代码；
> 2. 团队与个人的长期技术积累集中在 Web 前端生态，且未来无意深入涉足 Java/JVM、C#/.NET 或原生桌面开发；
> 3. 交付对象并非真实留存用户（例如课程设计、短期视觉交互原型或内部演示 Release），且接收方对安装包体积不敏感（仅需留意作业提交平台或邮箱的附件体积上限）。
>
> **反之，若上述三条均不成立，则必须直面用户内存预算带来的战略压力：** 在技术选型阶段就需要诚实评估——你的应用功能频次（乃至品牌号召力）是否有资格在用户已挂满 Antigravity、Adobe/Visual Studio、50+ Chrome 标签页与 2+ 即时通讯软件的电脑上再索取 `200-500 MB` 内存？若答案是否定的，以 **`40-200 MB`** 的原生形态交付同等能力，就是直接切中用户容忍区间的差异化竞争力。

---

### 决策二：不选 Chromium 之后 — `Clojure/JVM · JavaFX` 还是 `ClojureCLR · WPF`？

跨出 Chromium 体系意味着主动接受受限的 UI 样式自由度（不再追求花哨的网页级消费动效，而是**聚焦业务结果、高信息密度与领域方法的可靠交付**）。在此前提下，进一步选型取决于跨平台范围、内网合规环境与既有语言生态相容性。

| 评估维度 | Electron (Chromium + Node.js) | WPF (`.NET 10` / ClojureCLR) | JavaFX (`JVM 21+` / `cljfx`) |
|---|---|---|---|
| **研发体验 · UI 表达** | 完整 HTML/CSS（`Flexbox` / `Grid` / Web 生态）；DevTools + HMR 极快 | 原生 XAML 模板较重；Cloview 将 `.cljc` 数据直连 `.NET 10` 内置 Fluent `ThemeMode` 与 `:design` 令牌 | 原生 `-fx-*` CSS 子集受限；Cloview 将 `.cljc` 数据映射至原生 `Modena` 或 `:modern` / `:fluent` / `:gnome` |
| **研发体验 · 系统与算力互操作** | 主进程/渲染进程异步 IPC 拆包 + `node-gyp` / N-API 原生插件编译门槛高 | 同进程零拷贝直调 `.NET`、Win32、COM/Excel、`System.IO` + Cloview Mode B 进程桥接 | 同进程零拷贝直调 JVM / Scicloj 算力生态 + Cloview Mode B 进程桥接 |
| **研发体验 · AI 与 Vibe-Coding** | 原始 Web UI 生成率最高，但需自行搭建 IPC、绘图画布与桌面工程外围 | 静态符号与参数校验（`clj -M:static-check`）+ 开箱即用 Mode B、联动图表、`WebView2` 与 ES256 授权 | 同一套 `.cljc` 词表校验（`clj -M:static-check`）+ 开箱即用 Mode B、联动图表、`WebView` 与 ES256 授权 |
| **用户体验 · 安装包与冷启动** | 安装包 `150-385 MB`；多进程冷启动 | `5-75 MB`（依赖系统 `.NET` 至自包含发布）；冷启动 `< 1 秒` | `jpackage` 自包含运行时约 `60-130 MB`；冷启动 `1-2.5 秒` |
| **用户体验 · 空闲/典型常驻内存** | `200-500+ MB` 起步（随渲染与辅助进程增长） | **`40-120 MB`**（Windows 下最低常驻开销） | **`100-220 MB`**（稳定可控的 JVM 工作集） |
| **用户体验 · 高刷跟手度与输入法** | 独立 GPU 合成线程原生跑满 120 Hz；多语言输入法开箱即用 | DirectX / Milcore 原生渲染，ClearType 字体锐利，Windows 中文输入法严丝合缝 | Cloview 默认解锁 `120 Hz` 脉冲 + `O(1)` `memo-view` + 原生 Canvas 交互图表叠层 |
| **组织与商业 · 生态复用 ROI** | Web 人才供给最大；可直接复用 Web SaaS 组件 | 复用 `.NET` / C# 企业资产 + ~85-90% Cloview `.cljc` 跨宿主共享代码 | 复用 JVM / Scicloj 资产 + ~85-90% Cloview `.cljc` 跨 Windows/macOS/Linux 共享代码 |
| **组织与商业 · 内网合规与审计** | 需高频跟进 Chromium 安全补丁，内网分发包体偏大 | **零 JVM 的 Windows 原生 `.NET` 应用** — 在严禁私装 JVM 的政企与金融内网免额外白名单审批 | 推荐搭配 **BellSoft Liberica Full JDK 21+ LTS**（`GPLv2+CE`，内置 OpenJFX）与 `jpackage` 自包含打包，规避终端装 JVM 与 Oracle 商业审计风险 |

#### 决定 `JavaFX` 与 `WPF` 走向的三股现实力量

1. **Windows 原生质感与“沉默的 .NET 企业/金融桌面场景”（`ClojureCLR · WPF`）：** 常驻内存仅 `40-120 MB`、冷启动不到 1 秒、默认启用 `.NET 9 / .NET 10` 官方内置 Fluent `ThemeMode`，并能同进程零拷贝调用 `.NET`、Win32、COM/Excel 与高速 `System.IO`。更重要的是，在大量**金融、量化交易、贸易、制造业及大型企业 Windows 办公环境中，出于 IT 安全管控或对 Oracle 商用 Java 授权审计的顾虑，员工终端严禁私自安装独立 JVM**——依托系统级 `.NET` 的 WPF 原生程序在这些场景下拥有最低的落地阻力。
2. **跨平台桌面交付与 JVM 算力生态（`Clojure/JVM · JavaFX`）：** 一套代码覆盖 **Windows、Linux 与 macOS**（`100-220 MB` 内存，`60-130 MB` `jpackage` 自包含包），天然衔接 Java 与 Scicloj 数据科学生态。**JDK 选型与合规建议：** 选用 JavaFX 时，推荐使用 **BellSoft Liberica Full JDK（建议 21+ LTS 版本）**——该发行版基于开源 `GPLv2+CE` 协议，出厂即完整内置与 JDK 版本严格对齐的 LTS OpenJFX 模块（含 `javafx.controls`、`javafx.web`、`jdk.jsobject`）——并通过 `jpackage` 构建自包含运行时镜像分发，既无需终端用户安装 JVM，也彻底杜绝 Oracle 商业 Java 审计风险。
3. **Vibe-Coding 与既有代码快速产品化红利（双端共享核心优势）：** 两个宿主均已配备完全跑通的实战参考案例（`Fitness`、`Quant`、`Analytics`、`Fund`）、持续维护的高阶组件、`bb init` 工程模板与现成的桌面工程底座——无论是 **R、Python、Scicloj、Java 还是 .NET** 编写的既有业务算法或实验脚本，都可以通过 **Mode B** 标准进程桥接直接集成，免去从零造轮子折腾进程通信、多图同步缩放交互图、双向 `WebView`、离线授权、以及后续 Stage 4 的混合 Markdown+HTML 阅读器、高频流式视图（`:ui/stream-view`）与多状态任务进度视图（`:cloview/task-steps`）。

![JavaFX 与 WPF 战略定位矩阵及五维评分卡](docs/assets/tradeoff-javafx-vs-wpf-zh-hans.svg)

> [!TIP]
> **取舍结论 2 — `JavaFX` 与 `WPF` 最终怎么选？（切忌前期过度纠结）**
>
> - **强烈要求跨平台（`Windows + Linux + macOS`）** -> 选择 **`Clojure/JVM · JavaFX`**（推荐使用 **BellSoft Liberica Full JDK 21+ LTS**，配合内置 `:liberica-full` 零 EA 依赖别名、`bb package:javafx` 自包含私有运行时打包，以及按需可选的 `:oracle-jdk` `:ignore` / `:warn` / `:forbid-commercial` / `:forbid` 运行期合规守卫）。
> - **跨平台不重要、只要 Windows 能高质量跑起来即可（尤其是企业内网、金融/交易台等禁装独立 JVM 的 Windows 场景）** -> 优先选择 **`ClojureCLR · WPF`**。
> - **对操作系统范围与视觉细节均无强约束** -> 直接选择你更熟悉的底层宿主生态（**Java / JVM** 或 **C# / .NET CLR**）。
> - **最重要的是不必在起步时纠结：**Cloview 应用约 85-90% 的代码都是纯 `.cljc` 数据与纯函数，先选任一宿主把业务逻辑搭出可交互 Demo 跑起来看体感；后续切换或增补另一端（`bb target:add wpf` 或 `bb target:add javafx`）只需几分钟，代价极低。

## 适用人群与场景

1. **一人公司与独立开发者**：没有专职 Web 前端团队，但希望以单人精力交付质感扎实的原生桌面产品。
2. **各领域专业人士、研究者与学习者**：为自身业务打造专业工作台、内部增效工具、量化投研终端或本地 AI 知识库软件。
3. **多语言重业务逻辑桌面软件**：核心计算、统计绘图或模型推理沉淀在 Clojure / Scicloj、R、Python、Java 或 C#/.NET 中，同时要求桌面端具备轻量、灵敏的原生交互体验。

## 设计哲学

- **一套声明式前端，多端原生执行。** 视图只是返回 Hiccup 数据的纯 `.cljc` 函数，由各宿主直接渲染为真实原生控件。
- **留好逃生舱，而非画地为牢。** 当通用标签无法满足定制绘制时，可通过 `:ui/native`、`:ui/interactive-plot`（60-120 fps 原生画布交互叠层）与 `:ui/webview`（`window.cloview` 双向桥接孤岛）无缝下沉。
- **务实的语义等价。** 各宿主保持完全一致的状态机、弹性布局规则（`effective-grow`）与事件语义，同时尊重各操作系统的原生字体、控件度量与交互直觉，不强求像素级克隆。
- **原生适配 AI 辅助开发。** 标签词表（`cloview.core.tree/all-tags`）、事件向量与副作用映射全部是可内省的数据，在打开 GUI 窗口前即可通过 `clj -M:static-check` 完成跨平台符号与参数静态校验。
- **业务逻辑放在最合适的位置。** 默认在同进程 `.cljc` 中运行（Mode A），也可通过 JSON-RPC 2.0 标准输入输出驱动任意语言编写的独立工作进程（[Mode B](docs/POLYGLOT_BACKEND_ARCHITECTURE.md)）。

## 快速导览 (Quick Tour)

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

| 组件层级 | 代表标签与模块 |
|---|---|
| 布局容器 (`v1-tags`) | `:ui/column`、`:ui/row`、`:ui/grid`（支持 `{:fr w}` 比例列）、`:ui/wrap`、`:ui/scroll`、`:ui/box`、`:ui/align`、`:ui/spacer` |
| 基础控件与外壳 (`v1-tags`) | `:ui/text`、`:ui/button`（含 `:variant`）、`:ui/text-input`、`:ui/checkbox`、`:ui/switch`、`:ui/toggle`、`:ui/select`、`:ui/image`（含 `:on-error`）、`:ui/split-view`、`:ui/tabs` / `:ui/tab`、`:ui/modal`、`:ui/native` |
| 桌面扩展控件 (`desktop-tags`) | `:ui/progress`、`:ui/slider`、`:ui/divider`、`:ui/text-area`、`:ui/interactive-plot`（Tier 1 60-120 fps 原生画布）、`:ui/webview`（Tier 2 `window.cloview`） |
| 设计系统、图表与授权复合组件 | `cloview.core.components`（`card`、`stat-card`、`badge`、`callout`、`chip-group`、`month-grid`、`header-bar`、`view-switcher`、`preference-group`、`action-row`）、`cloview.bridge.plot` / `plot-r`、`cloview.licensing` |
| Stage 4 预留进阶组件 *(规划中)* | `:ui/markdown-view`（混合 Markdown+HTML 高保真视图）、`:ui/stream-view` + `cloview.core.stream`、`:cloview/task-steps`、`:cloview/approval-banner`、`AtlantaFX`/`JMetro` + `iNKORE.UI.WPF.Modern` 共融桌面控件 |

> **完整开发文档：** 关于应用状态架构、内置 `:fx` 副作用、Mode B 多语言混合开发（`Scicloj`、`R`、`Python`、`Java`、`.NET`）、三图同步缩放以及 `memo-view` `O(1)` 高频响应优化指南，请查阅 **[`docs/DEVELOPER_MANUAL.md`](docs/DEVELOPER_MANUAL.md)**；全量组件参数与代码示例请查阅 **[`docs/COMPONENTS.md`](docs/COMPONENTS.md)**。

## Target Host、操作系统与设计系统选型参考

[![启动交互式宿主选型器与 AI 提示词构建器](docs/assets/selector-badge.svg)](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)

```mermaid
flowchart TD
  Start["需要支持哪些平台与视觉风格？"] --> WinOnly{"仅面向 Windows 桌面？"}
  WinOnly -- "是 (.NET 10 / Windows 11)" --> WPF["ClojureCLR · WPF (modules/wpf)
默认：内置 WPF Fluent ThemeMode
高阶：:design :fluent / :gnome / :modern"]
  WinOnly -- "否：Windows + Linux + macOS" --> CrossLook{"偏好哪种跨平台视觉体系？"}
  CrossLook -- "原生默认或 Web / GitHub Primer 风格" --> JFX["Clojure/JVM · JavaFX (modules/javafx)
默认：JavaFX 原生 Modena
可选：:design :modern / :fluent / :gnome 或 :stylesheets"]
  CrossLook -- "Linux / GNOME HIG 优先" --> HIG["当前：JavaFX (:design :gnome + HIG 复合组件)
后续参考宿主：JDK Panama · GTK 4 / Libadwaita (modules/gtk)"]
  Start --> Mobile{"V1 冻结 AOT / 移动端基线？"}
  Mobile -- "仅按需启用" --> FL["ClojureDart · Flutter (modules/flutter，冻结于 V1)"]
```

### 各宿主开箱默认主题 vs. 可选通用设计系统

每个 Target Host 开箱均保留其底层工具包的原生默认主题；同时 `cloview.core.theme` 提供三套跨宿主通用设计系统（`:fluent`、`:gnome`、`:modern`，均支持 `:light` 与 `:dark` 明暗模式），并为未来的 `:apple` 预留了 `:planned` 槽位：

1. **ClojureCLR · WPF (`modules/wpf`，仅限 Windows)：** 默认自动开启 `.NET 9 / .NET 10` 官方内置 `PresentationFramework.Fluent` `ThemeMode`（`:fluent? true`，可通过 `:fluent? false` 或 `--no-fluent` 关闭），支持按需切换 `:design :fluent | :gnome | :modern`（高阶 WinUI 级控件模板将在 Stage 4 融合 `iNKORE.UI.WPF.Modern`）。
2. **Clojure/JVM · JavaFX (`modules/javafx`，Windows / Linux / macOS)：** 未指定 `:design` 时默认保持纯净的 JavaFX 原生 **`Modena`** 样式表；可显式启用 `:design :fluent | :gnome | :modern`（`:theme :light | :dark`）或传入自定义 `:stylesheets`。
3. **JDK Panama · GTK 4 + GNOME (`Libadwaita`，`modules/gtk` — 后续规划)：** 未来的 `:gnome` HIG 参考宿主（在 Libadwaita 架构下改用非 HIG 主题属于尽力兼容，可能需自行精修）。目前 `:design :gnome` 及配套 HIG 复合组件已可在 JavaFX 与 WPF 上零第三方依赖直接运行。
4. **Apple HIG (`:apple` — 预留规划)：** 已在 `cloview.core.theme/design-systems` 中预留，供后续专门面向 macOS / iOS 的设计系统扩展使用。

### Target Host × 操作系统 × 设计系统对照矩阵

<table>
  <thead>
    <tr>
      <th>Target Host</th>
      <th>支持操作系统</th>
      <th>开箱默认主题</th>
      <th>通用设计系统 (<code>:design</code>)</th>
      <th>底层技术栈与状态</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><strong>Clojure/JVM · JavaFX</strong><br/><sub><code>modules/javafx</code></sub></td>
      <td>Windows, Linux, macOS</td>
      <td><strong>原生 <code>Modena</code></strong><br/><sub>(未指定时不覆盖默认 CSS)</sub></td>
      <td>
        可选：<code>:modern</code> (GitHub Primer / AtlantaFX)、<code>:fluent</code> (规划参考 JMetro)、<code>:gnome</code> (Adwaita HIG) 或自定义 <code>:stylesheets</code>
      </td>
      <td>Clojure 1.12 + <code>cljfx</code> (推荐 BellSoft Liberica Full 21+ LTS)<br/><strong>主力活跃维护</strong></td>
    </tr>
    <tr>
      <td><strong>ClojureCLR · WPF</strong><br/><sub><code>modules/wpf</code></sub></td>
      <td>Windows 10 / 11</td>
      <td><strong>内置 WPF Fluent</strong><br/><sub>(<code>ThemeMode</code>；<code>--no-fluent</code> 可关)</sub></td>
      <td>
        <code>:fluent</code> (默认；Stage 4 引入 <code>iNKORE.UI.WPF.Modern</code>)，可选 <code>:modern</code>、<code>:gnome</code>
      </td>
      <td>ClojureCLR 1.12.6 + <code>CloViewHost</code> (<code>.NET 10</code>，兼容 9/8)<br/><strong>主力活跃维护</strong></td>
    </tr>
    <tr>
      <td><strong>JDK Panama · GTK 4 / GNOME</strong><br/><sub><code>modules/gtk</code></sub></td>
      <td>Linux, Windows, macOS<br/><sub>(分阶段：Win -&gt; Linux -&gt; macOS)</sub></td>
      <td><strong>GNOME <code>HIG</code></strong><br/><sub>(原生 <code>Libadwaita</code>)</sub></td>
      <td>
        <code>:gnome</code> (最佳支持)；<code>:modern</code> 与 <code>:fluent</code> 为尽力兼容（可能需应用层微调）
      </td>
      <td>JDK 22+/25 Panama FFM (<code>java-gi</code>) + <code>HostOps</code><br/><strong>后续规划</strong></td>
    </tr>
    <tr>
      <td><strong>ClojureDart · Flutter</strong><br/><sub><code>modules/flutter</code></sub></td>
      <td>Windows, Linux, macOS, Android, iOS</td>
      <td>Material 3 V1 适配层</td>
      <td>仅支持 V1 基础 <code>:style</code> 子集（不含 Stage 3+ <code>desktop-tags</code>）</td>
      <td>Flutter &ge; 3.35 + ClojureDart <code>0.9.20261002</code><br/><strong>按需启用，冻结于 V1</strong></td>
    </tr>
  </tbody>
</table>

### 交互式选型器与 AI 提示词构建器

支持多维度筛选宿主、实时预览 `:fluent` / `:gnome` / `:modern` 明暗色板令牌，并一键生成可直接复制的 `bb init` 命令、入口代码以及多语种 AI 初始化提示词（**模式一：Vibe-Coding 四问引导式提示词**；**模式二：高阶用户技术栈约束块**）：

- **浏览器在线打开：** **[启动交互式宿主选型器与 AI 提示词构建器](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)**
- **本地离线打开：** 直接用任意浏览器打开仓库内的 **[`docs/selector.html`](docs/selector.html)**（零外部网络请求）
- **Markdown 版完整提示词与预设方案 A-D：** **[`docs/DEVELOPER_MANUAL.md` Part 4](docs/DEVELOPER_MANUAL.md#44-ai-prompt-builder-reference-workflows-1--2--stack-presets-a-d)**

## 初始化新项目

<a id="requirements"></a>
在 `cloview-core` 检出目录中通过 [babashka](https://babashka.org)（无 babashka 时可用 `clojure -M:init`）一键生成：

```bash
bb init ../notes-app                                   # 默认：JavaFX + Mode A 同进程 .cljc
bb init ../notes-app --target wpf                      # 以 WPF (ClojureCLR) 作为主开发宿主
bb init ../engine-app --logic backend --backend java   # Mode B：原生 GUI + Java 独立后台（或 csharp）
bb init ../pro-app --with licensing                    # 启用离线 ES256 试用与商业授权模块

cd ../notes-app
bb test            # 在 JVM 上高速无头运行共享业务逻辑测试
bb dev             # 在所选主目标宿主上启动桌面窗口
bb target:add wpf  # 准备发布时再按需增补第二桌面宿主
```

| 生成路径 | 说明 |
|---|---|
| `cloview.edn` | 项目清单：应用名称、`:targets {:primary ... :enabled [...]}`、逻辑模式与启用模块 |
| `shared/` | 承载 85-90%+ 的应用代码：不可变 Store、纯事件处理器（`register!`）、副作用、视图与单测 |
| `javafx/` 或 `wpf/` | 极薄的宿主启动入口（初始仅生成所选主目标；`wpf/host` 存放 `CloViewHost` C# 宿主） |
| `backend/` | 仅 Mode B 生成：`backend-manifest.json` 及可运行的 `cloview-bridge/1` 后台程序 |
| `bb.edn`, `bb/` | 项目任务脚本（执行 `bb tasks` 查看全部命令，可自由修改） |

> **单一主目标日常开发提示：** 日常迭代请始终只在一个主 GUI 宿主（`javafx` 或 `wpf`）上开发运行，仅在发版前通过 `bb target:add` 启用第二宿主做构建校验。不依赖 `bb init` 的手动 `:local/root` / `:git/url` `:deps/root` 引入方式、`CloViewHost` 手动配置及完整工具链要求，详见 **[`docs/DEVELOPER_MANUAL.md` Part 4](docs/DEVELOPER_MANUAL.md#part-4--manual-module-dependencies-without-bb-init-portability-rules-toolchains--ai-prompt-builder-reference)**。

## 标杆案例与作品展示 (Showcase)

配套仓库 **[cloview-examples]** 采用宽松的 **MIT 协议** 开源——欢迎在商业或开源软件中直接复制其中的架构模式或完整模块。

| 应用案例 | 核心能力展示 | 支持宿主 | 代码位置 |
|---|---|---|---|
| **Fitness**（Mode A 旗舰） | 五标签页健身追踪工作台（约 90% 代码位于 `shared/`）：带键列表、多选筛选芯片、训练计划编排、心率导入、月历及 `:ui/native` 肌肉热力图/雷达图，严格通过 37 项冻结业务预言校验 | JavaFX, WPF（+ 冻结 Flutter） | [`apps/fitness`][fitness] (MIT) |
| **Quant**（Mode B + 商业授权） | 量化模拟工作台：单文件 Java JSON-RPC 2.0 后台进程（`$/progress`、`$/stream` 蒙特卡洛分批流与取消）+ 3 次计次免费试用与离线 ES256 密钥解锁（`cloview.licensing`） | JavaFX, WPF（+ 冻结 Flutter） | [`apps/quant`][quant] (MIT) |
| **Analytics**（多语言可视化工作台） | 支持运行期热切换 **R**（`ggplot2` + `plotly`）、**Scicloj**（`Kindly` Vega-Lite + Java2D）与 **Python 3** 三套后台进程（`:backend/stop` 单进程纪律），涵盖 Tier 1 60-120 fps `:ui/interactive-plot` 框选回归联动与 Tier 2 `:ui/webview` 双向交互岛 | JavaFX, WPF | [`apps/analytics`][analytics] (MIT) |
| **Fund**（量化信号与多图同步） | 零未来函数 8 步基金/ETF 信号引擎（支持 **Scicloj**、**R**、**Python 3** 切换），实现 **3 子图横轴日期区间同步缩放**（对齐 `coordmap` 的 `:ui/interactive-plot` + 三行共享横轴 `:ui/webview`）、多源基金/ETF 行情抓取（Eastmoney/DayFund/`fundgz`/Yahoo/Stooq）与 CSV 数据管理台 | JavaFX, WPF | [`apps/fund`][fund] (MIT) |
| **Greeter** | 最小完整示例 + 覆盖全部规范标签的 Kitchen Sink 冒烟基准 | JavaFX, WPF（+ 冻结 Flutter） | [`examples/greeter`](examples/greeter) (EPL-2.0 OR GPL-2.0-or-later) |

用 cloview 构建了自己的桌面工具？欢迎提交至社区画廊 [`cloview-examples/showcase/`](https://github.com/echojustus/cloview-examples/tree/main/showcase)。

## 文档导航

| 文档 | 内容概览 |
|---|---|
| **[`docs/DEVELOPER_MANUAL.md`](docs/DEVELOPER_MANUAL.md)** | **开发者上手首选：** `apps/analytics` 与 `apps/fund` 启动/切换详解、Mode A/B 多语言混合开发指南、状态/副作用架构、`memo-view` 去粘滞食谱、手动依赖引入、环境要求与 AI 提示词全集 |
| **[`docs/COMPONENTS.md`](docs/COMPONENTS.md)** | **组件目录参考：** 涵盖所有布局容器、基础控件、桌面扩展控件（`:ui/interactive-plot`、`:ui/webview`）、设计系统/图表/授权复合组件及 Stage 4 预留组件契约 |
| [`docs/selector.html`](docs/selector.html) | 独立离线多语种 Target Host × 操作系统 × 设计系统交互选型器与 AI 提示词构建器（[在线预览](https://htmlpreview.github.io/?https://gist.githubusercontent.com/EchoJustus/260448d3a9b26300a736fe80e63d3c84/raw/selector.html)） |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | 整体架构、调和器设计、标签词表不变量、跨平台可移植性规则与验证体系 |
| [`docs/POLYGLOT_BACKEND_ARCHITECTURE.md`](docs/POLYGLOT_BACKEND_ARCHITECTURE.md) | Mode A 与 Mode B 对比、`cloview-bridge/1` JSON-RPC 2.0 传输协议、清单与子进程生命周期 |
| [`docs/R_VISUALIZATION_INTEGRATION.md`](docs/R_VISUALIZATION_INTEGRATION.md) | Mode B 与 R 可视化集成（`cloview.bridge.plot`、`cloview.bridge.plot-r`）、Tier 1 坐标映射叠层、Tier 2 `htmlwidgets` 与便携版 R 打包 |
| [`docs/LICENSING.md`](docs/LICENSING.md) | 功能门禁、防篡改计次试用、离线 ES256 授权码、设备指纹码与应用商店合规边界 |
| [`docs/ROADMAP_AND_EXTENSIONS.md`](docs/ROADMAP_AND_EXTENSIONS.md) | Stage 3 已交付基线、Stage 4 富文档/流式/Agent 进阶组件路线图、新宿主架构评估与商店打包 |
| [`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md) | 按需启用且特性冻结的 V1 Flutter (ClojureDart) 目标说明、边界与命令 |
| [`docs/STAGE_2_2_DECISIONS.md`](docs/STAGE_2_2_DECISIONS.md) | Stage 2-2、2-2b 及 Stage 3+ 架构决策与备选方案记录 |
| [`docs/STAGE_2_1_DESIGN.md`](docs/STAGE_2_1_DESIGN.md) | `CloViewHost` C# 引导程序、`HostOps` 无头调和器与受控输入框光标保持设计记录 |
| [`docs/DEVELOPMENT_WORKFLOW.md`](docs/DEVELOPMENT_WORKFLOW.md) | CI、本地执行代理、Claude Code 与维护者的协作分工规范 |
| [`VERIFY_ON_WINDOWS.md`](VERIFY_ON_WINDOWS.md) | Windows 桌面与多语言验证套件运行指南（附 [`docs/WINDOWS_VERIFICATION_REPORT.md`](docs/WINDOWS_VERIFICATION_REPORT.md)） |

## 仓库目录结构

```
cloview-core/
├── deps.edn  bb.edn          JVM 别名与 babashka 任务定义（运行 bb tasks 查看全部）
├── modules/
│   ├── core/       .cljc     tree, store, reconcile (HostOps + 带键调和器 + MockHostOps),
│   │                         style, theme, color, components, plot, order, memo, text
│   ├── fx/         .cljc     JVM 与 CLR（+ 冻结 Dart）副作用执行器、CSV/JSON 编解码
│   ├── javafx/     .clj      cljfx 转换、自定义生命周期、主题 CSS、plot_canvas、webview、应用外壳
│   ├── wpf/        .cljr     WPF HostOps、Dispatcher、GIF、plot_canvas、WebView2、应用外壳
│   │   └── host-template/    CloViewHost.csproj + Program.cs ([STAThread] C# 宿主模板)
│   ├── flutter/    .cljd     Flutter 适配层与外壳（按需启用，特性冻结；见 docs/FLUTTER_TARGET.md）
│   ├── bridge/     .cljc     Mode B：协议、清单、客户端、进程启动器、loopback、plot 与 plot-r
│   │   └── backends/         参考后台实现：Java、C#、R（+ Dart）
│   └── licensing/  .cljc     功能门禁、计次试用、ES256 许可证校验、设备码、解锁对话框
│       └── tool/             开发者密钥签发工具（keygen / issue / inspect），仅运行于 JVM
├── starter/                  bb init 项目生成器与工程模板
├── examples/greeter/         最小冒烟应用 + 全标签 Kitchen Sink（JavaFX、WPF 及冻结 Flutter）
├── verify/                   run-windows-checks.ps1、static_check.clj、跨平台测试运行器、bb 任务
├── ops/                      本地验证工单、结果归档器、CI 汇总与会话引导提示词
├── docs/                     开发者手册、组件目录、架构设计、协议规范与主题记录
├── CLAUDE.md  AGENTS.md      面向 Claude Code 与本地执行代理的协作契约
├── LICENSE                   EPL-2.0（含 GPL-2.0-or-later 次级许可 Exhibit A 声明）
└── VERIFY_ON_WINDOWS.md
```

## 开源协议 (License)

© 2026 EchoJustus (Jiapeng Ji)

`cloview-core` 整体采用 [Eclipse Public License 2.0](LICENSE) 授权，并指定 **GNU General Public License 第 2 版或（由你选择的）任何更高版本作为次级许可证（Secondary License）**。以 SPDX 标识表示为：`EPL-2.0 OR GPL-2.0-or-later`（法律效力以英文 [`LICENSE`](LICENSE) 原文为准）。[`LICENSE`](LICENSE) 末尾已填写完整的 Exhibit A 次级许可声明原文如下：

> "This Source Code may also be made available under the following Secondary Licenses
> when the conditions for such availability set forth in the Eclipse Public License,
> v. 2.0 are satisfied: GNU General Public License as published by the Free Software
> Foundation, either version 2 of the License, or (at your option) any later version."

框架中的 Clojure、PowerShell、Python 与 SVG 源文件均带有 `SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later` 标识；`bb init` 复制到用户新项目中的模板文件（工程模板、WPF 宿主模板与参考后台）同样受该许可证管辖，仅省略单文件头注释。该机制遵循 Clojure 生态惯例（与 Leiningen 生成的 EPL-2.0 Exhibit A 声明一致，但未额外附加 GNU Classpath Exception）。

两条授权路径简述（仅供工程理解，不构成法律意见）：

- **商业闭源应用（默认走 EPL-2.0）：** EPL-2.0 是文件级弱传染（weak copyleft）协议——你自行编写的业务代码文件可保持完全闭源并采用任意商业许可。分发应用时，只需将所使用的 `cloview-core` 文件（含你对这些框架文件所作的修改）继续以 EPL-2.0 提供源码获取途径并加以说明（EPL-2.0 §3.1）；每位贡献者同时授予明确的专利许可。注意：`bb init` 由模板生成的文件属于 `cloview-core` 模板文件的修改副本，适用同一规则（详见决策记录开放问题 15）。
- **GPL 开源项目（走次级许可证）：** 纯 EPL 与 GPL 并不直接兼容；凭借 Exhibit A 声明，当 `cloview-core` 与 GPL 协议代码组合分发时（例如深度结合特定 GPL 生态组件），可按 GPL v2 或更高版本分发（EPL-2.0 §3.2 与 Exhibit A）。需留意 Clojure 各运行时本身（Clojure、ClojureCLR、ClojureDart）采用 EPL-1.0，FSF 认为其与 GPL 不兼容，本声明未额外增设跨运行时链接豁免（决策记录开放问题 16）。

示例应用与社区作品库位于独立的 [cloview-examples] 仓库并采用 **MIT 协议**，仅覆盖该仓库自身代码，可自由复制与商用。

---

## 项目进度、路线图与维护者 / AI 协作附录

### 当前 Stage 3 -> Stage 4 验证状态与已交付能力

- **当前阶段：** Stage 3 桌面双主线已在 Linux CI 与 Windows 11 实机全部验证通过，正推进至 Stage 4 富文档、高频流式与端云协同 Agent 桌面组件阶段（首个正式公开版本号打标前，部分 API 仍可能演进）。
- **已验证桌面宿主（Clojure/JVM 上的 `JavaFX` 与 ClojureCLR 上的 `WPF`）：**
  - 跨平台可移植单测套件、JavaFX 与 WPF 离屏 GUI 冒烟、`Fitness`（37/37 业务预言全绿）、`Quant`（Java Mode B + ES256 离线授权）、`Analytics`（R / Scicloj / Python 运行期单进程热切换 + Tier 1 & Tier 2 双层交互图表）以及 `Fund`（零未来函数量化预言 + 3 子图横轴区间同步缩放 + 多源行情解析）；
  - 冻结的 V1 Flutter 基线（`modules/flutter`）：`greeter`、`fitness`（47 项 Dart 测试 + 37 项业务预言）与 `quant` 在 Windows 验证通过（[`docs/FLUTTER_TARGET.md`](docs/FLUTTER_TARGET.md)）。
- **已交付核心能力：** `bb init` 初始化器与 `bb target:add`；三套通用设计系统（`:fluent`、`:gnome`、`:modern` 明暗双模式）；`modules/bridge`（`cloview-bridge/1`）；语言无关 Mode B 可视化客户端（`cloview.bridge.plot`）与 R 配套模块（`cloview.bridge.plot-r`）；`:ui/interactive-plot`（60-120 fps 原生画布）与 `:ui/webview`（`window.cloview`）；`cloview.core.memo/memo-view` `O(1)` 不冻结非激活标签页的去粘滞管线、`120 Hz` JavaFX 脉冲与 Scene CSS `.cloview-btn-*` 原生悬停/按下样式类；离线 ES256 `modules/licensing`。
- **下一步路线图（[`docs/ROADMAP_AND_EXTENSIONS.md`](docs/ROADMAP_AND_EXTENSIONS.md)）：** Stage 4 预留进阶组件（`:ui/markdown-view`、`:ui/stream-view` + `cloview.core.stream`、`:cloview/task-steps`、`:cloview/approval-banner`、`AtlantaFX`/`JMetro` + `iNKORE.UI.WPF.Modern` 共融控件）及配套的 `cloview-examples` `apps/nexus` 旗舰案例、Avalonia 12 四维架构评估，以及后续 JDK Panama GTK 4 / `Libadwaita`（`modules/gtk`）跨平台分阶段验证。

### 开发与自测 `cloview-core`

```bash
clj -M:test                          # JVM 单测：可移植核心套件、密钥工具、脚手架、cljfx 与 static_check
clj -M:static-check                  # 5 遍跨平台符号/参数个数、架构边界与可移植性静态检查
clj -M:smoke-javafx                  # JavaFX 离屏冒烟 -> verify/out/03-jvm-cljfx-smoke.json
clj -M:run-javafx                    # 在 JavaFX 上交互运行 Greeter + 全控件 Kitchen Sink
clj -M:license keygen --kid 2026-1   # 生成离线授权签名密钥对（docs/LICENSING.md §9）
```

安装 babashka 后可通过 `bb tasks` 调用 `bb test:clr`、`bb smoke:wpf` 与 `bb run:wpf`。在 Windows 上运行完整桌面验证套件：

```powershell
powershell -ExecutionPolicy Bypass -File .\verify\run-windows-checks.ps1 -SkipFlutter
```

### 面向维护者与 AI 编码会话的仓库准则

Claude Code 会话请先阅读 [`CLAUDE.md`](CLAUDE.md)；执行验证工单的本地代理请阅读 [`AGENTS.md`](AGENTS.md)。分工与交付提交规范（AI 会话只保留干净磁盘改动，默认不自行 commit 或 push）见 [`docs/DEVELOPMENT_WORKFLOW.md`](docs/DEVELOPMENT_WORKFLOW.md)、[`docs/DELIVERY_DESIGN.md`](docs/DELIVERY_DESIGN.md) 与 [`docs/COLLABORATION.md`](docs/COLLABORATION.md)。

- **跨宿主可移植性红线（`docs/ARCHITECTURE.md` §6、`docs/DEVELOPER_MANUAL.md` §4.2）：** 禁止对字面量期望值使用 `compare-and-set!`（改用 `swap-vals!`）、字符串排序统一走 `cloview.core.order`、UI 与 JSON 中禁止直接对浮点数调 `str`、ASCII 标识符大小写转换走 `cloview.core.text`、`.cljr` 中禁止对值类型 `struct` 局部变量加类型提示。冻结的 V1 模块（`core`、`fx`、`flutter`、`bridge`、`licensing`）、`starter/templates` 与 `examples/greeter` 还须遵守 ClojureDart 符号白名单与读取器条件分支约束（`verify/cljd/cljd-publics.edn`）。
- **每次改动必须保持全绿：** `clj -M:test`、`clj -M:static-check` 与 `clj -M:smoke-javafx`（Windows 下外加 `bb test:clr` 与 `bb smoke:wpf`；修改公共模块 API 时须同步确认 `cloview-examples` 全绿）。
- **刻意区分的双仓协议边界：** `cloview-core` 为 `EPL-2.0 OR GPL-2.0-or-later`；`cloview-examples` 为纯 `MIT`。切勿将 EPL/GPL 文件头拷入 `cloview-examples`，也不要合并两仓协议。

[cloview-examples]: https://github.com/echojustus/cloview-examples
[fitness]: https://github.com/echojustus/cloview-examples/tree/main/apps/fitness
[quant]: https://github.com/echojustus/cloview-examples/tree/main/apps/quant
[analytics]: https://github.com/echojustus/cloview-examples/tree/main/apps/analytics
[fund]: https://github.com/echojustus/cloview-examples/tree/main/apps/fund
