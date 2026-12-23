# M6（UI 重写）· 方向 B 钛银仪表 · 全套自绘 UI 与设置页落地

- 日期：2026-12-22
- 范围：按用户确认的 `B-Titanium.html` 与 `DuoGlide-设置与引导.html` 设计稿，重写 Android 全部自绘界面（控制台主页面 / 全部控制 / 通知中心 / 最近任务 + Dock / 应用抽屉 / 录屏弹层）与设置引导 Activity；应用抽屉（M4）功能补齐。
- 设备/环境：先在 Android 模拟器（AVD FocusTest，`-skin 1280x960`，主屏 1280×960 @320dpi 与下屏设计画布 1:1）验证；2026-12-22 晚 Duo 上线后完成 Retroid Pocket Duo（下屏 display 2，1280×960@320dpi/120Hz）真机回归，见文末「真机回归」。

## 设计令牌（B · TITANIUM INSTRUMENT）

`overlay/BTheme.kt` 统一维护与 HTML 一致的令牌：`ink #1C1C19 / ink-2 #615E56 / ink-3 #928D82`、`paper #FCFBF8 / #F1EFE9 / surface-3 #E2DED4`、炭黑面板 `#22221E / #2C2C27 / #3A3933`、信号橙 `#FF4B1F / #FF7A4D / #E23E14`、绿 `#2F9A64/#4FD08A`；背景拉丝 / 噪点用 3 个小 BitmapShader 平铺；螺钉为预渲染位图；全部绘制原语（浅钛银卡片、炭黑仪表卡、键帽按钮、分段控件、开关、刻度滑杆、图标、圆角描边）集中在 `BTheme`，onDraw 路径避免逐帧创建 Shader/Path/RectF。

## 布局度量（纯 Kotlin + JVM 单测）

- 新增 `core/layout/BRect.kt`：纯 Kotlin 矩形（替代 android.graphics.RectF，保证布局与命中逻辑可在 JVM 单测运行）。
- `TopbarLayout`：公共炭黑顶栏（品牌 + 页导航 通知/控制台/全部控制 + 时钟/日期 + 状态灯 + 电量 + 关闭），所有页面共用。
- `PanelMetrics`：1280×960 主页面（顶栏 88；左栏 420 = HUD 586 + 滑杆卡 162；右栏 792 = 快捷控制 8 磁贴 + 性能与系统 8 磁贴 + 媒体卡 124；页脚 3 按钮 66）。移除旧「77% 面板 + 下滑展开抓手」布局。
- `ConsoleLayout`：全部控制四标签（屏幕 / 性能 / 显示 / 工具），屏幕 3 组 + 6 滑杆；性能 4 分段 + 内存读数 + 清理；显示 4 滑杆 + 恢复默认 + 校准说明；工具音频路由 + 录屏/最近任务 + 手势提示。
- `NotifsLayout`：通知页（卡片 118 高、计数胶囊、全部清除、权限引导 / 空态，卡片滚动）。
- `RecordSheetLayout`：录屏弹层 840×618（目标屏幕 / 帧率 / 内录 / 麦克风 / 取消 / 开始）。
- `RecentsMetrics`：最近任务（头部应用抽屉 / 全部关闭 / 关闭，470×548 卡片轮播，页脚 56，Dock 72px 图标 ×7 + 应用抽屉键）。
- `DrawerLayout`：应用抽屉（搜索框 / 排序 / 筛选 / 6 列 204 高网格滚动 / 底部提示与重置 / 空态 / 自绘 QWERTY 搜索键盘 / 680px 长按选屏弹层）。

## 数据与功能

- `core/apps/AppRepository.kt`：PackageManager 查询 LAUNCHER 应用（无需 QUERY_ALL_PACKAGES）；应用名/包名/ICU 拼音（`Han-Latin` + `Latin-ASCII`，支持拼音与首字母搜索）搜索键；96px 图标惰性缓存；启动屏记忆（`app_screen_<pkg>`）、最近使用列表 `recent_apps`；筛选（全部/上屏/下屏）、排序（最近/名称/屏幕）、Dock 填充（最近优先，不足按名称补齐）；启动优先 Shizuku `am start --display <0|下屏> --activity-reorder-to-front -n pkg/cls`，无 Shizuku 时回退普通 startActivity。
- `Prefs`：新增应用抽屉 / Dock / 行为偏好键（列数、默认排序、显示名称/筛选/计数、记住启动屏、默认启动屏、长按/角标、启动后收起、Dock 显示/数量/运行点/入口、手势长按时长、通知/媒体/录屏选项等）。
- `SystemState / SystemController`：新增 totalMemMb、`formatAvailMemoryShort`、`availMemText/memCapText/memRatio`，HUD / 性能页内存读数使用真实可用内存比例与短文本。
- `PanelUiState`：新增顶栏按压态；`RecentsUiState` 增加 Dock 数据/运行中包名/按压态；新增 `DrawerUiState`。

## UI 绘制与交互

- `TopbarPainter`：公共顶栏（螺栓、品牌橙色键、页导航深色胶囊与橙色激活、时钟日期、Wi-Fi/蓝牙/勿扰 LED 状态灯、电量、关闭）。
- `ControlPanelPainter`：主页面（HUD 性能模式大字 + 3 段能量条 + 6 指标 + 8 格可用内存；滑杆卡；16 磁贴含开关色 FAST 过渡/按压位移/脉冲；媒体卡始终显示、拖动进度条 seek；3 页脚按钮）。
- `ConsolePainter`：全部控制（深/浅键帽标签、分组卡片、分段、刻度滑杆、内存 OLED 读数、校准说明自动换行、工具行、按压态）。
- `NotifsPainter`：通知中心（卡片真实图标/标题/正文/时间、✕ 关闭、全部清除、空态/权限引导态）。
- `RecordSheetPainter`：录屏弹层 + 全屏遮罩。
- `RecentsPainter`：最近任务（头部按钮、带真实 TaskSnapshot 的卡片/降级图标底色、当前选中标签、打开/移屏/关闭、页脚圆点/前后、Dock 72px 图标 + 运行绿点 + 应用抽屉键、空态/读取态）。
- `DrawerPainter`：应用抽屉（搜索 / 清除 / 最近·名称·屏幕排序 / 全部·上屏·下屏筛选与计数 / 84px 图标网格 / 上屏·下屏角标 / 空态 / 提示与重置 / 屏幕键盘 / 长按选屏弹层）。
- `GestureSurfaceView`：顶/底双窗口重写（顶：全屏控制台从顶部滑入，共享顶栏覆盖三页，录屏弹层模态；底：手势条 / 上滑胶囊 / 最近任务 + 抽屉滑入；toast；调试热区）。
- `GestureController`：重写交互（顶部下拉 0.62 屏高进度映射/速度继承/轻点补发；顶栏页导航与关闭；主页面磁贴/滑杆/媒体/按钮；全部控制标签/分段/滑杆/动作/滚动；通知清除/打开/授权；录屏弹层；底部上滑/按住充能/快速回桌面沿用并支持 0.2–0.8s 可调；最近任务轮播/操作/Dock 启动；抽屉打开/关闭/搜索键盘/排序/筛选/角标切换/长按 480ms 选屏/启动与记忆/滚动/重置；toast）。
- `MainActivity` + `settings/SettingsView.kt`：设置与引导页重写为 1280×960 自绘画布（顶栏 + 9 分区侧栏 + 大号子标签 + 分组卡片 + 开关/分段/滑杆/动作 + 概览就绪度与 2×2 权限卡 + 5 步引导弹层可真实跳转系统设置/Shizuku/通知授权 + 确认弹层 + 抽屉启动屏记忆实时列表 + 色温两列卡片 + 关于三页）；沉浸式全屏。

## 验证结果（模拟器）

| 项目 | 结果 |
|---|---|
| 单测 | **55 / 55 通过**（Spring 7、Console 5、NewLayouts 3、Notifs&Sheet 4、PagerRules 5、PanelMetrics 5、Recents 4、VendorKeys 7、TaskStackParser 6、GestureMath 9） |
| Lint | `lintDebug` 通过（0 error） |
| Clean debug APK（模拟器阶段） | 689,969 B（≈ 674 KB）；真机回归后最终 clean APK **696,897 B（≈ 680.6 KB）** |
| 主页面 / 全部控制四标签 / 通知权限态 / 录屏弹层 | 模拟器 1280×960 截图核对，1:1 还原 B 设计稿；滑杆拖动 70→25% 同步 HUD；色温磁贴跳转显示标签 |
| 最近任务 + Dock / 空态 / 样例卡片 | 按住底部上滑呼出正常；Dock 13 个真实应用图标（72px）与运行绿点/应用抽屉键；样例 5 卡片轮播、当前选中、操作按钮、圆点/前后按钮正常 |
| 应用抽屉 | 13 个真实应用 6 列网格；搜索键盘输入/清除/空态；长按 480ms 选屏弹层；选择下屏 → 记忆 `app_screen=1` 并按屏幕启动回退；Dock 再次启动记录 `recent_apps`；角标切换 → `app_screen` 1→0 并 toast；重置记忆 |
| 设置与引导页 | 9 分区、子标签、开关/分段/滑杆、权限实时状态（2/4 → 4/4）、5 步引导、确认弹层、色温两列卡片与读数、关于三页在模拟器 1280×960 截图核对 |
| 静止零渲染 | 面板关闭后 `gfxinfo` 8s：**Total frames rendered 0** |
| 内存（模拟器参考） | `dumpsys meminfo` TOTAL PSS 43,813 KB（含设置 Activity 后台 + overlay 窗口，软件渲染环境，仅供参考） |

### 模拟器测试方式（AVD FocusTest）

- 启动：`emulator -avd FocusTest -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-load -no-snapshot-save -skin 1280x960`（主屏即 1280×960@320dpi）。
- 验证 overlay：debug 构建可通过 `MainActivity` Intent extra 设置 `debug_primary_overlay=true` 将 overlay 临时挂到主屏 1280×960@320（仅 `BuildConfig.DEBUG` 生效；真机使用真实下屏 display 2）；`screencap -p -d 4619827259835644672` 截取主屏；`input -d 0 motionevent DOWN/MOVE/UP` 模拟按住手势。`debug_sample_recents=true` 在 `am stack list` 为空时注入当前已装应用作为最近任务样例（仅 debug）。
- 注意：`-multidisplay` 与 `settings put global overlay_display_devices` 都会在主屏创建一个全屏 `Overlay #1` 仿真窗口遮挡应用，不使用；模拟器无 Shizuku，硬件控制与 `am start --display` 分支以 toast/回退呈现。

## 真机回归（2026-12-22，Retroid Pocket Duo）

设备：Retroid Pocket Duo（Android 16 / SDK 36，上屏 1920×1080，下屏 display 2 1280×960@320dpi 120Hz），clean debug APK 695,453 B（≈679 KB）安装后使用真实下屏 overlay（非 debug 主屏模式）。

### 真机验证通过项

| 模块 | 真机结果 |
|---|---|
| 双窗口 overlay | display 2 全屏控制台（顶窗口）/ 底部手势条（底窗口）；息屏不挂、唤醒重挂；静止 8s `gfxinfo` **0 帧 / 0 janky / 0 missed vsync** |
| 主页面 | 顶栏导航/时钟/状态灯、HUD 实机数据（性能模式/风扇/刷新率/焦点锁/双屏亮度/媒体音量/可用内存）、16 磁贴按压与开关态、亮度/音量滑杆实时生效（双屏亮度 91→54→91 同步 `dual_screen_brightness_level`/`screen_brightness` 与背光） |
| 顶栏分页 | 右滑进入通知中心、左滑进入全部控制、顶栏按钮直跳；拖动/切页后状态保持 |
| 通知中心 | 真实「已连接到无线调试」通知 + `cmd notification post` 测试通知；列表实时刷新 1→2 条；卡片 ✕ 取消对应通知（`cmd notification list` 核对消失）；全部清除按钮/空态沿用既有逻辑 |
| 全部控制 | 四标签全部渲染；双屏模式分段写入 `dual_screen_display_mode` 2↔0；性能/风扇/刷新率/焦点锁分段即时写系统设置；立即清理释放 88–113 MB 并更新 HUD；显示页滑杆/恢复默认/说明；工具页音频路由/录屏/打开最近任务 |
| 媒体控制器 | 独立 MediaSession 测试 APK：封面/标题/歌手/时长显示（夜航 / Duo Sessions / 1:24 / 3:42）；播放→暂停图标切换、进度推进；下一首切歌（纸飞机 / 林间电台 / 4:05）；进度条拖动 seek 至 177,645ms 生效 |
| 录屏弹层 | 目标屏/帧率/内录/麦克风选择持久化（`record_target=1` / `record_fps=30` / `record_mic=true`）；开始后收起并提示「录屏将在 M6 接入」 |
| 截图磁贴 | 收起面板+隐藏 overlay 后经 Shizuku `screencap` 保存 `/sdcard/Pictures/DuoGlide/duoglide_20261222_205800.png`（322 KB）并 toast「已截屏 · 保存到相册」 |
| 最近任务 + Dock | 真实 TaskSnapshot 卡片（MediaTest / 设置 / 时钟，前台卡片先降级后异步加载真实截图）；居中放大轮播与侧卡；打开/关闭单个/移到上屏（`am display move-stack`，任务 displayId 0↔2 核对）/全部关闭入口；Dock 72px 真实图标与运行绿点随任务关闭实时消失 |
| 应用抽屉 | 50 个真实应用 6 列网格（84px 图标 + 23px 名称 + 上/下屏角标）；自绘 QWERTY 搜索「SZ」命中设置/时钟（2/49）；筛选下屏空态与清除；长按 480ms 弹出 680px 选屏卡片；选择下屏→记住 `app_screen=1` 并经 Shizuku `am start --display 2` 在 display 2 启动时钟；角标点击切换 1→0；排序「最近」随启动变化 |
| 设置与引导页 | 经 footer 设置按钮 `am start --display 2 -n ...MainActivity` 在 display 2 打开；概览就绪度 4/4、权限卡四项真实检测全部已授权；9 分区与子标签逐页截图核对；5 步引导推进到第 5 步并完成；应用抽屉启动屏记忆实时列表（50 应用、前 6 图标、切换上/下屏→prefs、重置确认弹层）；录屏「音频来源」与弹层内录/麦克风双开关双向同步；色温校准两列卡片；关于与调试；完成/返回关闭 Activity 回下屏桌面 |
| 系统硬件控制（Shizuku） | 性能模式 0→1、风扇 4→1、刷新率 120↔60（写 system min/peak_refresh_rate，HUD 同步）、焦点锁/启用键 1/1→2/1、勿扰 `zen_mode` 0→2、媒体音量/静音（静音后滑杆实时解除并同步静音磁贴高亮，见修复 2）均实机核对系统设置值 |

### 真机发现并修复的问题

1. **录屏弹层背景露出桌面**：顶视图在录屏弹层打开时跳过页面与顶栏绘制，只画遮罩+弹层，导致背后是下屏桌面而非压暗的全部控制页。修复：`GestureSurfaceView.drawTop` 在弹层分支先绘制当前页面 + 公共顶栏，再叠加 0.58 遮罩与弹层（`real_f1.png` 核对）。
2. **主页面音量滑杆实时拖动时静音磁贴高亮不更新**：`applySliderFromTouch` 只调 `setVolumeLive` 未同步磁贴动画，从 0→非零后静音磁贴仍保持橙色/错误文字直到下次刷新。修复：实时拖动后调用 `syncTileAnimations(animate = true)`，按住不放拖动即可看到 0% 变橙「静音」、抬升非零变浅「响铃」。
3. **从「全部控制→工具→打开最近任务」进入后第一次点击被吞**：程序化打开最近任务复用了手势路径的 `recentsIgnoreUntilUp=true`（等待触发手势抬手），但此时并无手指按下，导致最近任务内首次点 ✕/卡片无效。修复：`firedRecents()` 仅当来自底部按住/拖动状态时才置位 ignore-up；修复后首次点击即关闭。
4. **最近任务关闭某个任务后 Dock 运行绿点残留**：`closeSelected` 移除卡片但未同步 `runningPkgs`。修复：同一包名无剩余任务时从 `runningPkgs` 移除并刷新；时钟/设置双绿点场景实测关闭时钟后仅设置保留绿点。
5. **设置页录屏「音频来源」与弹层开关不同步**：设置页使用独立 `record_audio` 偏好而弹层写 `record_internal`/`record_mic`。修复：设置页「音频来源」由两个开关实时派生（0 内录 / 1 麦克风 / 2 内录+麦克风 / 3 静音），切换时反写两个开关；预览页与弹层双向一致（实测显示「内录+麦克风」与「内录 + 麦克风」）。
6. **内存峰值（真机实测优化）**：首版真机打开最近任务/设置时原生堆瞬时冲到 52–63 MB（`dumpsys meminfo` 曾读到 175–191 MB 峰值 PSS），定位为 `AppRepository` 一次性解码 50 个全尺寸应用图标（部分 432–512px 自适应层/位图）且原生位图不触发 Java GC。优化：`loadIconResource` 直接解析自适应图标 XML 的 foreground/background 资源并以 320dpi 目标、≤192px 采样解码（传统位图 ≤96px，矢量/颜色回退 Drawable），按 96px 圆角遮罩合成；批量加载每 8 个图标 `System.gc()` 回收临时层位图；设置页 `loadApps(iconLimit = 9)` 只解码 Dock 预览/记忆列表可见的前 9 个图标（原来为只显示 6–9 个图标解码全部 50 个）。优化后最近任务打开瞬时原生堆峰值 29 MB→**17 MB**，面板/最近任务稳态 PSS 约 **67.8 MB**（优化前同场景 ~78–88 MB 且伴随 175 MB 级瞬时尖峰）。另外 `TaskSnapshot` 早已按 480px JPEG 导出，无额外优化空间。
7. **关于页版本信息陈旧**：更新为 `v0.6.0 · 方向 B 钛银仪表`、`≈ 679 KB`、`≈ 42 MB 冷启 / ≈ 68 MB 面板展开`。

### 性能实测（Retroid Pocket Duo 真机）

| 项目 | 结果 |
|---|---|
| Clean debug APK | **695,453 B（≈ 679 KB）**（目标 ≤1.5 MB / 上限 2 MB） |
| 单测 / Lint | 55 / 55 通过；`lintDebug` 通过 |
| 冷启常驻 PSS | `dumpsys meminfo` / `/proc/pid/smaps` 真值 ≈ **42.4 MB**（**达成 ≤50 MB 目标**；此时仅两个 48px 手势条窗口） |
| 主页面/最近任务打开 | PSS ≈ **67.8 MB**（含 1280×960 HW 表面 EGL ≈9.7 MB、Gfx 3–5 MB、CJK 字形/渲染缓存；上限 80 MB 内） |
| 设置 Activity 打开 | `/proc/pid/smaps` 真值 ≈ **74.4 MB**（`dumpsys meminfo` 报 80.2 MB，含 Android 16 dumpsys 对 `.apk mmap` clean 页的偶发误归因；打开瞬间曾读到 105 MB 瞬时读数）；关闭后 ≈ **73.8 MB**（smaps） |
| 静止渲染 | 8s `gfxinfo`：Total frames 0，janky 0，missed vsync 0（零轮询、零无效重绘） |
| 动画帧耗时 | 脚本化「下拉开面板→全部控制→性能标签→回主页面→收起」共 172 帧：**50th 9 ms / 90th 18 ms / 95th 18 ms / 99th 32 ms，janky 6 帧（3.49%），missed vsync 2**；GPU 直方图 1–4 ms 占 153/172 帧（120Hz 8.33 ms 预算下 UI 线程在复杂页首帧/切页峰值略超，GPU 余量充足） |
| 通知/媒体/截图 | 真实通知实时更新与取消；真实 MediaSession 播放/暂停/下一首/seek；截图保存 322 KB PNG |

> 说明：`dumpsys meminfo` 在 Android 16 上偶发把其他 clean 映射误计入 `.apk mmap`，导致单次读数虚高（如 105/192 MB）；以同刻 `/proc/<pid>/smaps` 的 Pss 合计为准。50 MB 目标在冷启常驻达成；全屏 overlay/设置页打开时因 HW 表面 + 系统字体/字形缓存处于 68–74 MB（≤80 MB 上限），后续若需进一步压到 50 MB 内可评估精简字体字号档位或设置页独立轻量渲染。

### 设备恢复（真机测试后）

- 无障碍服务恢复为原两项（`com.rp.gameassistant/...ForegroundAppMonitorV4Service` + `com.duo.gestures/...GestureService`），移除 DuoGlide；通知监听仅保留 `rip.moth.cocoonshell`；`pm clear com.sour.duoglide` 清空数据；最终 clean debug APK 保留安装、服务未启用、无 overlay 窗口。
- 系统设置恢复测试前基线：`performance_mode=0`、`fan_mode=4`、删除 system `min/peak_refresh_rate`（回默认 120Hz）、`dual_screen_brightness_level=91`、`screen_brightness=196`、`secondary_screen_volume_level=3`、`screen_focus_lock=1`、`enable_system_key_focus_lock=0`、`dual_screen_display_mode=0`、`accelerometer_rotation=1`、`zen_mode=0`、`sys.audio.uids=""`；背光经控制台滑块恢复 主/副屏 77%。
- 卸载临时 `com.sour.mediatest` 测试 APK；删除 `/sdcard/Pictures/DuoGlide/duoglide_*.png` 与 `/data/local/tmp` 测试截图；上屏前台恢复 Cocoon MainActivity、下屏回到 Cocoon 桌面；Shizuku「始终允许」授权保留。

## v4 小屏可读性再放大（2026-12-22 晚，真机反馈后）

用户真机反馈「字体/项目还是偏小，设置页左侧栏小不好点，最近任务 Dock 与图标偏小」。按 320dpi（1px = 0.5dp）重新核对尺寸后，全套 UI 做了一轮放大（HTML 原型 v4 同步）：

- **公共顶栏**：88→100px；关闭键 52→64；页导航按钮 54×64px/24px 字；品牌 24px；时钟 30px/日期 16px（布局自动压缩品牌副标与导航内边距，`coerceIn` 防右溢出，解决 24px 导航与时钟重叠）。
- **设置与引导页**：侧栏 280→344px、项高 70→86px（触控 42dp+）、标签 22→26px、图标盒 42→48px、序号 14px；顶栏 78→90、完成键 66px；内容左界 312→376；页标题 46px、副标 23px、子标签 64px/23px；行高 108→126px、行标题 28px、说明 20px、开关 116×60（热区 152×96）、分段 64px/24px、滑块 420px/27px 读数；权限卡 164px 高/60px 图标；启动屏记忆行 78px/25px 字/224px 分段；引导弹层列表 20px、侧栏标题自适应省略、按钮 68px；确认弹层 680×340、38px 标题/22px 正文/70px 按钮；内容超出时在右侧显示细滚动条。侧栏底部改为单行 LOCAL ONLY 徽标，避免压住 09 项。
- **主控制台**：HUD 标签 17.5px、指标 27px、内存 31px；磁贴 52px 图标/25px 名称/17.5px 副标（副标超宽省略，不再溢出卡片）；媒体卡 132px 高/88px 封面/28px 标题；页脚 70px/26px；滑杆 22/26px、轨道 14px。
- **全部控制**：标签 64px/24px；行高 112px、行标签 27px、说明 20px、分段 64px/24px、滑块 24/25px；说明文字避头标点换行（不再出现独占一行的「。」）。
- **通知 / 录屏弹层**：通知标题 46px、计数 21px、全部清除 64px、卡片 134px 高/68px 图标/28px 标题/22px 正文/64px 关闭键；录屏弹层 900×676，28px 行标签、66px 分段、72px 按钮。
- **最近任务 / Dock**：头部标题 46px/副标 23px、头部按钮 72px/24px、关闭 68px；卡片名称 33px/元信息 19px、操作按钮 64px/25px；Dock 高 98→128px、图标 72→92px（圆角 22、运行点 16px）、应用抽屉键 218×86/26px、RECENT APPS 16px；舞台与页脚自动上移保持不重叠。
- **应用抽屉**：标题 46px/副标 22px、搜索框 300×64/24px、排序 64px/20px、筛选 60px/23px、6 列网格行高 210px、图标砖 96px/名称 26px/角标 50px·18px；长按选屏弹层 740×332（76px 图标/34px 标题/28px 选项）；自绘键盘 66px 键高/26px 字；空态与页脚同步放大。
- **标签切换闪桌面修复**：全部控制切换 屏幕/性能/显示/工具 时，顶窗口是透明 overlay，原实现只在 `saveLayerAlpha` 里淡入新标签页（未画旧页），淡入期间透出下屏桌面造成闪烁；现 `PanelUiState.tabFrom` 记录起始标签，`GestureSurfaceView.drawPage` 先不透明完整绘制旧标签页，再叠半透明新页滑入淡入，全程不透明（真机 30–50ms 抓帧核对无桌面透出）。
- **验证**：真机逐页截图核对（主页面、四控制标签、通知、录屏弹层、最近任务+Dock、抽屉/选屏弹层/键盘、设置 8 个分区、引导 5 步、确认弹层）；修复顶栏导航与时钟重叠、设置侧栏底部压字、概览说明截断、引导步骤 1 截断与侧标溢出、说明文字孤行标点；55/55 单测（布局断言同步更新）+ `lintDebug` 通过；最终 clean debug APK **697,165 B（≈680.8 KB）**；测试后已恢复设备基线（无障碍原两项、通知监听仅 cocoonshell、`pm clear`、系统设置回基线、清临时截图，保留最终 APK）。

## 已知限制 / 后续

1. **录屏实际录制（M6）** 仍为占位：弹层设置持久化 + 开始后提示「录屏将在 M6 接入」；未接入 MediaProjection / MediaCodec / 录屏悬浮胶囊计时。
2. **设置页偏好生效范围**：应用抽屉（记住启动屏/默认屏/角标/长按/启动后收起/列数/排序/显示项）、Dock（显示/数量/运行点/入口）、长按时长、通知最大条数、色温校准与录屏参数已接入实际逻辑；手势触发/通知清除确认/媒体策略/磁贴显隐等开关已持久化并展示，但 overlay 端尚未全部做行为联动（磁贴显隐与 Dock 尺寸滑块目前仅保存）。
3. **真机回归已完成（2026-12-22 晚）**：Shizuku 真机命令、TaskSnapshot 真流程、通知/媒体真实会话联动均已按上表逐项验证；剩余 M6 实际录屏编码与部分设置项行为联动仍待后续。
4. **色温校准** 仍受系统接口限制（仅全局饱和度近似）。
5. 模拟器 `gfxinfo` / PSS 为软件渲染环境数据，真机性能指标（120Hz 帧耗时、常驻 PSS）待 Duo 上线后复测；已做零分配绘制优化（共享 BTheme 画笔 / 预渲染纹理与螺钉 / 复用路径与段按钮池）。

## 设备清理

- 模拟器 AVD 已卸载 `com.sour.duoglide`，删除 `policy_control`、关闭无障碍服务、移除 `overlay_display_devices` 并关闭模拟器。
- 真实 Duo 已按「真机回归 → 设备恢复」一节恢复基线；最终 clean APK 已安装、数据已清空、服务未启用。
