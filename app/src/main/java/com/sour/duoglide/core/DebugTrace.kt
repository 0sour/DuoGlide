package com.sour.duoglide.core

import android.content.Context
import java.io.File

/**
 * M1 调试打点：把少量性能数据写入应用私有目录的小文件。
 * 本机（Retroid Pocket Duo）logcat 为空，用 `run-as com.sour.duoglide cat files/...` 读取。
 * 后续由 M7「导出本地日志」统一替代。
 */
object DebugTrace {
    fun write(context: Context, name: String, text: String) {
        runCatching { File(context.filesDir, name).writeText(text) }
    }
}
