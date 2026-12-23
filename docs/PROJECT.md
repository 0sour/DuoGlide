# DuoGlide · 项目文档

> **一句话**：给双屏安卓掌机的下屏，做一套手势优先的双屏控制中心——顶部下拉控制栏，底部上滑并按住呼出最近任务中心，面板内应用抽屉补齐下屏的快捷开关、双屏/性能/录屏/色温等官方控制中心缺失或难用的能力。
>
> **核心信条：优雅不臃肿的动画 · 极致的低占用**
>
> 文档版本：v0.5（主题与实现边界定稿） · 2026-12-22 · 状态：M5（部分）完成——控制栏横向分页 / 全部控制 / 通知列表 / 媒体控制器 / 录屏设置弹层；应用抽屉（M4）按用户决定暂缓（M1 记录 `docs/perf/m1.md`、M2 `docs/perf/m2.md`、M3 `docs/perf/m3.md`、M5 `docs/perf/m5.md`）
> v0.5 变更：新增**深色纸感**主题（暖炭灰多层纸面 + 米白墨 + 珊瑚朱红；设置可选 跟随系统 / 浅色 / 深色）；确定**通知与媒体接真机数据**（通知使用权）；最近任务截图先 **Spike 系统 TaskSnapshot**（失败降级截图缓存 → 图标+底色）；首版仅针对 **Retroid Pocket Duo** 精调验收（保留抽象，AYN Thor 后补）；弹簧自研；开发期 debug 签名、Release 用自有 keystore。
> v0.4 变更：视觉选定 **方案 B · 纸感 Field Notes**（方向 A/C 已删除，规范见 `docs/DESIGN.md`）；控制栏改为横向分页（主页面左滑进入「全部控制」横向标签页：屏幕 / 性能 / 显示 / 工具）；原磁贴翻页改为**下滑展开占满全屏**显示「更多磁贴」（位于亮度/音量滑杆上方、无单独标题行）；显示标签新增「恢复默认」；**「准确 FPS（真实帧率）」已从 v1.0 删除**；**最近任务重做为原生风格 App 截图卡片 + 居中放大的游戏选择式轮播**；**控制栏主页面新增媒体控制器，并可向右滑动进入通知列表**；**补齐设置与引导页的纸感 HTML 设计稿**。
> v0.3 变更：功能边界扩展为「下拉控制栏 + 最近任务中心 + 面板内应用抽屉 + 录屏 + 色温校准」等；性能预算保留原则并放宽数值（第 8.2 节）；最近任务定为横向大卡片轮播；底部快速上滑默认回桌面；媒体卡 M5 补全。

## 0. 项目速览

| 项 | 内容 |
|---|---|
| 项目名 | **DuoGlide**（中文工作名：双屏滑控） |
| 仓库名 | `DuoGlide`（建议 `0sour/DuoGlide`，Public） |
| 一句话简介 | 下屏手势控制中心 + 最近任务中心 + 应用抽屉 · 为双屏安卓掌机设计的手势面板（免 root，Shizuku + 无障碍） |
| **核心信条** | **优雅不臃肿的动画 · 极致的低占用**（与功能同级，见第 8 节硬指标） |
| 平台 | Android 11+（minSdk 30 / targetSdk 36 / compileSdk 36） |
| 目标设备 | 首台验证机 **Retroid Pocket Duo**（Android 16，固件 `RPDuo_V1.0.0.157_20261114`；上屏 display 0 = 1920×1080 @120Hz，下屏 display 2 = 1280×960 @120Hz / 320dpi）；兼容 AYN Thor 等同形态双屏掌机（按需） |
| 技术栈 | Kotlin + 原生 View / Canvas 自绘 + 自研轻量弹簧动画 + Shizuku + MediaProjection / MediaCodec；**零 Compose、零协程库、零第三方 UI 库** |
| 许可 | MIT |
| 包名 | `com.sour.duoglide` |
| 隐私 | **不申请 INTERNET**、无统计、无遥测、设置仅存本地 |

---

## 1. 命名

### 1.1 推荐名称：DuoGlide（已确认）

- **Duo**：双屏设备；也延续现有作品的命名系列（DuoDock、LumaDuo、bili-duo）
- **Glide**：滑行。对应两大核心手势——顶部下拉、底部上滑；也暗示整个过程跟手、顺滑、轻盈
- 中文工作名：**双屏滑控**；英文仓库名：`DuoGlide`
- 重名检查（2026-12-21）：GitHub 上仅 1 个同名无关仓库（`2Glide/Duoglide`，2019）

### 1.2 仓库元信息（创建仓库时直接复制）

- **Repo 名**：`DuoGlide`
- **Description**：`下屏手势控制中心 + 最近任务 + 应用抽屉 · 为双屏安卓掌机设计的手势面板（Shizuku + 无障碍，免 root）`
- **Topics**：`android` `dual-screen` `retroid-pocket` `ayn-thor` `shizuku` `accessibility-service` `gesture-navigation` `kotlin`
- **初始化**：`README.md`、`LICENSE`（MIT）、`.gitignore`（Android / Gradle / IDE）

---

## 2. 背景

- 双屏安卓掌机的上屏承担主内容，下屏是辅助屏；系统给下屏的独立手势与面板体验几乎为零：Android 的系统通知栏、快捷设置、手势导航、卡片式最近任务都只为**主屏（上屏）**设计。
- 官方双屏助手（`com.retroidpocket.dualscreen.assistant`，v1.3）补了双屏硬件控制、性能/风扇、分屏亮度/音量、简易任务列表，但入口是实体键（双击 Home / 双屏键）+ 多级点击，且**没有**快捷开关、媒体控制、截屏、录屏、色温校准、准确 FPS、应用抽屉、按应用记住启动屏、移到另一屏、触控锁等。
- 社区已验证免 root 路线：**Shizuku（shell 级权限）+ 无障碍服务 overlay**（DuoGestures、Better Dual Screen Assistant、FauxClockNG、DuoTune 等）。
- **DuoGlide 的差异点**：以手势为第一入口，把下屏真正需要的能力收进一套连贯、克制、低占用的面板——**动画的优雅克制**与**极致的低占用**仍是核心指标。

### 2.1 官方 DualScreenAssistant 能力（2026-12-21 实机核对）

| 分区 | 官方已有 |
|---|---|
| 呼出 | 双击 Home / 双屏键；长按 Home 关闭下屏，下屏关闭后长按 Home 唤醒 |
| 屏幕控制 | 双屏同显 / 仅上屏 / 仅下屏；双屏·主屏·副屏三档亮度；主屏·副屏音量 |
| 任务管理 | 最近应用简易列表（不是系统卡片式 Recents） |
| 系统设置 | 性能模式（标准/中/高性能/省电）、风扇（关/安静/智能/运动/强冷/自定义）、帧率模式 60/90/120、Auto-lock 焦点锁、清理内存、震动、手柄风格（标准/Xbox）、强制横屏、主题（跟随/浅/深/纯黑）、充电分离 |
| 顶栏 | 时间、实时网速、电量 |

对应系统键值（`Settings.System`，Shizuku shell 可读写）：
`dual_screen_display_mode`、`dual_screen_brightness_level`、`screen_brightness`、`secondary_screen_volume_level`、`screen_focus_lock`、`enable_system_key_focus_lock`、`performance_mode`、`fan_mode`、`fan_speed_percent`、`fan_speed_slew_mode`、`min_refresh_rate`、`peak_refresh_rate`、`ime_show_on_second`、`second_disable_back_gesture`（Global）；触控屏蔽 `sys.temp.disabled.touch`。

### 2.2 社区第三方（定位区隔）

| 项目 | 已覆盖 | DuoGlide 的关系 |
|---|---|---|
| DuoGestures | 下屏手势条、顶部下拉应用控制台（应用抽屉/分屏助手/攻略阅读器）、Recents 面板、返回键手势、按键映射、音频路由、快捷控制 | 借鉴手势/命令思路，**不做**攻略阅读器、分屏助手、按键映射、边缘四角手势 |
| Better Dual Screen Assistant | 直接替换官方助手的 drop-in：24 磁贴、触控锁、截屏/录屏、准确 FPS、Swap Screens、主题注入 | 不替换系统应用、不注入 OS 主题；只做 DuoGlide 自己的面板 |
| FauxClockNG | 下屏性能控制台（FPS/温度/内存/触摸锁/截屏录屏/主题） | 能力并入下拉控制栏二级面板，不自带主题系统 |
| DuoTune | 上下屏色温/色彩校准 | 色温校准并入二级面板 |
| DroidDeck / 模拟器伴侣 | PC 串流下屏键盘/触控板；双屏游戏伴侣 | 不做 |

> 如未来引入任何第三方源码，需保留其版权声明；默认不引入。

---

## 3. 目标与非目标

### 3.1 目标（v1.0）

1. **下屏顶部下拉控制栏**：跟手展开；状态行 + 快捷磁贴 + 双屏模式/分屏亮度/分屏音量 + 全部控制横向标签页（屏幕 / 性能 / 显示 / 工具；含性能模式、风扇、刷新率、焦点锁、清理内存、色温校准、录屏设置、应用抽屉设置）+ 媒体卡 + 应用抽屉入口 + 设置入口。
2. **下屏最近任务中心**：底部上滑并按住呼出；原生风格 App 截图卡片 + 居中放大的游戏选择式轮播（中间卡片放大指示、两侧缩小退后）；滑动 / 键盘 / 前后按钮 / 圆点选择，点中间卡片或「打开」切换；关闭单个、全部关闭、移到上屏 / 移到下屏；快速上滑回桌面。
3. **应用抽屉（面板内，不替换默认桌面）**：所有应用网格；点击按应用记住的启动屏打开；长按选择打开到上屏 / 下屏；排序与最近使用记录。
4. **录屏**：上屏 / 下屏 / 双屏拼接；硬件编码；系统内录音频 + 可选麦克风；悬浮计时/停止。
5. **色温校准 + 清理内存 + 焦点锁**：补齐官方控制中心没有或不准的能力，状态可回读。
6. **优雅不臃肿的动画**：跟手、速度继承、可打断；统一物理参数；每个动画都有功能理由；静止时零帧开销（第 8.1 节）。
7. **极致的低占用**：纯 View 自绘、零 Compose、零/极少第三方依赖；APK 体积、常驻内存、空闲 CPU、唤醒次数全部预算化（第 8.2 节）。
8. **自有设计**：控制栏、最近任务、应用抽屉共用一套完整、统一、可辨识的视觉语言与动效，不复刻系统 UI，也不撞脸 DuoGestures / 官方助手。
9. **稳定的工程底座**：下屏自动探测、服务自恢复、权限引导清晰、不联网。

> 第 6、7 条与前几条同为**核心需求**，不是“优化项”；冲突时优先保证动画与性能红线。

### 3.2 非目标（v1.0 明确不做）

- 替换系统桌面 / 默认 Launcher 的桌面页（应用抽屉只做面板内模块）
- 文档 / 攻略阅读器、分屏助手等额外页面
- 边缘 / 四角手势、按键映射、返回键手势
- 输入法替换（系统输入法 + `ime_show_on_second` 已覆盖）
- 跨设备 / PC 串流、模拟器伴侣
- 装饰性 / 炫技动画：无限循环、粒子、全屏模糊、3D 翻转、大面积动态阴影
- 常驻轮询、后台任务、WakeLock、网络（始终不申请 INTERNET；录屏期间允许前台服务通知，结束即停）
- 替换或禁用官方 DualScreenAssistant（与其共存）
- 通用 Android 手机适配（只面向双屏掌机，首版聚焦 Retroid Pocket Duo）

> **范围原则：手势优先的控制中心 + 克制的动画 + 极低占用 + 自有设计。** 任何新想法先记入 P2 待办，不进 v1.0。

---

## 4. 目标用户与场景

### 4.1 用户画像

- 持有双屏安卓掌机（Retroid Pocket Duo 系列 / AYN Thor）的玩家
- 已使用或愿意按引导配置 Shizuku（无线调试 / adb 启动）
- 在意界面审美与手感，希望下屏不只是“副屏”，而是顺手的控制台
- 对卡顿、掉帧、后台耗电、内存膨胀零容忍

### 4.2 典型场景

1. **边玩边调**：上屏游戏 / 视频，下屏想开 Wi‑Fi、关勿扰、切亮度、锁上屏焦点、清内存——顶部下拉控制栏直接完成，不碰实体键、不打断前台应用。
2. **快速切应用**：底部上滑并按住呼出最近任务，左右滑动选中居中放大的卡片，点中间卡片打开 / 关闭 / 移到另一屏；快速上滑回桌面。
3. **下屏开应用**：下拉控制栏进应用抽屉，点图标按上次记住的屏幕打开，长按选“打开到上屏 / 下屏”。
4. **录一段**：下拉控制栏点录屏，选上屏 / 下屏 / 双屏拼接 + 内录 + 麦克风，悬浮条计时与停止。
5. **校色与排障**：全部控制页里调下屏色温 / 饱和度，清理内存，切性能 / 风扇 / 刷新率。
6. **误触兜底**：轻点手势条不吞点击，把点击补发给下面的应用。
7. **挂一整天**：不操作时进程完全安静（无定时器、无唤醒、CPU≈0）；无论何时滑动，响应依然跟手。

---

## 5. 功能规格（v1.0）

### 5.1 下屏下拉控制栏

**触发与手势**

- 热区：下屏顶部边缘全宽透明手势条，默认高度 `24dp`（可调 16–40dp），可在设置中整体关闭
- 仅识别**向下拖动**；轻点不消费，经 Shizuku 执行 `input -d <lowerDisplayId> tap x y` 在同位置补发点击（注入前临时关闭手势条 touchable，避免自己吃到注入事件）
- 拖动：越过 touch slop 后面板 1:1 跟手；展开进度 `p = clamp((dy - slop) / (settleHeight - slop), 0, 1)`
- 释放：`p ≥ 0.30` 或向下速度超过阈值 → 从**当前进度与速度**出发弹簧吸附展开；否则临界阻尼回弹收起（禁止归零重来）
- 收起：面板内向上滑动 / 向下快速甩动 / 点击遮罩——收起动画可被随时打断
- 全程不抢上屏焦点；面板窗口只在下屏显示

**展开形态（v0.4 交互改版）**

- 下屏顶部下滑的浮层面板，圆角 + 自有背景材质；默认高度约下屏高度 `77%`（可调）
- **横向分页（三页）**：`通知列表（左）⇄ 控制栏主页面（中）⇄ 全部控制（右）`。在控制栏主页面**向左滑动**进入全部控制页、**向右滑动**进入通知列表页；在通知列表左滑（或点「控制栏」/ 点遮罩）回到主页面；在全部控制页右滑逐级返回；点「全部控制」按钮、键盘 ←/→ 同样可切换
- **下滑展开更多磁贴**（替代原磁贴翻页圆点）：在控制栏主页面拖动底部抓手**下滑**，面板高度从默认展开到 `100%`，占满原本的遮罩区域，露出「更多磁贴」区（7 个系统控制磁贴）；「更多磁贴」直接衔接在快捷开关下方、位于亮度/音量滑杆上方（**无单独标题/分隔行**）；**上滑**（或点抓手）收起到默认高度。拖动过程 1:1 跟手，松手按行程阈值吸附
- 打开时下屏其余区域压暗（遮罩透明度由设计定），点击遮罩收起（在全部控制页点遮罩先回到主页面）
- 面板打开 / 展开 / 录屏时隐藏底层手势条，避免遮挡

**主页面内容（自上而下）**

| 区块 | 内容 | 说明 |
|---|---|---|
| 状态行 | 时间、日期、电量、实时网速、Wi‑Fi / 蓝牙 / 勿扰等状态图标；通知图标（可选） | 系统 API / Shizuku `settings` / `dumpsys`；通知图标需通知使用权 |
| 快捷磁贴 | 默认 8 项（快捷开关，见下表）；下滑展开后在快捷开关与亮度/音量滑杆之间直接衔接显示「更多磁贴」7 项（系统控制，见下表，无单独标题行） | 磁贴可显隐/排序 |
| 更多磁贴 | 下滑展开后在快捷开关与滑杆之间直接衔接显示 7 项（系统控制，见下表，无单独标题行） | 见下表 |
| 滑杆 | 双屏亮度、媒体音量（完整的分屏亮度 / 音量在 全部控制 → 屏幕） | 对应官方屏幕控制 |
| 媒体控制器 | 专辑封面、歌名 / 歌手、播放进度（可点击跳转 / 拖动）、上一首 / 播放暂停 / 下一首 | 位于滑杆下方、底部按钮上方；MediaSessionManager（需通知使用权）；**始终显示**，无会话时占位「暂无播放 / 未检测到媒体会话」并禁用按钮（M5 已实机实现） |
| 底部入口 | 全部控制（→ 左滑进入）、应用抽屉、设置、收起；底部抓手：下滑展开更多磁贴 | |

**快捷磁贴清单（v1.0）**

| 磁贴 | 行为 | 数据/命令来源 |
|---|---|---|
| Wi‑Fi | 点击切换，回读状态 | `cmd wifi set-wifi-enabled` |
| 蓝牙 | 点击切换，回读状态 | `cmd bluetooth_manager` |
| 勿扰 | 点击切换，回读状态 | `cmd notification` |
| 飞行模式 | 点击切换，回读状态 | `cmd connectivity` / `settings global airplane_mode_on` |
| 自动旋转 | 点击切换 | `settings put system accelerometer_rotation` / `cmd uimode` |
| 静音 | 静音 / 恢复 | `AudioManager` / `cmd audio` |
| 截屏 | 截取当前下屏（可选上屏）到相册 | `screencap` / 系统截图服务 |
| 录屏 | 打开录屏控制（开始/停止、目标屏、音频） | 5.1.7 |
| 性能模式 | 循环或进二级面板：标准 / 性能 / 高性能 | `settings put system performance_mode`（实机 0/1/2，无省电档） |
| 风扇 | 进二级面板 / 循环模式：智能 / 安静 / 强冷 / 关闭 | `settings put system fan_mode`（实机 4/1/5/0） |
| 刷新率 | 60 / 120 切换 | `settings put system min_refresh_rate` / `peak_refresh_rate` |
| 焦点锁 | 自动 / 锁上屏 / 锁下屏 | `screen_focus_lock` / `enable_system_key_focus_lock` |
| 清理内存 | 一键清理并提示释放量 | `am kill-all` / `pm trim-caches`（待验证） |
| 色温 | 进全部控制 → 显示 | 5.1.8 |
| 应用抽屉 | 打开应用抽屉面板 | 5.3 |

- 磁贴交互：点击切换，状态即时更新（含 loading 态）；失败有提示并回读真实状态
- 区块/磁贴显隐与顺序：设置页勾选显隐；拖拽排序列为 P2

**5.1.5 全部控制页（控制栏横向标签页）**

- 入口：控制栏主页面左滑 / 点「全部控制」；顶部为横向标签条：**屏幕 / 性能 / 显示 / 工具**，支持点击与左右滑动切换（在第一标签继续右滑回到主页面），左上「控制栏」返回

| 标签 | 内容 |
|---|---|
| 屏幕 | 双屏模式（双屏同显 / 仅上屏 / 仅下屏）；亮度（双屏 / 主屏 / 副屏）；音量（主屏 / 副屏 / 媒体） |
| 性能 | 性能模式（标准 / 性能 / 高性能）、风扇（智能 / 安静 / 强冷 / 关闭）、刷新率（120 / 60 Hz）、焦点锁（自动 / 锁上屏 / 锁下屏）、清理内存（释放并报告，含后台任务数 / 可用内存） |
| 显示 | 色温校准（上屏 / 下屏色温、饱和度；实时预览、保存、重启与休眠后自动恢复）、**恢复默认**按钮（一键恢复上屏色温 6500K / 下屏色温 6900K / 上屏饱和度 100% / 下屏饱和度 96%） |
| 工具 | 音频路由（自动 / 扬声器 / 蓝牙耳机）、录屏设置（目标屏 上/下/双屏拼接、帧率 30/60、内录/麦克风开关）、应用抽屉（按应用启动屏管理、排序） |

**5.1.6 通知列表（控制栏主页面右滑进入）**

- 进入：在控制栏主页面**向右滑动**（或键盘 →）；在通知列表**左滑**（或点「控制栏」/ 点遮罩 / 键盘 ←）回到主页面
- 顶部：‹ 控制栏 | 标题「通知」+ 条数 | 全部清除 | ✕
- 内容：通知卡片列表（应用图标 + 应用名 + 时间 + 标题 + 正文单行截断，纸感卡片样式）；**点击卡片**打开对应应用并清除该通知；卡片右侧 ✕ 清除单条；「全部清除」清空全部；无通知时显示空态「没有新通知」；列表超出时内部滚动
- 数据：Android NotificationListenerService（通知使用权，可选权限；未授权时显示引导提示，不展示通知）；不常驻监听，仅在面板打开时刷新
- 真机实现（M5）：`DuoNotificationListener`（NotificationListenerService）+ `NotificationStore`；未授权显示「开启通知使用权」引导态（Shizuku `cmd notification allow_listener` 一键授予，失败回退系统设置页）；卡片列表 / 空态 / 权限引导态三种状态；列表支持内部滚动（M5 已实机验证）

**5.1.7 录屏**

- 目标：上屏 / 下屏 / 双屏拼接（自动拼接，具体布局设计阶段定）
- 编码：MediaCodec 硬件 H.264（30/60fps），系统内录音频（AudioPlaybackCapture）+ 可选麦克风混音；保存到 `Movies/DuoGlide/`
- 入口：控制栏「录屏」磁贴 / 二级面板；开始前按系统要求走一次 MediaProjection 授权
- 进行中：悬浮计时/停止条 + 前台服务通知（仅录屏期间存在，类型 `mediaProjection`）；录屏结束立即停止服务与通知
- 约束：不后台静默录屏；不申请 INTERNET；异常（编码错误/存储不足/被系统中断）停止并提示

**5.1.8 色温校准**

- 上屏（display 0）与下屏（display 2）分别调节：色温 / RGB 增益 / 饱和度（具体参数设计阶段定）
- 实时预览；保存后在重启、休眠唤醒后自动恢复；支持一键重置
- 实现机制实机验证（`cmd color_display` 全局/按包饱和度、SurfaceControl 色彩矩阵、系统设置等；参考 DuoTune 的免 root 思路）

**5.1.9 系统控制映射（实现与审计用）**

| 能力 | 实现 |
|---|---|
| 双屏模式 | `settings put system dual_screen_display_mode 0/1/2` |
| 亮度 | `screen_brightness`（主屏）+ `dual_screen_brightness_level`（双屏联动）；分屏独立亮度机制待 Spike 验证（`cmd display set-brightness` / vendor 接口） |
| 音量 | `AudioManager.setStreamVolume`（媒体）+ `secondary_screen_volume_level`（副屏） |
| 性能模式 | `settings put system performance_mode` |
| 风扇 | `settings put system fan_mode` / `fan_speed_percent` / `fan_speed_slew_mode` |
| 刷新率 | `settings put system min_refresh_rate` / `peak_refresh_rate`（60 / 120） |
| 焦点锁 | `settings put system screen_focus_lock` / `enable_system_key_focus_lock`；触控锁待验证 |
| 快捷开关 | `cmd wifi` / `cmd bluetooth_manager` / `cmd notification` / `cmd connectivity` / `cmd uimode` / `settings` |
| 截屏 | `screencap -d <displayId>` 或系统截图服务（实机验证） |
| 清理内存 | `am kill-all` / `pm trim-caches`（实机验证） |
| 任务 | `am stack list` / `am start --display <d> --activity-reorder-to-front -n pkg/cls` / `am stack remove <rootId>` / `am display move-stack` |
| 轻点补发 | `input -d <displayId> tap x y` |

**边界**

- 下屏旋转 / 分辨率变化、display 重连：重新计算热区与面板尺寸
- 下屏存在 Presentation 窗口（双屏游戏）时，overlay 层级需实机验证
- 下屏熄屏 / 无下屏：不挂载，设置页给出原因
- 所有系统键值写入后回读校准；写入失败给出提示并降级

### 5.2 下屏最近任务中心（上滑并按住）

**触发与手势状态机**

`idle → armed → dragging → holding → fired`

| 阶段 | 条件 | 反馈 |
|---|---|---|
| `armed` | 手指按下底部手势条 | 手势条微亮（可选） |
| `dragging` | 上滑超过阈值：默认 `48dp` 或 `15%` 屏高，取较大值 | 底部轨道随位移充能；越过阈值轻震一次（tick），进入 `armed`（能量满格，可继续上滑，计时不开始） |
| `holding` | 越过阈值后手指停住（静止 ≥ 48ms 才开始计时），停在原地的位移容差 `8dp`，持续按住；默认 hold 判定 `380ms`（可调 250–600ms） | 轨道 / 进度环填充，手指微移在容差内不打断 |
| `fired` | hold 计时完成 | 一次确认震动 → 面板自下而上展开（≤ 320ms） |
| 取消 | 提前松手（无上甩速度） / 充能中移出容差 / 滑回阈值以下 | 临界阻尼回弹归零（无过冲），无任何动作 |

- **快速上滑不按住**（未触发 `fired`，且向上速度 ≥ `500dp/s`，含越过阈值后继续上滑直接抬手）：默认**回桌面**（已定）
- 轻点：同控制栏，`input -d <id> tap` 补发，不吞底部控件
- 触发过程必须有连续视觉反馈；动画全程可打断

**面板与卡片**

- 全屏浮层，仅下屏展示；背景压暗（不做实时全屏模糊）
- 布局：**居中放大的游戏选择式轮播（v0.4 改版，已定）**：选中卡片居中并放大（基准 470×548 逻辑像素，scale 1，顶部「当前选中」标记 + 加重硬边阴影）；相邻卡片缩小到 0.8 并下沉退后（opacity 0.74，左右各最多显示 1 张）；其余卡片隐藏
- 卡片数据：**App 截图缩略图（v1.0 必做）** + 应用图标 + 应用名 + 所在屏幕（上/下）徽标 + 「打开 / 移到另一屏 / 关闭」操作；截图来源优先 Spike 系统 TaskSnapshot，失败降级截图缓存 → 应用图标 + 应用色底图（原型中为模拟截图）
- 排序：按前台 / 后台 z-order，前台任务在前
- 选择与切换：左右**滑动**（跟手位移 ×0.58，松手阈值 56px 切换上一张 / 下一张）、键盘 ←/→、底部前后按钮、圆点；**点中间卡片**或「打开」按钮切换；点两侧卡片将其居中选中
- 动画克制：选中切换只动选中卡与相邻卡的位移 / 缩放 / 透明度；不做 3D 翻转 / 视差；首次打开可做 ≤ 3 项 24ms/项的错峰淡入
- 空态：没有任务时隐藏轮播与底部控制条，显示空态 + 「回到桌面」

**操作**

| 操作 | 行为 | 实现 |
|---|---|---|
| 点中间卡片 / 「打开」按钮 | 将任务带到前台（其当前所在屏） | `am start --display <d> --activity-reorder-to-front -n pkg/cls` |
| 点两侧卡片 / 滑动 / ←→ / 前后按钮 / 圆点 | 居中选中上一张 / 下一张任务卡片 | 本地轮播 |
| 卡片上的 ✕ | 关闭该任务，面板保持打开并刷新（选中项自动落到相邻卡片） | `am stack remove <rootId>` |
| 「全部关闭」 | 关闭列表内全部任务（可二次确认） | 循环 `am stack remove` |
| **「移到上屏 / 移到下屏」** | 把该任务整屏移到另一块屏并置前 | `am display move-stack <rootId> <displayId>`（待实机验证参数） |
| 下滑 / 点击空白 / 返回 | 收起面板（≤ 240ms） | 本地动画 |

**数据来源与过滤**

- Shizuku `am stack list` → 解析 `RootTask id=`、`displayId=`、`mActivityType=`、`taskId=`、`topActivity=ComponentInfo{pkg/cls}`、`visible=`；只保留 `standard` 类型
- 排除：桌面（launcher）、SystemUI、`android`、本应用自身
- 应用名 / 图标：PackageManager 读取并内存缓存（按所需尺寸缩放，LRU ≤ 4 MB）

**性能**

- 手势热区与面板全部使用轻量自绘 View；面板 View 懒创建（手指按下瞬间预热容器），**关闭即释放**
- 面板打开后异步拉取任务（单线程 Executor），先展示骨架 / 上次缓存再替换
- 目标：触发到面板首帧可见 ≤ 200ms（热，硬上限 300ms）；任务数据填充 ≤ 400ms；空闲时 0 轮询

### 5.3 应用抽屉（面板内，不替换默认桌面）

- **入口**：控制栏「应用抽屉」磁贴 / 入口；面板内展示，不注册为默认 HOME，不改变现有桌面（Retroid Launcher / 第三方）
- **内容**：所有可启动应用（`CATEGORY_LAUNCHER`）的图标 + 名称网格；排除本应用
- **排序**：名称 / 最近使用 / 使用次数 / 自定义（记录最近使用时间与累计启动次数；未使用过的降序排末尾）
- **点击启动**：按该应用**记住的启动屏**打开——首次默认上屏，之后记住上次成功打开的屏幕；通过 `am start --display <0|2> --activity-reorder-to-front -n pkg/cls`（或等效 ActivityOptions）打开，**不干扰另一块屏的前台应用**
- **长按**：弹出「打开到上屏 / 打开到下屏」两个大按钮（当前记住的屏幕高亮），选择后记住
- **按应用记住启动屏**：仅作用于从本抽屉发起的启动；设置内提供按应用列表可重置 / 清除
- **性能**：图标按目标尺寸 `inSampleSize` 解码并 LRU 缓存（≤ 4 MB）；打开抽屉时异步加载，先出网格骨架
- 不替换系统桌面；桌面页 / 小组件 / 壁纸不属于 v1.0

### 5.4 首次引导与设置

**引导步骤（3 步）**

1. 设备检测（显示识别到的下屏 ID / 分辨率 / 刷新率）
2. 权限授权：开启无障碍服务（跳转系统设置）→ 授权 Shizuku（检测服务状态 / 无线调试指引 / 申请权限）→ 通知使用权（可选）
3. 一键「启用全部功能」→ 返回下屏试手势

**主界面**

- **HTML 原型**：`原型/方向B/DuoGlide-设置与引导.html`（1280×960；左侧 286px 分区导航 + 右侧内容；浅 / 深色纸感；主原型设置按钮直接跳转）
- 状态卡片：无障碍服务、Shizuku、下屏（display 2 · 1280×960 · 320dpi · 120Hz）、通知使用权（可选；缺失时引导并降级）
- 两个功能的总开关与参数
- 设置分区：

| 分区 | 设置项 |
|---|---|
| 通用 | 总开关、主题模式（跟随系统 / 浅色纸感 / 深色纸感）、触感反馈（开关 + 强度）、显示手势提示 |
| 控制栏 | 启用、手势条高度 24dp、展开高度 77%、遮罩透明度、磁贴显隐/排序、上屏联动亮度 |
| 最近任务 | 启用、手势条高度 24dp、触发阈值 48dp、hold 时长 380ms、显示所在屏幕徽标、快速上滑动作（默认回桌面） |
| 应用抽屉 | 排序方式（最近使用 / 名称）、记录最近使用、按应用启动屏记忆列表（点角标切换 + 重置全部） |
| 录屏 | 保存目录、帧率、内录/麦克风默认开关 |
| 色温校准 | 上屏/下屏参数、重置 |
| 关于与调试 | 版本 / 包名 / 许可 / 仓库 / 隐私声明；显示手势热区（可视化）、导出本地日志（不上传）；Shizuku 命令清单摘要 |

### 5.5 权限与隐私

| 权限 / 能力 | 用途 | 是否必需 |
|---|---|---|
| 无障碍服务 `BIND_ACCESSIBILITY_SERVICE` | 挂载下屏 overlay、接收窗口事件 | 必需 |
| Shizuku | 执行 `am` / `input` / `cmd` / `settings` / `screencap` 等 shell 命令 | 必需 |
| `VIBRATE` | 触感反馈 | 必需 |
| 通知使用权 | 媒体卡播放信息、通知图标 | 可选，缺失时降级 |
| `<queries>`（LAUNCHER intent） | 读取应用名 / 图标 / 应用抽屉 | 必需（不申请 `QUERY_ALL_PACKAGES`） |
| `MODIFY_AUDIO_SETTINGS` | 调节媒体音量 | 必需 |
| `RECORD_AUDIO` + `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PROJECTION` + `POST_NOTIFICATIONS` | 录屏：内录 / 麦克风、录屏前台服务通知 | 录屏时需要（首次录屏引导授权） |
| `INTERNET` | — | **不申请** |
| `MANAGE_EXTERNAL_STORAGE` | — | **不需要** |

- 所有设置与缓存仅存本机（SharedPreferences / 内存）
- Shell 命令：参数全部来自代码与已校验的 pkg/component（正则白名单），不拼接用户输入，不执行任意用户命令
- README 与设置页列出全部 Shizuku 命令清单，便于审计

---

## 6. 技术方案

### 6.1 技术选型

> 选型的第一原则：**为“极致低占用”服务**。每一项依赖都要用体积、内存、帧时间说话。

| 层 | 选型 | 说明 |
|---|---|---|
| 语言 | Kotlin | 与 DuoDock 技术栈一致；不引额外语言运行时 |
| UI | **纯 Android View + Canvas 自绘**（overlay 与设置页均不引入 Compose） | 体积最小、内存可控、完全掌控动画；规避 ComposeView 在无障碍 overlay 里的生命周期兼容问题 |
| 动画 | **自研轻量弹簧 / 缓动工具**（Choreographer 帧驱动，约 100 行；与 `androidx.dynamicanimation` 二选一，按实测体积定） | 静止时 0 帧回调；参数全局统一集中定义 |
| 状态 | 轻量 StateHolder + 回调（主线程） | 单向数据流，不引状态框架 |
| 并发 | **单线程 Executor（Shizuku IO）+ 主线程 Handler** | 不引入协程库；IO 永不阻塞 UI |
| 持久化 | **SharedPreferences** | 不引 DataStore / 序列化库 |
| 权限 | Shizuku `13.1.5`（`api` + `provider` + `aidl`） | 与已验证方案一致 |
| 录屏 | MediaProjection + MediaCodec（H.264）+ AudioPlaybackCapture + AudioRecord（麦克风混音） | 平台 API，不引第三方录屏库 |
| 色彩 | `cmd color_display` / SurfaceControl 色彩矩阵（Spike 验证） | 不引第三方库 |
| 构建 | Gradle KTS + Version Catalog，JDK 17 | |
| SDK | minSdk 30 / targetSdk 36 / compileSdk 36 | |
| 依赖策略 | 白名单：仅 Shizuku 三件；**无第三方 UI 库**；新增依赖必须过第 8.2 节预算评审 | |
| 压缩 | Release + Debug 均开启 R8 `minifyEnabled` + `shrinkResources` | 保证调试包也小 |

### 6.2 架构

```
┌────────────────────── 设置 / 引导 Activity（原生 View） ──────────────────────┐
│  权限引导 · 状态卡片 · 设置项 (SharedPreferences) · 按应用启动屏管理              │
└───────────────┬────────────────────────────────────────────────────────────────┘
                │ 读写设置 / 请求重载
┌───────────────▼──────────────── GestureAccessibilityService ───────────────────┐
│  DisplayWatcher ── 探测下屏 (DisplayManager，动态 displayId)                       │
│  GestureHost ───── 挂载 2 个 overlay 窗口：顶 / 底手势条（触摸 + 自绘合一）           │
│  GestureDetector ─ 触摸状态机（下拉开合 / 上滑 hold 进度 / 轻点补发）                │
│  PanelHost ─────── 面板 View 宿主（自绘 View，懒创建、关闭即释放）                   │
│  AnimEngine ────── Choreographer 帧驱动 · 弹簧 / 临界阻尼（静止时 0 回调）           │
└──────┬───────────┬───────────┬───────────┬───────────┬───────────────────────┘
       │           │           │           │           │
┌──────▼─────┐ ┌───▼──────┐ ┌──▼───────┐ ┌─▼────────┐ ┌▼──────────────┐
│ core/shell │ │ core/    │ │ feature/ │ │ feature/ │ │ core/recording │
│ Shizuku 封装│ │ system   │ │ controlbar│ │ recents  │ │ MediaProjection│
│ 命令白名单  │ │ 双屏/亮度 │ │ 控制栏    │ │ 最近任务  │ │ + MediaCodec   │
│            │ │ /性能/风扇│ │ + 横向标签│ │ + 移屏    │ │ + AudioCapture │
│            │ │ /焦点/色温│ └──────────┘ └──────────┘ └────────────────┘
│            │ │           │ ┌──────────┐
│            │ │           │ │ feature/ │
│            │ │           │ │ drawer   │
│            │ │           │ │ 应用抽屉  │
└────────────┘ └───────────┘ └──────────┘
```

- 手势层与面板层解耦：`GestureDetector` 只产出事件 / 进度，`PanelHost` 负责挂载、动画、销毁
- `AnimEngine` 只管理“呈现值”（progress / offset / alpha），状态机与呈现值分离，保证任意时刻可打断
- `Shell` 集中所有 Shizuku 命令，返回结构化结果；解析器独立、可单测
- 双屏 / 亮度 / 音量 / 快捷开关 / 性能 / 风扇 / 刷新率 / 焦点 / 色温 拆成 `core/system` 下的控制器，方便替换与降级
- 录屏独立模块 `core/recording`，只在录屏会话存在时运行前台服务
- 屏幕 OFF / 面板关闭时：注销监听、取消动画、释放面板视图，进程回到“完全静止”

### 6.3 关键实现要点

**已验证 / 已探明的技术路线**

- **下屏上下文 / WindowManager**：`createWindowContext(display, TYPE_ACCESSIBILITY_OVERLAY, null)`，失败时回退 `createDisplayContext(display)`；displayId 不写死，设置页可覆盖
- **overlay 窗口（M2 实测，2 窗口）**：常驻 2 个 `TYPE_ACCESSIBILITY_OVERLAY` 窗口（`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS`，透明背景）：① 顶部 24dp 手势条（触摸 + 自绘合一）② 底部 24dp 手势条（触摸 + 自绘合一）；静止时各 1280×48，激活（面板打开 / 展开 / 最近任务）时对应窗口临时扩为全屏，另一窗口同时 `INVISIBLE` + `FLAG_NOT_TOUCHABLE`，不新增窗口。M1 曾用 3 窗口（独立全屏视觉层），M2 合并后 Graphics 内存降约 3.3 MB。面板静态内容（状态行 / 磁贴）用折叠、展开两套 Bitmap 缓存 + 页脚块缓存（仅面板打开期间存在，关闭即 `recycle()`），滑杆实时自绘，动画帧 UI 线程工作 0.4–3 ms。
- **按显示调亮度**：`DisplayManager.setBrightness(displayId, 0..1)` 不在公开 SDK 中，且直接写 `dual_screen_brightness_level` 不会立刻改背光；通过 `ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display"))` 以 shell 身份调用 `IDisplayManager` 的 `setBrightness` 事务（RP Duo Android 16 实测事务码 36，另有回退），拖动滑杆时实时改上下屏背光，松手后写 `dual_screen_brightness_level` + `screen_brightness` 持久化
- **最近任务 TaskSnapshot（M3 Spike 通过，主截图源）**：shell 侧 `app_process`（`CLASSPATH=<base.apk>` 运行 `SnapshotCli`）反射调用 `IActivityTaskManager.getTaskSnapshot(taskId,false)`（后台任务命中缓存）/ `takeTaskSnapshot(taskId,false)`（前台任务现场抓取）→ `TaskSnapshot.getHardwareBuffer()` → `Bitmap.wrapHardwareBuffer` → 480px JPEG 写入应用外置缓存 `Android/data/com.sour.duoglide/cache/recents_snap/`（shell 可写）→ 应用后台线程解码装载；降级为应用色底 + 图标。`am stack list`（Android 16：`RootTask id=… displayId=…` + `configuration={… mActivityType=…}` + `taskId=… pkg/cls … visible=… topActivity=ComponentInfo{…}`）解析后只保留 `standard` 并排除桌面/SystemUI/android/自身；`am stack remove <rootId>` 等系统移除为异步，关闭单个/全部关闭成功后本地立即移除卡片；`am display move-stack <rootId> <displayId>` 实机可用
- **系统控制命令（M2 实测）**：`cmd wifi set-wifi-enabled enabled|disabled`、`cmd bluetooth_manager enable|disable`、`cmd notification set_dnd on|off`（zen_mode 0↔2）、`cmd connectivity airplane-mode enable|disable`、`settings put system performance_mode 0/1/2`（标准/性能/高性能）、`fan_mode 4/1/5/0`（智能/安静/强冷/关闭）、`min_refresh_rate` + `peak_refresh_rate` 120/60、`screen_focus_lock` + `enable_system_key_focus_lock`（自动 0/0、锁上屏 1/1、锁下屏 2/1）、`am kill-all; pm trim-caches 999999G`（清内存）、`screencap -p -d <SF id>` 保存到 `/sdcard/Pictures/DuoGlide/` + 媒体扫描广播（截屏）
- **轻点补发**：先把手势条 touchable 设为 false，再 `input -d <displayId> tap x y`；注入命令返回后约 80ms 恢复，另有 1.5s 兜底恢复（M1 实现）
- **系统键值（实机确认存在）**：`dual_screen_display_mode`、`dual_screen_brightness_level`、`screen_brightness`、`secondary_screen_volume_level`、`performance_mode`、`fan_mode`、`fan_speed_percent`、`fan_speed_slew_mode`、`min_refresh_rate`、`peak_refresh_rate`、`screen_focus_lock`、`enable_system_key_focus_lock`、`ime_show_on_second`、`second_disable_back_gesture`；`bl_power` 位于 `/sys/class/backlight/panel{0,1}-backlight/`（root-only，不直接写）
- **任务列表**：解析 `am stack list`；切换前台 `am start --display <d> --activity-reorder-to-front -n pkg/cls`；移除 `am stack remove <rootId>`；移屏 `am display move-stack`
- **Shizuku 生命周期**：监听 binder 状态；服务重启后重新 attach 所有窗口

**需要早期验证的 Spike 项**

| 验证项 | 目的 | 备选方案 |
|---|---|---|
| 自绘弹簧动画（Choreographer）在 overlay 中的帧率 / 功耗 | 确认动画达标 | `ViewPropertyAnimator` / 减少动画元素 |
| 手势条静止时进程唤醒为 0 | 验证低占用 | 调整订阅类型 / 移除多余监听 |
| 无障碍 overlay 在 Presentation 窗口之上的层级表现 | 双屏游戏可用性 | 提示或限制 |
| 写 `dual_screen_display_mode` / `screen_focus_lock` / `performance_mode` / `fan_mode` / 刷新率键的实际效果与回读 | 系统控制可用性 | 厂商接口 / 降级提示 |
| 分屏独立亮度（主屏 / 副屏各自滑杆）的 Shizuku 可控方式 | 复刻官方三档亮度 | `cmd display set-brightness` / `dual_screen_brightness_level` / vendor 接口 |
| 焦点锁与触控锁（`sys.temp.disabled.touch`）行为 | 焦点锁磁贴 | 仅 `screen_focus_lock` |
| `am display move-stack` 参数与在双屏上的效果 | 最近任务「移到上/下屏」 | 记录并降级为提示 |
| 按应用记住启动屏：`am start --display` 对已运行/未运行应用的行为 | 应用抽屉启动 | 先 `am display move-stack` 或 `am start --activity-reorder-to-front` |
| 清理内存的有效命令（`am kill-all` / `pm trim-caches`） | 清理内存磁贴 | `ActivityManager.killBackgroundProcesses` |
| 截屏命令（`screencap -d <id>` / 系统截图服务） | 截屏磁贴 | 系统截图广播 |
| 录屏：MediaProjection + 双屏拼接 + 内录 + 麦克风 | 录屏模块可行性 | 先单屏内录，双屏拼接后续里程碑 |
| 最近任务截图来源（Shizuku 调 IActivityTaskManager.getTaskSnapshot / TaskSnapshot 等） | 原生风格截图卡片（首选路线） | 失败时降级：上次截图缓存 → 应用图标 + 应用色底图 |
| 色温校准：`cmd color_display` / SurfaceControl 矩阵在双屏、重启后的持久化 | 色温模块可行性 | 仅饱和度 / 或降级为全局饱和度 |
| `am stack list` 输出格式 | 解析稳定性 | `dumpsys activity recents` 备选 + fixture 单测 |
| 媒体卡数据源：MediaSessionManager vs `dumpsys media_session` | 稳定性与权限成本 | 先不做媒体卡（M4 再定） |

### 6.4 项目结构

```
DuoGlide/
├─ app/
│  ├─ build.gradle.kts
│  └─ src/
│     ├─ main/
│     │  ├─ AndroidManifest.xml
│     │  ├─ java/com/sour/duoglide/
│     │  │  ├─ MainActivity.kt              设置与引导（原生 View）
│     │  │  ├─ service/GestureAccessibilityService.kt
│     │  │  ├─ overlay/                      GestureHost / PanelHost / WindowFactory
│     │  │  ├─ gesture/                      GestureDetector 状态机、手势条 View
│     │  │  ├─ feature/controlbar/           控制栏自绘 UI + 二级面板 + StateHolder
│     │  │  ├─ feature/recents/              最近任务自绘 UI + StateHolder
│     │  │  ├─ feature/drawer/               应用抽屉自绘 UI + StateHolder
│     │  │  ├─ core/anim/                    弹簧 / 缓动 / Choreographer 帧驱动
│     │  │  ├─ core/display/                 DisplayWatcher
│     │  │  ├─ core/shell/                   Shizuku 会话、命令封装、输出解析器
│     │  │  ├─ core/tasks/                   TaskRepository、RootTask 模型
│     │  │  ├─ core/apps/                    AppRepository、启动屏记忆
│     │  │  ├─ core/system/                  Display / Brightness / Volume / Toggles / Perf / Fan / Refresh / Focus / Color / Fps
│     │  │  ├─ core/recording/               ScreenRecorder、编码/混音/拼接
│     │  │  ├─ core/prefs/                   SharedPreferences 设置
│     │  │  └─ ui/                           设计令牌、自绘组件（Tile / Slider / Sheet / 轨道）
│     │  └─ res/xml/accessibility_service_config.xml
│     ├─ test/                               解析器 / 状态机 / 弹簧求解单测（含真机 dump fixture）
│     └─ androidTest/                        （可选）性能基准与 UI 冒烟
├─ tools/perf/                               性能预算采集脚本（adb meminfo / gfxinfo / top）
├─ docs/
│  ├─ PROJECT.md         ← 本文档
│  ├─ DESIGN.md          ← 视觉与动效规范（待写）
│  ├─ perf/              ← 每个里程碑的实测记录表
│  └─ adr/               ← 关键决策记录
├─ gradle/libs.versions.toml
├─ build.gradle.kts
├─ settings.gradle.kts
├─ .github/workflows/release.yml
├─ LICENSE
└─ README.md
```

### 6.5 构建与发布

- `./gradlew assembleDebug` / `./gradlew assembleRelease`（R8 + shrinkResources）
- 签名：建议生成项目自有 keystore，通过 GitHub Secrets 注入 CI，不长期使用 debug 签名
- GitHub Actions：push tag `v*` → 运行单测 → 检查 **APK 体积预算（超 2 MB 失败）** → 构建 release APK → 创建 GitHub Release
- 版本：SemVer；`v0.x` 预发布，`v1.0.0` 为首个正式版
- CI 附加：`./gradlew test`、`lint`（不为省事关掉 `abortOnError`，除非有记录）
- 每个里程碑结束提交 `docs/perf/<version>.md` 实测表（见 8.4）

---

## 7. 视觉与交互设计（自有设计语言）

> 具体视觉稿在 `docs/DESIGN.md` 与设计稿中定稿；本节锁定原则与必须遵守的规范。动画与性能红线见第 8 节（优先级更高）。

### 7.1 设计原则

1. **为掌机而生**：横屏、双手持握；主要触控目标 ≥ 48dp；磁贴/按钮避开下屏四角最易误触的区域
2. **双屏主次分明**：下屏面板是“控制台 / 甲板”，信息密度适中，视觉上不抢上屏内容；打开时遮罩能一眼区分层次
3. **手势即反馈**：按下、拖动、达阈值、hold 充能、完成——每一阶段都有连续视觉与触感响应，不做“一触即弹”的黑盒
4. **一眼可读**：图标 + 文字/颜色双重编码；强调色只给主操作与当前状态；不堆装饰
5. **拒绝默认味**：面板、磁贴、滑杆、手势轨道全部自绘 / 自定义样式，不直接使用 Material 默认组件外观
6. **克制的动效**：只动必要元素与必要属性；统一物理参数；同一时刻只让必要的元素动（规范见第 8.1 节）
7. **一致的面板**：控制栏、最近任务、应用抽屉共用同一套颜色、圆角、材质、字体与动效语言，一眼看出是同一个产品
8. **轻量即设计**：不靠模糊、重阴影、大图层堆质感；用色彩、留白、描边与动效节奏做出高级感（这也是低占用的前提）

### 7.2 与 DuoGestures / 官方助手的视觉区隔

- DuoGestures：浅灰页面 + 白色浮层卡片 + 青绿强调色、圆角白卡列表
- 官方 DualScreenAssistant：深灰底 + 卡片 + 橙色高亮图标
- DuoGlide：**不采用**以上配色与卡片语言；视觉方向为**自定义参考**（参考图 / 关键词 / 色板待提供），设计阶段直接出稿

### 7.3 视觉方向

- 已选定：**方案 B · 纸感 Field Notes**（暖纸 `#F4EDDD` / 纸白 `#FBF6EA` + 墨 `#1D1B17` + 朱红 `#D1442B` + 宋体标题 + 2px 墨线 + 硬边偏移阴影 + 印章 / 方格纸）；方向 A（夜航）、C（街机）与三方向对比页已删除
- 主题（2026-12-21 增补）：同时提供 **浅色纸感** 与 **深色纸感**（暖炭灰多层纸面：底纸 `#24221F` → 面板 `#2A2723–#36322C` → 磁贴/卡片 `#322F2A–#36332E`，米白墨 `#DEDACF`，珊瑚朱红 `#E7735A`；避免纯黑与硬对比）；设置可选 跟随系统 / 浅色 / 深色；原型页头有「自动 / 浅色 / 深色」切换
- 样片：`原型/方向B/DuoGlide-方向B-纸感.html`（1280×960 可交互原型，`原型/index.html` 自动跳转）；设计令牌与组件规范固化在 `docs/DESIGN.md`
- 交互结构（2026-12-21 定）：控制栏为横向分页——`通知列表 ⇄ 控制栏主页面 ⇄ 全部控制页`（全部控制为横向标签页：屏幕 / 性能 / 显示 / 工具；主页面左滑进全部控制、右滑进通知列表）；控制栏主页面**下滑展开**占满全屏显示「更多磁贴」（替代磁贴翻页圆点）；主页面含**媒体控制器**
- **HTML 设计稿先行**（2026-12-21 用户指定）：任何新 UI / 交互 / 视觉调整先在 `原型/` 产出可交互 HTML 设计稿供用户筛选确认，再进入 Android 自绘实现
- 材质提示：预算内（8.2）优先用**纯色 + 细描边 + 轻量 alpha 层**表达质感；真实模糊（RenderEffect）与大面积阴影会增加 GPU / 内存开销，v1 默认不用（纸感的硬边偏移阴影用自绘矩形/路径实现，不用 blur）

### 7.4 交互反馈清单（场景 → 动效映射；参数受 8.1 约束）

| 场景 | 动效 | 触感 |
|---|---|---|
| 顶部下拉拖动 | 面板 1:1 跟手，遮罩随进度渐显；内容区内位移 ≤ 8dp | 越过阈值轻震一次（tick） |
| 控制栏吸附展开 | 弹簧 ≤ 320ms，速度继承当前手指速度，过冲 ≤ 6% | 无 |
| 控制栏收起 | 临界阻尼 ≤ 240ms，无过冲 | 无 |
| 磁贴切换 | 120ms 缩放 0.96 → 1 + 状态色过渡；不触发 layout | 轻点震（click） |
| 滑杆拖动 | 1:1 跟手，拇指放大 120ms；数值实时回读 | 无 |
| 底部上滑达阈值 | 手势轨道点亮 / 填充至阈值 | tick |
| hold 充能 | 轨道 / 进度环填充 380ms，容差内微移不打断 | 完成后一次确认震 |
| 最近任务展开 | 选中卡居中放大，相邻卡错峰淡入并缩小退后，总 ≤ 280ms | 无 |
| 选中切换 / 滑动 | 选中卡与相邻卡的位移 / 缩放 / 透明度 200ms 过渡；拖动时跟手（×0.58） | 无 |
| 关闭任务卡片 | 卡片缩小淡出 180ms，余下卡片 240ms 重新居中 | 轻点震 |
| 应用抽屉打开 | 网格淡入 ≤ 180ms；滚动不特效 | 无 |
| 录屏中 | 悬浮条淡入 ≤ 180ms，计时数字仅 1Hz 更新 | 无 |
| 遮罩 | 淡入 ≤ 180ms / 淡出 ≤ 160ms | 无 |
| 通知列表进入 / 返回 | 与横向分页一致（跟手 ×0.26、阈值 72px、200ms 过渡） | 无 |
| 清除通知 | 卡片淡出 160ms，余下卡片重排 200ms | 轻点震 |
| 媒体播放 / 暂停 / 切歌 | 按钮状态色 120ms；进度条 1Hz 更新（仅播放中） | 轻点震 |

### 7.5 设计自查清单（每次 UI 改动）

- [ ] 下屏 1280×960 与其他目标分辨率下无截断 / 重叠
- [ ] 所有可点击目标 ≥ 48dp；最小字号 ≥ 12sp（正文 ≥ 14sp）
- [ ] 深 / 浅主题下对比度达标（正文 ≥ 4.5:1）
- [ ] 手势每个阶段都有反馈；取消路径明确
- [ ] 与 DuoGestures、官方助手并排对比，能一眼看出是不同的设计
- [ ] 动画符合 8.1（跟手、速度继承、可打断、无禁止项）
- [ ] 未引入 8.2 禁止的高开销视觉效果（全屏模糊、重阴影叠加等）
- [ ] 60fps 无明显掉帧（面板展开 / 滚动）

---

## 8. 动画与性能红线（核心约束）

> 这两项不是“优化项”，而是与功能同级的核心需求。任何里程碑、任何 PR 不得突破；如与功能冲突，优先保证本节。

### 8.1 动画宪章：优雅、不臃肿

**判断标准：每个动画必须至少满足一条，否则删掉**

1. **跟手反馈**：告诉用户“我接到了你的手指”
2. **空间关系**：告诉用户“面板从哪来、到哪去”
3. **状态确认**：告诉用户“操作已生效”

**硬规则**

- **手指驱动优先**：拖动阶段 1:1 跟手（`progress = clamp((dy - slop) / (threshold - slop), 0, 1)`）；松手后从**当前呈现值与当前速度**出发做弹簧 / 减速，禁止归零重来（速度继承是无跳变的关键）
- **可打断（interruptible）**：任何动画可被新手势 / 点击 / 状态变化立即接管，新动画从当前呈现值继续；状态机与呈现值分离
- **统一物理参数**，集中定义在 `core/anim`：

  | 档位 | 参数（质量 = 1） | 实测时长（120Hz） | 过冲 | 用途 |
  |---|---|---|---|---|
  | 标准 STANDARD | stiffness 350 / dampingRatio 0.85 | ≈ 300ms | ≈ 0.16% | 面板吸附展开 |
  | 快速 FAST | stiffness 1800 / dampingRatio 0.9 | ≈ 175ms | ≈ 0% | 磁贴、按钮、卡片状态 |
  | 临界阻尼 CRITICAL | stiffness 2000 / dampingRatio 1.0 | ≈ 208ms | 0（不过冲） | 回弹、取消、收起（不弹） |

  - 求解器：`SpringSolver`（1/240s 固定子步长半隐式欧拉）；收敛判据 `|x − target| ≤ 0.003`（面板 ≈ 2px）且 `|v| ≤ 0.1/s`，直接吸附终态；实测表与预算校验见 `app/src/test/.../SpringSolverTest.kt`
  - 过冲幅度 ≤ 6%，只允许“确认完成”类出现一次；取消 / 关闭一律临界阻尼、无过冲
- **时长上限**：微交互 ≤ 140ms；遮罩淡入 ≤ 180ms / 淡出 ≤ 160ms；面板展开 ≤ 320ms、收起 ≤ 240ms；列表错峰 20–35ms/项、最多 5 项，之后同时出现
- **克制数量**：同屏同时运动的元素组 ≤ 2（如面板 + 遮罩）；单个元素同时动画属性 ≤ 2（如 translateY + alpha）
- **只动便宜属性**：translation / scale / alpha 为主；动画期间不触发 measure / layout（固定尺寸容器 + 内部平移）；不改 padding / margin / 文字大小；颜色过渡只用于小面积状态色
- **禁止清单**：无限循环 / 呼吸动画；粒子；全屏模糊（RenderEffect）；大面积动态阴影 / 多层 elevation 叠加；3D 翻转；列表项逐个弹性回弹；滚动 parallax / 缩放特效（v1）；每帧震动
- **触感克制**：只在“越过阈值”与“完成”两个时刻各震一次，不每帧震
- **尊重系统减少动画**：`Settings.Global.ANIMATOR_DURATION_SCALE == 0` 时直接跳到终态，不做动画
- **零静止开销**：只有动画进行时才注册 Choreographer 帧回调；动画结束即注销；onDraw 零分配（Paint / Path / RectF 预分配复用）

### 8.2 性能与资源预算（硬指标 · v0.3 调整）

| 指标 | 目标 | 硬上限 | 测量条件 / 方法 |
|---|---|---|---|
| Release APK 体积 | ≤ 1.5 MB | **2 MB** | 构建产物（R8 + shrinkResources 后），CI 门禁 |
| 服务常驻内存 PSS | ≤ 50 MB | **80 MB** | `dumpsys meminfo`，面板关闭静止 1 分钟 |
| 面板打开瞬时内存增量 | ≤ 15 MB | 25 MB | 打开前后 PSS 差值 |
| 50 次开合后内存 | 回到基线 ±2 MB | 无持续增长（> 10 MB 视为泄漏） | 脚本循环 50 次后 `meminfo` |
| 空闲 CPU | ≈ 0% | < 0.5%（5 分钟平均） | `top` / `batterystats`，静止 5 分钟 |
| 定时唤醒 | 0 | **0** | `batterystats` Wakeups 增量；代码审查无轮询定时器 |
| 触摸到首帧反馈 | ≤ 1 帧 | 2 帧 | 120fps 录屏逐帧 / logcat 打点 |
| 手势跟手掉帧 | 0 | janky < 1% | `dumpsys gfxinfo` framestats |
| 动画单帧主线程耗时 | ≤ 4 ms（60Hz） | 16.6ms 帧预算内 | gfxinfo / Perfetto |
| 触发到面板首帧可见（热） | ≤ 200 ms | 300 ms | logcat 打点：hold 完成 → 首帧 draw |
| 首次数据填充（任务/状态） | ≤ 400 ms | 800 ms | 骨架先出、数据后到 |
| 设置页冷启动首帧 | — | ≤ 500 ms | `am start -W` |
| 常驻窗口数 | 2（顶 / 底手势条，触摸 + 自绘合一） | 面板关闭时 2；打开面板 / 展开 / 最近任务 / toast 不新增窗口（对应窗口临时扩为全屏）；录屏中 +1 悬浮条 | `dumpsys window` 自查 |
| 轮询 | **0** | **0** | 面板不可见时不注册任何定时器；数据只在打开 / 操作时按需刷新 |
| WakeLock / 后台网络 / 前台服务通知 | 无 | 仅录屏期间允许前台服务（mediaProjection 类型）+ 通知 | Manifest + 代码审查；不申请 INTERNET |
| Shizuku 调用 | 单次刷新 ≤ 2 条命令 | ≤ 4 条 | 打开面板时合并；单条超时 5s；失败降级 |
| 录屏期间资源 | 硬件编码，内存增量 ≤ 40 MB | ≤ 60 MB | 录屏会话单独记录，不计入常驻基线 |

**按需刷新原则**

- **面板不可见 = 不存在**：关闭即停止绘制 / 释放面板视图、取消动画、注销监听；屏幕 OFF 同样停止一切监听与动画（M1 占位面板复用同一全屏自绘层，不额外创建 View）
- 打开时并行拉取 + 缓存优先展示：先画骨架 / 上次结果，再用新数据替换
- 应用图标 / 名称 LRU 缓存 ≤ 4 MB（按目标尺寸解码，`inSampleSize`）
- 媒体信息不做进度轮询：只在打开时读取一次（如需进度条用系统回调 / 本地插值，不轮询）
- 磁贴状态：操作后回读一次校准；不做后台定时校准
- 无障碍配置最小化：不申请窗口内容抓取；事件订阅按需，避免无谓唤醒
- 风扇 / 温度等遥测只在对应面板打开时采样，关闭即停

**测量方法（速查）**

```
APK 体积   : ls -l app/build/outputs/apk/release/app-release.apk
常驻内存   : adb shell dumpsys meminfo com.sour.duoglide | grep -E "TOTAL PSS| TOTAL"
空闲 CPU   : adb shell top -b -n 1 -o %CPU,RES | grep duoglide      # 静止 5 分钟后
唤醒       : adb shell dumpsys batterystats com.sour.duoglide | grep -i wakeup
掉帧       : adb shell dumpsys gfxinfo com.sour.duoglide framestats
```

- 测试条件固定：同一台设备（Retroid Pocket Duo）、同一系统版本、亮度 50%、无其他前台应用；每次数据写入 `docs/perf/`

### 8.3 实现纪律

- **不引入 Compose**（overlay 与设置页均用原生 View）；如未来要引入，必须通过 ADR 且不突破 8.2 预算
- **依赖白名单**：只允许 Shizuku 三件；任何新增依赖需在 PR 中注明 APK 增量（R8 后）与运行时开销，由预算评审决定
- **HTML 设计稿先行**：UI / 动效 / 交互改动先在 `原型/` 更新可交互 HTML 样片（纯静态、零外部资源），经用户确认后再落到 Android 自绘代码；`原型/` 同时作为视觉验收基准
- **不做默认桌面**：应用抽屉为面板内模块，不注册 HOME intent
- **线程模型**：主线程只做手势与绘制；Shizuku 调用在单线程 Executor；结果回主线程；`onTouch` / `onDraw` 绝不阻塞、绝不分配对象
- **视图生命周期**：面板 View 默认关闭即释放（不做常驻隐藏窗口）；需要预热时在手指按下瞬间轻量准备容器，内存计入 8.2
- **录屏生命周期**：仅在录屏会话存在前台服务；结束、出错、被中断立即停止并清理通知
- **Release 构建**：R8 + shrinkResources 必开；Debug 也开 minify 保持一致；Release 不打日志
- **预算门禁**：每个里程碑结束提交 `docs/perf/<version>.md` 实测表（设备/系统、APK、PSS、空闲 CPU、jank、触发延迟）；CI 检查 APK 体积超线即失败

---

## 9. 里程碑与交付物

| 阶段 | 内容 | 退出标准 |
|---|---|---|
| **M0 立项与脚手架** | 仓库、README、LICENSE、CI 骨架（含 2 MB 体积门禁）、Gradle 工程、无障碍服务空壳、引导页原型；建立性能基线记录 | 空服务可在下屏挂出透明测试窗口；`docs/perf/v0.0.md` 建立 |
| **M1 手势底座**（已完成 2026-12-21，记录见 `docs/perf/m1.md`） | DisplayWatcher、手势条 overlay、GestureDetector 状态机、**AnimEngine 弹簧原型**（下拉 + 上滑 hold + 轨道动效）；热区调试可视化 | 两个手势实机稳定识别、跟手无跳变；快速上滑回桌面；静止时 0 唤醒；`gfxinfo` 无 janky 帧 —— 均已通过；PSS 52.8 MB 略超 50 MB 目标（上限内），优化排入 M2 |
| **M2 控制栏 MVP + 系统控制**（已完成 2026-12-22，记录见 `docs/perf/m2.md`） | 面板跟手 / 吸附 / 收起、状态行、双屏模式 / 亮度 / 音量、性能 / 风扇 / 刷新率 / 焦点锁 / 清理内存 / 截屏、快捷开关、轻点补发 | 全流程可用，不打断前台应用；系统控制实机生效并可回读；跟手与吸附符合 8.1；触发到首帧 ≤ 300ms —— 已通过（主页面 + 7 更多磁贴 + 滑杆 + 截屏/清内存/快捷开关/刷新率/性能/风扇/焦点锁实机回读；「全部控制」完整标签页与双屏模式/分屏音量在 M5）。已知：Wi‑Fi / 飞行模式未做实机切换（会断无线 adb）、PSS 55.7 MB 仍超 50 MB 目标（上限内） |
| **M3 最近任务 MVP**（已完成 2026-12-22，记录见 `docs/perf/m3.md`） | TaskRepository（解析 + 单测）、原生风格截图卡片 + 居中放大轮播（选中放大 / 相邻退后 / 滑动·键盘·按钮·圆点选择）、切换 / 关闭 / 全部关闭 / 移到上屏 / 移到下屏、空态 | 列表准确；切换、关闭、移屏实测生效；截图来源可用或已降级；数据填充 ≤ 800ms；面板关闭后内存回落 —— 已通过：TaskSnapshot 实机导出真实截图（异步 ~1.4s 到达前降级色底+图标）；列表填充 63–104ms；切换/关闭/全部关闭/移屏/空态/下滑收起/点空白/回到桌面全部实测；关闭后 Graphics 11.9→2.6MB。已知：外接键盘 ←→ 未接；多次开关后 PSS 平台期 63.6MB（超 50MB 目标、低于 80MB 上限；全新进程 29.2MB、单次使用后 45.7MB） |
| **M4 应用抽屉**（暂缓，2026-12-22 用户决定先做控制栏分页/页面/还原） | 应用网格、排序、点击按应用记住屏幕启动、长按选打开到上/下屏、最近使用记录 | 从抽屉启动按记忆屏幕生效且不干扰另一屏；图标缓存 ≤ 4 MB |
| **M5 视觉与动效 + 全部控制页**（部分完成 2026-12-22，记录见 `docs/perf/m5.md`；深色主题 / 完整设置页与 M6 录屏后续补全） | 控制栏三页横向分页（通知 ⇄ 主页面 ⇄ 全部控制：屏幕 / 性能 / 显示 / 工具；含恢复默认）；通知列表接真机通知使用权；媒体控制器接真机 MediaSession（无会话占位）；录屏设置弹层持久化；页面与设计稿 1:1 | 分页 / 标签 / 滚动 / 控件 / 通知 / 媒体 / 录屏设置实机验证通过；色温仅本地保存 + 全局饱和度近似（系统未开放单屏色温写入，见 m5 已知限制）；媒体/通知权限缺失可引导；深色主题与完整 M5 视觉收尾待后续 |
| **M6 录屏** | MediaProjection 授权、MediaCodec 硬件编码、上/下/双屏拼接、内录 + 麦克风混音、悬浮计时/停止、通知停止 | 三种目标与混音实测可播；录屏结束服务/通知/内存完全释放 |
| **M7 设置与稳定** | 完整设置页、引导、Shizuku 断连恢复、display 变化重建、错误提示、应用抽屉/启动屏管理 | 首次可用流程 ≤ 3 步；5 分钟静止 CPU < 0.5%；50 次开合无泄漏；异常可自愈 |
| **M8 v1.0 发布** | README（截图 / GIF / 权限 / 命令清单 / 已知限制）、Release APK | 第 10 节验收标准全部通过；8.2 全部达标；`docs/perf/v1.0.md` 归档 |

---

## 10. 验收标准（v1.0）

**功能**

- [ ] 下屏顶部下拉跟手呼出控制栏；轻点 / 快速滑动不误触；收起顺畅
- [ ] 快捷开关（Wi‑Fi、蓝牙、勿扰、飞行、旋转、静音、截屏）真实生效；失败有提示
- [ ] 双屏模式（双屏同显/仅上屏/仅下屏）、三档亮度、主/副屏音量、性能模式、风扇、刷新率、焦点锁、清理内存全部真实生效并可回读
- [ ] 色温校准上/下屏分别生效，重启/休眠后恢复
- [ ] 录屏：上屏 / 下屏 / 双屏拼接 + 内录 + 麦克风；悬浮条可停止；保存到相册/目录
- [ ] 媒体卡显示与上一首/播放暂停/下一首生效（有通知使用权时）
- [ ] 下屏底部上滑并按住呼出最近任务中心；提前松手取消；hold 进度可见；轻点不吞；快速上滑回桌面
- [ ] 最近任务横向大卡片准确；点击切换、单个关闭、全部关闭、移到上屏/下屏生效
- [ ] 应用抽屉：所有可启动应用；点击按应用记住的屏幕打开；长按选打开到上屏/下屏；不干扰另一屏
- [ ] 上屏完全不受两个手势影响
- [ ] 轻点手势条：下层应用能收到点击（补发）

**动画（第 8.1 节）**

- [ ] 拖动阶段 1:1 跟手；松手速度继承、无跳变；任意时刻可被打断 / 反向
- [ ] 所有动画符合参数表：时长上限、过冲 ≤ 6%、同时运动元素 ≤ 2 组
- [ ] 无禁止清单中的任何动画（无无限循环、无模糊、无粒子等）
- [ ] 系统关闭动画（duration scale = 0）时直接到终态
- [ ] 实机走查：展开 / 收起 / 滚动 60fps，无可见掉帧

**性能（第 8.2 节）**

- [ ] Release APK ≤ 1.5 MB（硬上限 2 MB）
- [ ] 面板关闭静止 1 分钟：PSS ≤ 50 MB（上限 80 MB）；静止 5 分钟：CPU < 0.5%、定时唤醒 0
- [ ] 面板打开增量 ≤ 15 MB；50 次开合后回落基线 ±2 MB、无持续增长
- [ ] 触发到面板首帧 ≤ 200ms（热）/ 300ms（上限）；任务数据填充 ≤ 400ms（上限 800ms）
- [ ] `gfxinfo` 无 janky 帧；不常驻多余窗口（面板关闭时仅 2 个手势条）
- [ ] 录屏结束：前台服务、通知、悬浮条全部消失，内存回落
- [ ] 无 `INTERNET` 权限；无 WakeLock / 定时器轮询（录屏除外）

**体验与工程**

- [ ] 首次引导 3 分钟内完成；权限缺失有明确说明
- [ ] 服务被杀 / Shizuku 重启后，设置页提示并支持一键恢复
- [ ] 核心路径无崩溃；解析器、手势状态机、弹簧求解有单测；CI 构建通过
- [ ] README 含截图、安装步骤、权限与 Shizuku 命令清单、已知限制
- [ ] `docs/perf/v1.0.md` 实测表齐全

---

## 11. 风险与对策

| 风险 | 影响 | 对策 |
|---|---|---|
| 功能大幅增加导致体积、内存、卡顿膨胀 | 违背核心定位 | 第 8 节硬指标 + CI 体积门禁 + 每里程碑 perf 表 + 新依赖 ADR 评审；新想法只进 P2 |
| 录屏 MediaProjection 授权 / 双屏拼接 / 内录兼容性 | 录屏不可用或体验差 | M6 前先做 Spike；先验证单屏内录通路；失败时降级提示并保留单屏录屏 |
| 色温校准在双屏 / 重启后的持久化受限 | 色温模块失效 | Spike 验证 `cmd color_display` 与 SurfaceControl 路线；降级为全局饱和度或移除 |
| 系统键值 / 厂商行为随 OTA 变化 | 双屏/性能/风扇/焦点锁失效 | 键值集中封装在 `core/system`，读取失败降级提示；兼容表记录固件版本 |
| 自绘动画质量不够“优雅” | 体验平庸 | M1 先做动画原型，实机 120fps 录屏评审后再固化参数；参数集中在 `core/anim` |
| 自绘控件开发量大 | 进度慢 | 先做基础组件（Sheet / Tile / Slider / 轨道）+ 组合；UI 只做三套面板 |
| 手势与系统手势冲突 | 误触 / 抢手势 | 仅用顶部 / 底部边缘；阈值 + touch slop；热区高度可调可关；不碰侧边返回手势 |
| 焦点锁 / 触控锁行为不明确 | 焦点锁磁贴异常 | 先做 `screen_focus_lock` 基础版，触控锁验证后再加入 |
| 应用启动到指定屏的行为差异（已运行 vs 未运行） | 抽屉启动屏记忆不准 | Spike 验证 `am start --display` / `am display move-stack`；失败回退并提示 |
| 无障碍服务被系统回收 | 手势失效 | 可选前台常驻通知（默认不用）；回到应用时检测并提示重开 |
| 只适配单机型 | 换机即坏 | 抽象 Display / System 层；README 写明实测设备与系统版本 |

---

## 12. 决策记录（2026-12-21 已定）

- [x] 视觉方向：**方案 B · 纸感 Field Notes**（2026-12-21 选定；方向 A / C 已删除；规范见 `docs/DESIGN.md`）
- [x] 控制栏交互改版（2026-12-21）：主页面**左滑**进入「全部控制」**横向标签页**（屏幕 / 性能 / 显示 / 工具）；原磁贴翻页圆点改为**下滑展开占满全屏**显示「更多磁贴」
- [x] 最近任务布局：**原生风格 App 截图卡片 + 居中放大的游戏选择式轮播**（2026-12-21 改版：中间卡片放大指示，两侧缩小退后；替代早期横向大卡片平铺）
- [x] 新增功能（2026-12-21）：**通知列表**（控制栏主页面右滑进入，三页横向分页）；**下拉控制栏媒体控制器**（主页面滑杆下方，专辑封面 / 歌名 / 进度 / 上一首 / 播放暂停 / 下一首）
- [x] 主题（2026-12-21）：同时提供**浅色纸感 + 深色纸感**，设置可选 跟随系统 / 浅色 / 深色
- [x] 通知与媒体：**均接真机数据**（依赖可选「通知使用权」；未授权时显示引导并可降级）
- [x] 最近任务截图：**先 Spike 系统 TaskSnapshot**，失败降级截图缓存 → 应用图标 + 应用色底图
- [x] 首版兼容范围：**仅 Retroid Pocket Duo 精调验收**；DisplayWatcher / 键值层保留抽象，AYN Thor 后续再适配
- [x] 弹簧动画：**自研** Choreographer 弹簧（不引 androidx.dynamicanimation）；签名：开发期 debug，Release 用项目自有 keystore + GitHub Secrets
- [x] 控制栏 MVP 媒体卡：**v1.0 含，M5 补全**
- [x] 底部快速上滑（不按住）默认行为：**回桌面**
- [x] 项目名 / 包名 / License：**DuoGlide / `com.sour.duoglide` / MIT**
- [x] 应用抽屉 / 启动器：**仅面板内应用抽屉**，不替换默认桌面；**按应用记住启动屏**包含在抽屉内
- [x] 控制入口：**控制栏横向分页（主页面 ⇄ 全部控制横向标签页）+ 下滑展开更多磁贴**；性能模式 / 风扇 / 刷新率 / 双屏模式 / 分屏亮度音量 / 焦点锁 / 清理内存 / 色温校准 / 录屏 / 应用抽屉 / 音频路由 / 移到上屏·下屏 纳入 v1.0
- [x] **准确 FPS（真实帧率）已删除**（2026-12-21 用户决定；v1.0 不含帧率读数 / FPS 开关，后续如需再议）
- [x] 录屏：**双屏拼接 + 内录 / 麦克风**
- [x] 性能预算：**保留原则、放宽数值**（APK ≤ 1.5 MB / 上限 2 MB；PSS ≤ 50 MB / 上限 80 MB；纯 View、零 Compose、零/极少第三方依赖）
- [x] 目标机型：**Retroid Pocket Duo**（Android 16，`RPDuo_V1.0.0.157_20261114`），已实机连接验证

## 13. 新仓库创建清单（GitHub）

1. 新建 Public 仓库 `DuoGlide`，初始化 `README.md` + `LICENSE`（MIT）+ `.gitignore`（Android）
2. 填写 Description 与 Topics（见 1.2）
3. 写入本文件为 `docs/PROJECT.md`；`README.md` 先放一句话简介 + 路线图占位
4. 建 `dev` 分支或直接 `main`；启用 tag `v*` 触发的 Release workflow（含体积门禁）
5. 首版 README 结构：一句话 → 截图 / GIF → 功能 → 动画与性能指标 → 安装（Shizuku / 无障碍步骤）→ 权限说明 → 已知限制 → 构建 → 致谢 DuoGestures
6. 开工第一件事：M0 脚手架 + M1 的 AnimEngine 弹簧原型与静止唤醒实测

---

*本文档随设计与开发进展更新；关键决策同步记录到 `docs/adr/`，性能数据记录到 `docs/perf/`。*
