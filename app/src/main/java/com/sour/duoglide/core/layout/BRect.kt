package com.sour.duoglide.core.layout

/**
 * 纯 Kotlin 矩形（布局层使用，替代 android.graphics.RectF 以便 JVM 单测直接运行）。
 * API 与 RectF 常用方法保持同名，绘制层读取 left/top/right/bottom 转为浮点坐标。
 */
class BRect(
    var left: Float = 0f,
    var top: Float = 0f,
    var right: Float = 0f,
    var bottom: Float = 0f,
) {
    val l: Float get() = left
    val t: Float get() = top
    val r: Float get() = right
    val b: Float get() = bottom

    fun set(l: Float, t: Float, r: Float, b: Float) {
        left = l; top = t; right = r; bottom = b
    }

    fun set(o: BRect) {
        left = o.left; top = o.top; right = o.right; bottom = o.bottom
    }

    fun width(): Float = right - left
    fun height(): Float = bottom - top
    fun centerX(): Float = (left + right) / 2f
    fun centerY(): Float = (top + bottom) / 2f
    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom
    fun overlaps(o: BRect): Boolean = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}
