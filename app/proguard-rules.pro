# DuoGlide ProGuard / R8 rules

# Shizuku
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }
# Shell.kt 通过反射调用 Shizuku.requireService() 并返回 IShizukuService / IRemoteProcess
-keep class moe.shizuku.** { *; }
-keep interface moe.shizuku.** { *; }

# 无障碍服务由系统按类名实例化
-keep class com.sour.duoglide.service.GestureAccessibilityService { *; }

# SnapshotCli 由 shell 侧 app_process 按类名启动（main）
-keep class com.sour.duoglide.core.tasks.SnapshotCli { *; }

# InputCli 由 shell 侧 app_process 按类名启动（main）
-keep class com.sour.duoglide.core.input.InputCli { *; }
