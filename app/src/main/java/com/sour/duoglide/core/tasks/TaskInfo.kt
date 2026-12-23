package com.sour.duoglide.core.tasks

/** 最近任务条目（来自 `am stack list` 解析）。 */
data class TaskInfo(
    /** RootTask id：用于 `am stack remove <rootId>` / `am display move-stack <rootId> <displayId>`。 */
    val rootId: Int,
    /** 任务 taskId：用于 TaskSnapshot 获取。 */
    val taskId: Int,
    val displayId: Int,
    val pkg: String,
    /** 完整类名（相对类名已展开）。 */
    val cls: String,
    val visible: Boolean,
) {
    val component: String get() = "$pkg/$cls"
}
