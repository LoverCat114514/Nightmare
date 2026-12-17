&lt;p align=&quot;center&quot;&gt;
  &lt;img src=&quot;icon.png&quot; width=&quot;96&quot; height=&quot;96&quot; alt=&quot;Nightmare Mobile Icon&quot;&gt;
&lt;/p&gt;

&lt;h1 align=&quot;center&quot;&gt;Nightmare Mobile&lt;/h1&gt;

&lt;p align=&quot;center&quot;&gt;
  &lt;strong&gt;面向 Android 高通骁龙 Hexagon NPU 的端侧 AI 图像 / 视频生成工作台与创作套件&lt;/strong&gt;&lt;br&gt;
  文生图 · 图生图 · 局部重绘 · 超分 · 图像编辑 · 音画视频生成 · 漫画工坊 · 图片反推 · 词库通配符
&lt;/p&gt;

&lt;p align=&quot;center&quot;&gt;
  &lt;img src=&quot;https://img.shields.io/badge/Version-1.6.405-7C5CFC?style=flat-square&quot; alt=&quot;Version&quot;&gt;
  &lt;img src=&quot;https://img.shields.io/badge/Android-12%2B%20(arm64)-3DDC84?style=flat-square&quot; alt=&quot;Android 12+&quot;&gt;
  &lt;img src=&quot;https://img.shields.io/badge/Backend-Hexagon%20NPU%20%7C%20Adreno%20GPU-E53935?style=flat-square&quot; alt=&quot;Hexagon NPU&quot;&gt;
  &lt;img src=&quot;https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&quot; alt=&quot;Jetpack Compose&quot;&gt;
  &lt;img src=&quot;https://img.shields.io/badge/License-CC%20BY--NC%204.0-555555?style=flat-square&quot; alt=&quot;License&quot;&gt;
&lt;/p&gt;

&lt;p align=&quot;center&quot;&gt;
  &lt;img src=&quot;media/workflows.png&quot; alt=&quot;Nightmare Mobile 工作流预览&quot;&gt;
&lt;/p&gt;

---

## 项目简介

**Nightmare Mobile** 是一款完全运行在 Android 手机本地的端侧 AI 创作应用，支持基于高通 **Hexagon NPU**（QNN）与 **Adreno GPU / CPU** 的多架构推理。无需云端服务器、无需账号，所有模型与生成结果均留在本地。

本仓库在原版节点画布与端侧推理引擎的基础上，构建了更契合移动端操作习惯的 **新版工作台 UI** 与 **「更多」创作工具箱**，重点强化了 **MOSS-Image 多格漫画编排**、**视觉反推**、**词库通配符** 等高频创作流程。

---

## 本分支核心扩展功能

### 1. 漫画工坊（Manga Studio）
专为 **MOSS-Image** 设计的独立分镜与提示词编排工坊（入口：**更多 → 漫画工坊**）：
- **纯提示词输出，杜绝 OOM**：工坊内不加载任何扩散生图模型、不直接触发推理，编排完成后一键填入主工作台并自动开启 `MOSS LayOut`，由用户确认参数后再执行生成。
- **工作台分辨率自动同步**：打开时自动读取主工作台当前宽高（无需在工坊内重复调分辨率），内置漫画板式模板会根据同步后的画幅比例自动适配优化并按 16px 对齐。
- **流畅拖拽交互与零预设干扰**：打开即纯净空白画布（无预设角色或示例剧情），支持直接拖拽移动/缩放分镜框、对话框与拟声词。
- **项目级角色表 & 多页管理**：支持维护项目级角色设定并一键插入任意分镜描述；支持多页管理、绑定已渲染成图，以及将全书分镜 JSON 与成图打包导出为 ZIP。
- **AI 辅助分镜**：接入自定义 OpenAI 兼容接口，支持**在线拉取模型列表**选择模型（不手动填写模型名），根据剧情大纲自动生成可落盘的分镜结构。
- **标准 MOSS LayOut 输出**：严格遵循项目 `MOSS LayOut` JSON 规范（`summary`、`items`、`abs_centralized`、`yxyx`，无冗余宽高字段），支持「发送到工作台」与「复制提示词」。

### 2. 图片反推（Reverse Prompt）
- **本地视觉模型 + 在线 API 双引擎**：支持端侧本地 VLM 离线反推，以及自定义 OpenAI 兼容在线接口。
- **共享接口、独立选模**：与「漫画工坊」共享已保存的自定义 `Base URL` 与 `API Key`，但两边的模型选择各自独立保存；均通过 `GET /models` 在线拉取可用模型并支持搜索筛选，去除固定预设网址与手动输入模型 ID。
- **多模式输出**：支持自然语言描述、Danbooru 标签风格，以及直接反推 `MOSS LayOut` 空间布局 JSON 并一键回填画布。

### 3. 「更多」创作工具箱
采用 4 项定高卡片视口 + 纵向滑动扩展设计，内置：
- **在线画廊（Online Gallery）**：浏览参考作品并一键提取提示词回填。
- **图片混淆（Image Scramble）**：本地像素级混淆与还原工具。
- **图片反推（Reverse Prompt）**：本地视觉模型 / 在线 API 双引擎图生词。
- **词库与通配符（Prompt Library）**：分类提示词预设，支持 `{a|b}` 与 `__group__` 动态随机抽取，一键填入正面或负面提示词。
- **漫画工坊（Manga Studio）**：向下滑动即可进入。

---

## 核心端侧推理与创作能力

### 图像生成与编辑
- **三视图工作流**：支持 **默认视图**（分步引导）、**高级节点画布**（自由连线与多模型组合）以及 **对话视图**，一键切换。
- **多家族模型目录**：内置 49+ 按需下载的端侧模型目录，涵盖 **SD 1.5 / SDXL / Anima / FLUX.2 Klein (4B/9B) / FLUX.3 Image Klein / Z-Image Turbo / Qwen Image 2.1 (& Turbo) / Krea 2 Turbo / MOSS-Image (SFT/Base/Turbo) / Iris 3B Turbo / Fibo 2.0 Edit / Ideogram 4**，并支持导入自定义 `.safetensors`、`.gguf` 与 `Local Dream` 目录模型。
- **精细修图与控图**：局部重绘（Inpaint）与扩图（Outpaint）、**SAM 2.1** 点选抠图、**SegFormer** 按语义自动遮罩、**ADetailer** 人脸/手部自动修复、**LivePortrait** 表情编辑与人像驱动、**UltraFix / Hires Fix** 高清修复、**ControlNet**（Canny / Depth / OpenPose）、**IP-Adapter**、**LoRA**（支持 `<lora:name:weight>` 语法）与色彩匹配。
- **提示词辅助**：Danbooru 标签自动补全、权重快捷键工具栏、离线中/俄→英提示词翻译（Firefox Translations / Foxlet）。

### 视频与音画生成
- **Wan 2.2（5B Turbo / 14B 蒸馏）**：支持文生视频、图生视频、最多 10 段接续生成、**IFRNet** NPU 插帧（Smooth Motion）以及 **Wan 2.2 Fun Control** 全身动作迁移（DWPose）。
- **MiniMax H3**：支持音画同步视频生成（语音、音效、配乐与口型同步，需 8 Gen 3+ 且 12 GB 内存）。
- **Neodragon**：高通 NPU 原生优化的快速文/图生视频模型。
- **温控与显存保护**：支持高负载后自动释放模型内存、低内存分段渲染模式、以及电池超温（> 45 °C）步间暂停保护。

### 开放互联
- **本地 API 服务**：局域网 / Tailscale 可选开启（默认关闭，支持 Token 鉴权），兼容 **AUTOMATIC1111 WebUI API**（`/sdapi/v1/txt2img`），可作为桌面端或第三方应用（如 Layla）的本地生图后端。
- **AI Agent 编排**：可接入自定义 LLM API，通过自然语言在画布上自动搭流、检索 LoRA 并执行生成。

---

## 硬件与芯片支持

要求 **Android 12 及以上**、**arm64** 架构、搭载 **Qualcomm Snapdragon（Hexagon NPU）** 的设备。APK 本身不包含模型权重，所有模型均在首次使用时按需下载，并支持自定义镜像源（如 `hf-mirror.com`）。

| 芯片 / 内存级别 | 可运行模型范围 |
|---|---|
| **Snapdragon 888 及以上** | SD 1.5 及对应 Swap / ControlNet 管线 |
| **8 Gen 1 / 8+ Gen 1** | SD 1.5、Anima DiT（CPU）、FLUX.2 Klein 4B（Adreno GPU 分块渲染）、LivePortrait 人脸编辑/驱动 |
| **8 Gen 2 / 8s Gen 3 及以上** | Z-Image Turbo、FLUX.2 Klein 4B/9B（Q4_0 GGUF）、Anima Turbo 1.1、Iris 3B Turbo（注：8s Gen 3/4 暂走兼容路径） |
| **8 Gen 3 及以上** | SDXL / SDXL Swap / Anima、Qwen Image 2.1 (& Turbo)、MOSS-Image、FLUX.3 Image Klein、Fibo 2.0 Edit（12 GB）、MiniMax H3（12 GB）、Wan 2.2 视频 |
| **8 Elite / 8 Elite Gen 6** | 全量模型支持，含 Z-Image Turbo FP8、Ideogram 4（12 GB）、Neodragon 视频及 Gen 6 新版 NPU 运行时 |
| **12 GB+ RAM** | 推荐用于 Ideogram 4、Krea 2 Turbo、Fibo 2.0 Edit、Wan 2.2 14B 与 MiniMax H3 |

---

## 项目结构速览

```text
Nightmare-main/
├── app/src/main/
│   ├── assets/
│   │   ├── manga_studio/      # 漫画工坊离线前端（纯 HTML/CSS/JS，零外链）
│   │   ├── moss_canvas/       # MOSS LayOut 空间布局画布
│   │   ├── ditlibs/           # DiT 引擎辅助资源
│   │   └── plugins/           # QuickJS 插件节点
│   └── java/com/abrah/nightmare/
│       ├── manga/             # 漫画工坊 Activity 与 Native Bridge
│       ├── reverse/           # 图片反推（本地 VLM / 在线 API）与共享 API 配置
│       ├── promptlib/         # 词库与通配符模块
│       ├── gallery/           # 在线画廊
│       ├── scramble/          # 图片混淆与还原
│       ├── newui/             # 新版移动端工作台 UI、主题与动画
│       ├── ui/                # 通用组件、Pop 展开容器与「更多」菜单
│       ├── vlm/               # 端侧视觉语言模型（Qwen3-VL 等）
│       ├── npu/               # Hexagon NPU / QNN 调度与芯片适配
│       ├── canvas/            # 节点画布引擎
│       ├── agent/ & api/      # AI Agent 与本地 HTTP / A1111 兼容 API
│       └── detail/ pose/ portrait/ segment/  # ADetailer、姿态、LivePortrait、抠图
├── backend-patches/           # 推理后端补丁
├── engines/                   # 本地推理引擎源码
└── tools/                     # 构建辅助脚本（如 Foxlet 翻译构建）
```

---

## 编译与构建

### 环境要求
- **JDK 17**
- **Android SDK 35**（Gradle Wrapper 已内置）

### 构建 Debug APK
```bash
./gradlew assembleDebug
```

> **说明**：
> 1. 仓库中不包含高通 QNN 专有运行时库与原生 NPU 推理二进制文件；缺少它们时 APK 可正常编译且所有 UI/画布/工坊功能均可运行，但端侧模型推理需配合对应运行时包使用。
> 2. 如需内置离线提示词翻译功能，请先运行 `tools/build_foxlet.sh` 构建 Foxlet 并生成 AAR 到 `app/libs/`。
> 3. 请保留 `app/build.gradle.kts` 中的 `keepDebugSymbols += "**/*.so"` 与 `useLegacyPackaging = true` 打包配置，确保原生共享库加载与堆栈符号正常。

---

## 致谢（Credits）

本项目的底层端侧推理能力与生态建立在众多优秀开源项目之上，完整第三方许可清单请参阅 [NOTICE](https://www.google.com/search?q=NOTICE)：

- **上游与核心引擎**：
  - [AbrahamPaulJ/nightmare-mobile](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2FAbrahamPaulJ%2Fnightmare-mobile) — 上游原版项目
  - [xororz/local-dream](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fxororz%2Flocal-dream) — Hexagon NPU 推理服务与 QNN 管线先驱（CC BY-NC 4.0）
  - [stable-diffusion.cpp](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fleejet%2Fstable-diffusion.cpp) & [Hexagon 移植](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fhappyyzy%2Fstable-diffusion.cpp) / [ggml](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fggml-org%2Fggml) — DiT 系列模型推理引擎（MIT）
  - [MNN](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Falibaba%2FMNN) / [ONNX Runtime](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fmicrosoft%2Fonnxruntime) / [QuickJS](https://www.google.com/search?q=https%3A%2F%2Fbellard.org%2Fquickjs%2F) / [Foxlet](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fyinvoke%2Ffoxlet-translate)
- **漫画工坊灵感参考**：
  - [Lotus0614/moss-manga-studio](https://github.com/Lotus0614/moss-manga-studio) — MOSS-Image 漫画分镜编排工作流参考（MIT）
- **模型与视觉组件**：
  - OpenMOSS（MOSS-Image）、Black Forest Labs（FLUX.2 / FLUX.3）、Qwen（Qwen-Image / Qwen3-VL）、Wan Team（Wan 2.2）、MiniMax（MiniMax H3）、CircleStone Labs（Anima）、Meta（SAM 2.1）、Kuaishou（LivePortrait）、Bingsu（ADetailer）等开源模型作者与社区量化贡献者。

---

## 开源协议（License）

本项目沿用上游协议，采用 **CC BY-NC 4.0** 许可发布（详见 [LICENSE](https://www.google.com/search?q=LICENSE)）：可自由分享、Fork 与二次开发，**禁止用于商业用途或打包进商业软件**。高通 Qualcomm AI Runtime（QNN）受其独立条款约束，不包含在本仓库中。
