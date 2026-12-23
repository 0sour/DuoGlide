# DuoGlide

> **下屏手势控制中心 + 最近任务 + 应用抽屉 + 实用工具**  
> 为双屏安卓掌机设计的手势面板 · 免 root（Shizuku + 无障碍）· Kotlin 原生自绘 · 零 Compose / 零第三方 UI 库

给双屏安卓掌机的下屏做一套手势优先的控制中心：从下屏顶部下拉呼出控制台，底部上滑并按住呼出最近任务与 Dock，从最近任务进入完整应用抽屉；所有面板均为纯 `View + Canvas` 自绘，带轻度材质与克制的弹簧动效。

**核心信条：优雅不臃肿的动画 · 极致的低占用**

---

## 功能特性

### 下拉控制台（方向 B · 钛银仪表）

- 全屏炭黑顶栏 + 三页横向分页：**通知列表 ⇄ 主页面 ⇄ 全部控制**
- **主页面**：左侧 OLED 系统监测（性能模式 / 风扇 / 刷新率 / 焦点锁 / 音频路由 / 双屏亮度 / 媒体音量 / 可用内存），右侧快捷开关磁贴网格 + 双屏亮度/音量滑杆 + 常显媒体控制器
- **全部控制**：屏幕 / 性能 / 显示 / 工具四个标签页，集中管理：
  - 屏幕模式、双屏亮度与音量、色温校准（饱和度）
  - 性能模式、风扇模式、刷新率（120/60Hz）
  - 焦点锁、音频路由、清理内存、截屏、录屏设置弹层
- **通知列表**：真实 `NotificationListenerService` 数据，支持查看、单条清除、全部清除（未授权时显示引导）
- **媒体控制器**：真实 `MediaSession` 播放状态、封面、进度拖动与上一首/播放暂停/下一首

### 最近任务 + Dock

- 底部上滑并按住呼出于下屏：真实应用截图卡片（系统 `TaskSnapshot`，失败时降级图标 + 底色）
- 居中放大的轮播式卡片（选择游戏式焦点），支持切换、关闭、全部关闭、移到上屏/下屏
- 快速上滑直接回桌面；底部 Dock 展示最近使用应用，可呼出应用抽屉

### 应用抽屉

- 真实已安装应用网格（默认 6 列），支持搜索（名称 / 包名 / 拼音首字母）、全部/上屏/下屏筛选、最近/名称/屏幕排序
- 按应用记住启动屏（上屏 / 下屏 / 每次询问），长按可打开选屏弹层
- 应用图标按需采样解码并分批回收，避免内存尖峰

### 实用工具

- **触控板**：控制上屏鼠标的指针移动、左键/右键、双指滚动（含自然滚动开关、指针速度慢/标准/快、点击反馈）
- 通过 Shizuku 启用的常驻输入桥与 `/dev/uinput` 虚拟鼠标实现，Android 以**标准外接鼠标**方式接管（系统原生显示指针，hover / 点击 / 滚轮均走系统光标映射器）
- **自制键盘**：5 行 12 列 QWERTY 软键盘 + OLED 输入读数 + 清空，支持 Shift / Caps / Ctrl / Alt、退格、回车、方向键与标点，按键注入上屏
- 页面内不占用额外常驻服务：离开实用工具/收起面板后自动停止输入桥并销毁虚拟鼠标

### 设置与引导

- 1280×960 自绘钛银仪表设置页（9 个分区、页内大号子标签）
- 5 步权限引导（无障碍、Shizuku、通知使用权、悬浮层、使用说明）
- 按应用启动屏记忆管理、色温校准、录屏设置、重置全部设置

---

## 界面预览

> 以下为 HTML 设计稿与实机一致的视觉基准；原型源文件在 `原型/新方向候选/`。

| 主控制台 | 全部控制 | 通知列表 |
| :---: | :---: | :---: |
| ![主控制台](原型/新方向候选/previews/B-main.jpg) | ![全部控制](原型/新方向候选/previews/B-console_perf.jpg) | ![通知列表](原型/新方向候选/previews/B-notifs.jpg) |
| **最近任务 + Dock** | **应用抽屉** | **设置** |
| ![最近任务](原型/新方向候选/previews/B-recents.jpg) | ![应用抽屉](原型/新方向候选/previews/B-drawer.jpg) | ![设置](原型/新方向候选/previews/B-settings.jpg) |
| **实用工具 · 触控板** | **实用工具 · 键盘** | **权限引导** |
| ![实用工具触控板](原型/新方向候选/previews/B-utility-pad.jpg) | ![实用工具键盘](原型/新方向候选/previews/B-utility-kb.jpg) | ![权限引导](原型/新方向候选/previews/B-guide.jpg) |

---

## 目标设备与兼容性

| 项 | 说明 |
|---|---|
| 首台验证机 | **Retroid Pocket Duo**（Android 16 / SDK 36）：上屏 `displayId=0` 1920×1080 @120Hz；下屏 `displayId=2` 1280×960 @120Hz / 320dpi |
| Android 版本 | minSdk 30（Android 11+），target/compileSdk 36 |
| 其它设备 | AYN Thor 等同形态双屏掌机需按固件适配厂商设置键与显示拓扑；当前首版针对 Retroid Pocket Duo 精调 |
| 权限模式 | 免 root：**Shizuku**（adb / 无线调试授权）+ **无障碍服务**；通知使用权可选 |

> 系统设置类功能（性能模式、风扇、刷新率、焦点锁、双屏亮度等）依赖 Retroid 固件键值；不同固件版本可能行为不同。

---

## 安装与使用

1. 安装 [Shizuku](https://shizuku.rikka.app/)，通过 adb / 无线调试启动服务，并授权 DuoGlide。
2. 构建并安装 APK（见下方「构建」），打开 DuoGlide 设置页，按引导开启**无障碍服务**；如需通知与媒体控制，再授予**通知使用权**。
3. 用法：
   - 下屏顶部下拉 → 打开控制台；点击顶栏或左右滑动切换页面
   - 下屏底部上滑并按住 → 最近任务；继续上滑或点击 Dock 进入应用抽屉
   - 控制台页脚「实用工具」→ 触控板 / 自制键盘
4. 首次使用前建议在设置页完成权限检查；设置页可查看当前状态并跳转系统设置。

### 隐私与权限说明

- **不申请 `INTERNET` 权限**：无联网、无统计、无遥测，所有设置与状态仅保存在本地 `SharedPreferences`。
- 申请权限仅用于本机功能：
  - `VIBRATE`：点击触觉反馈
  - `MODIFY_AUDIO_SETTINGS`：音量 / 静音控制
  - Shizuku 权限：通过 shell 身份执行系统设置与输入注入
  - 无障碍服务：在下屏绘制 overlay 面板并接收手势
  - 通知使用权（可选）：读取与清除通知、显示媒体控制
- 实用工具页通过 Shizuku 启动常驻 shell 输入桥；首次进入时从 APK 提取 7KB 原生鼠标守护进程到 `/data/local/tmp/duoglide_mouse_v1`，打开 `/dev/uinput` 创建名为 `DuoGlide Virtual Mouse` 的标准外接鼠标设备。离开实用工具或收起面板后进程退出并销毁该虚拟设备。源码见 [`native/duoglide_mouse.c`](native/duoglide_mouse.c)。

---

## 构建

环境要求：JDK 17、Android SDK（platform 36、build-tools 36）、Gradle 8.7（Wrapper 已内置）。

```bash
# Debug（默认开启 R8，便于反馈真实体积）
./gradlew assembleDebug
# Release（当前使用 debug keystore，发布前请替换为自有 keystore）
./gradlew assembleRelease
# JVM 单元测试
./gradlew testDebugUnitTest
# Lint
./gradlew lintDebug
```

输出：`app/build/outputs/apk/debug/app-debug.apk`。

### Windows 中文路径注意

若项目路径含中文，`testDebugUnitTest` 的 Gradle worker classpath 可能报错：可将项目映射到 ASCII 盘符后在映射盘执行单测：

```bat
subst X: D:\项目\DuoGlide
```

```bash
cd /x && ./gradlew testDebugUnitTest
```

打包 APK 仍在项目原目录执行 `clean assembleDebug lintDebug`。

### 原生鼠标守护进程

`app/src/main/jniLibs/arm64-v8a/libduoglide_mouse.so` 为预编译 arm64 可执行文件（已随 APK 打包，运行时由输入桥提取到 `/data/local/tmp`），源码在 `native/duoglide_mouse.c`。修改源码后可用 NDK clang 重新编译：

```bash
aarch64-linux-android30-clang -O2 -s \
  -o app/src/main/jniLibs/arm64-v8a/libduoglide_mouse.so \
  native/duoglide_mouse.c
```

---

## 架构与目录

```
app/src/main/java/com/sour/duoglide/
├── MainActivity.kt                设置页入口（下屏或主屏调试 overlay）
├── gesture/
│   ├── GestureController.kt       手势与面板总控：页面、触摸命中、输入/键盘、生命周期
│   └── GestureMath.kt             手势阈值与回弹数学（纯 Kotlin，可单测）
├── core/
│   ├── anim/                      自研弹簧求解器与 AnimEngine（可打断、零静止帧）
│   ├── layout/                    各页面纯 Kotlin 布局/命中（BRect、Layout、PagerRules）
│   ├── system/                    SystemController / 厂商键值 / 双屏亮度 / 系统状态
│   ├── shell/                     Shizuku 命令执行封装（参数均由代码构造）
│   ├── input/                     InputBridge + InputCli（鼠标/键盘注入桥）
│   ├── apps/                      应用列表、图标采样解码与缓存
│   ├── tasks/                     最近任务解析、TaskSnapshot 提取（SnapshotCli）
│   ├── notify/                    NotificationListener 与通知缓存
│   ├── media/                     MediaSession 媒体控制
│   └── prefs/                     本地 SharedPreferences 设置
├── overlay/
│   ├── GestureSurfaceView.kt      顶/底 overlay 自绘视图与页面转场
│   ├── BTheme.kt                  方向 B · 钛银仪表设计令牌与绘制组件
│   ├── Icons.kt                   自绘矢量图标库
│   ├── *Painter.kt / *Layout      主页面 / 控制台 / 通知 / 最近任务 / 抽屉 / 设置 / 实用工具
│   └── PanelUiState.kt            面板呈现状态
├── service/                       无障碍服务与通知监听服务
└── settings/                      自绘设置与权限引导页

app/src/test/                      JVM 单元测试（布局命中、弹簧、解析器、规则等）
native/duoglide_mouse.c            uinput 虚拟鼠标守护进程源码
原型/新方向候选/                   交互式 HTML 设计稿（B-Titanium / 设置与引导 / 实用工具）+ previews
docs/                             项目文档、设计说明、ADR 与各里程碑实机性能记录
```

技术要点：

- **零 Compose、零第三方 UI 库、零协程库**：全部界面由 `Canvas` 自绘，减少依赖与体积
- **自研弹簧动画**：支持速度继承与中途打断，静止后不再请求帧回调
- **纯 Kotlin 布局层**：`BRect` / `*Layout` 不依赖 Android 框架，可在 JVM 上直接验证命中与几何
- **低内存**：应用图标按采样尺寸解码、分批 GC；面板数据按需读取，无后台轮询

---

## 开发状态

已完成并在 Retroid Pocket Duo 真机回归的项目：

- [x] M1 手势底座与双 overlay 窗口（顶部下拉 / 底部上滑 + 按住）
- [x] M2 下拉控制台 + 系统控制（性能 / 风扇 / 刷新率 / 焦点锁 / 亮度 / 音量 / 静音 / 截屏 / 清内存 / 色温）
- [x] M3 最近任务（TaskSnapshot 卡片轮播 / 关闭 / 移屏 / Dock）
- [x] M4 应用抽屉（搜索 / 筛选 / 排序 / 启动屏记忆 / 长按选屏）
- [x] M5 通知监听 / MediaSession 媒体控制 / 录屏设置弹层
- [x] 方向 B · 钛银仪表 UI 全量重写 + 小屏可读性放大（v4）
- [x] 实用工具页 UI 与布局 + 触控板（uinput 外接鼠标，实机验证移动与左键）
- [ ] 实用工具：键盘注入 / 双指滚动 / 右键 / 自然滚动方向的最终实机回归
- [ ] M6 录屏编码（MediaProjection + MediaCodec）
- [ ] 发布签名 keystore 与正式 Release

最近一次验证：JVM 单测 **58/58** 通过，lint 通过；clean debug APK ≈ **748 KB**（≤1.5 MB 目标）；冷启常驻 PSS ≈ 42 MB、面板展开 ≈ 68 MB、设置页 ≈ 74 MB，静止 0 帧（详见 `docs/perf/`）。

---

## 文档与设计稿

- 设计稿（可直接浏览器打开交互）：
  - [`原型/新方向候选/B-Titanium.html`](原型/新方向候选/B-Titanium.html) — 主控制台 / 通知 / 全部控制 / 最近任务 / 抽屉 / 录屏
  - [`原型/新方向候选/DuoGlide-设置与引导.html`](原型/新方向候选/DuoGlide-设置与引导.html) — 设置与权限引导
  - [`原型/新方向候选/DuoGlide-实用工具.html`](原型/新方向候选/DuoGlide-实用工具.html) — 触控板与自制键盘
- 项目文档：`docs/PROJECT.md`、`docs/DESIGN.md`、`docs/adr/`
- 里程碑实机记录：`docs/perf/m1.md`、`docs/perf/m2.md`、`docs/perf/m3.md`、`docs/perf/m5.md`、`docs/perf/m6-ui.md`
- 说明：`docs/PROJECT.md` 与 `docs/DESIGN.md` 保留早期设计演进记录，当前视觉与实现以方向 B · 钛银仪表及上述 HTML 原型为准。

---

## 致谢

- [sicmomo/DuoGestures](https://github.com/sicmomo/DuoGestures)：验证了 Shizuku + 无障碍 overlay 的免 root 路线
- [stormpanda/better-dual-screen-assistant](https://github.com/stormpanda/better-dual-screen-assistant)：公开了 Retroid Pocket Duo 的显示拓扑与厂商键值参考
- [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku)：提供免 root 的 shell 级 API

## 许可

[MIT](LICENSE)
