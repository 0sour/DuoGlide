package com.sour.duoglide.core.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.icu.text.Transliterator
import org.xmlpull.v1.XmlPullParser
import com.sour.duoglide.core.prefs.Prefs
import com.sour.duoglide.core.shell.Shell
import java.text.Collator
import java.util.Locale

/** 应用抽屉条目（真实应用元数据 + 记住的启动屏）。screen: 0 上屏 / 1 下屏。 */
class AppEntry(
    val label: String,
    val pkg: String,
    val cls: String,
    var screen: Int,
    val defaultScreen: Int,
    val tint: Int,
    var icon: Bitmap?,
    val searchKey: String,
)

/**
 * 应用抽屉 / 最近应用 Dock 的数据源（PackageManager 查询 LAUNCHER 应用，不申请 QUERY_ALL_PACKAGES）。
 * - 图标在首次加载时渲染为 96px 位图并缓存在内存；退出服务时释放
 * - 启动屏记忆、最近使用顺序保存在 SharedPreferences
 * - 启动优先经 Shizuku `am start --display <0|下屏> --activity-reorder-to-front -n pkg/cls`，
 *   不可用时回退为普通 startActivity（无 Shizuku 的设备仍可正常打开应用）
 */
class AppRepository(private val context: Context, private val lowerDisplayId: Int) {

    private val pm: PackageManager = context.packageManager
    private val collator: Collator = Collator.getInstance(Locale.CHINA)
    private var cached: List<AppEntry>? = null
    private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val iconClip = Path()
    private val tmpDst = RectF()

    private val hanLatin: Transliterator? = runCatching { Transliterator.getInstance("Han-Latin") }.getOrNull()
    private val latinAscii: Transliterator? = runCatching { Transliterator.getInstance("Latin-ASCII") }.getOrNull()

    /**
     * 查询 LAUNCHER 应用。[iconLimit] < 0 加载全部应用图标并缓存（overlay 抽屉/Dock 使用）；
     * >= 0 只为排序后的前 N 个应用加载图标（设置页只展示前 9 个，避免一次性解码几十个全尺寸图标）。
     */
    fun loadApps(iconLimit: Int = -1): List<AppEntry> {
        if (iconLimit < 0) cached?.let { return it }
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
        val seen = HashSet<String>()
        val list = ArrayList<AppEntry>(resolved.size)
        val riByPkg = HashMap<String, android.content.pm.ResolveInfo>(resolved.size)
        for (ri in resolved) {
            val ai = ri.activityInfo ?: continue
            val pkg = ai.packageName ?: continue
            if (pkg == context.packageName) continue
            if (!seen.add(pkg)) continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrNull()?.trim().orEmpty().ifEmpty { pkg.substringAfterLast('.') }
            val cls = ai.name ?: continue
            val tint = TINTS[Math.floorMod(pkg.hashCode(), TINTS.size)]
            val key = buildSearchKey(label, pkg)
            val def = defaultScreen()
            val stored = Prefs.rememberedScreen(context, pkg)
            val screen = if (Prefs.getBool(context, Prefs.KEY_REMEMBER_SCREEN, true) && stored >= 0) stored else def
            list.add(AppEntry(label, pkg, cls, screen.coerceIn(0, 1), def, tint, null, key))
            riByPkg[pkg] = ri
        }
        list.sortWith { a, b -> collator.compare(a.label, b.label) }
        val limit = if (iconLimit < 0) list.size else iconLimit.coerceAtMost(list.size)
        for (i in 0 until limit) {
            val e = list[i]
            riByPkg[e.pkg]?.let { e.icon = loadIcon(it) }
            // 批量加载时每 8 个触发一次 GC，及时回收个别应用图标层的全尺寸临时位图，压低峰值内存
            if (iconLimit < 0 && (i + 1) % ICON_GC_BATCH == 0 && i + 1 < limit) {
                runCatching { System.gc() }
            }
        }
        if (iconLimit < 0) cached = list
        return list
    }

    private fun defaultScreen(): Int {
        val v = Prefs.getInt(context, Prefs.KEY_DEFAULT_SCREEN, 0)
        return if (v == 1) 1 else 0
    }

    private fun loadIcon(ri: android.content.pm.ResolveInfo): Bitmap? {
        return runCatching {
            val ai = ri.activityInfo
            val pkg = ai?.packageName
            val appInfo = ai?.applicationInfo ?: pkg?.let { runCatching { pm.getApplicationInfo(it, 0) }.getOrNull() }
            val res = appInfo?.let { runCatching { pm.getResourcesForApplication(it) }.getOrNull() }
            val iconRes = when {
                ai != null && ai.icon != 0 -> ai.icon
                appInfo != null && appInfo.icon != 0 -> appInfo.icon
                else -> 0
            }
            val icon = if (res != null && iconRes != 0) loadIconResource(res, iconRes) else null
            icon ?: renderDrawable(ri.loadIcon(pm))
        }.getOrNull()
    }

    /** 渲染 Drawable 到 96px 图标画布（最终兜底）。 */
    private fun renderDrawable(d: android.graphics.drawable.Drawable): Bitmap {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, size, size)
        d.draw(c)
        return bmp
    }

    /**
     * 按资源类型直接解码图标，避免 PackageManager/AdaptiveIconDrawable 一次性解码 432px 级全尺寸位图：
     * - 自适应图标 XML：解析 foreground/background 资源，各自按 ≤192px 采样解码后合成，圆角遮罩与系统自适应图标一致
     * - 传统位图图标：按 ≤96px 采样解码
     * - 矢量/颜色/其他 XML：回退 Drawable 绘制
     */
    private fun loadIconResource(res: Resources, iconRes: Int): Bitmap? {
        val xml = runCatching { res.getXml(iconRes) }.getOrNull()
        if (xml != null) {
            var bgRes = 0
            var fgRes = 0
            try {
                var event = xml.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        val name = xml.name
                        if (name == "background" || name == "foreground") {
                            val id = xml.getAttributeResourceValue(ANDROID_NS, "drawable", 0)
                            if (id != 0) {
                                if (name == "background") bgRes = id else fgRes = id
                            }
                        }
                    }
                    event = xml.next()
                }
            } catch (_: Throwable) {
                // 非标准 XML，走兜底
            }
            if (bgRes != 0 && fgRes != 0) {
                val out = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                iconClip.reset()
                iconClip.addRoundRect(0f, 0f, ICON_SIZE.toFloat(), ICON_SIZE.toFloat(), ADAPTIVE_RADIUS, ADAPTIVE_RADIUS, Path.Direction.CW)
                c.save()
                c.clipPath(iconClip)
                if (bgRes != 0) drawLayer(res, bgRes, c, 0f, 0f, ICON_SIZE.toFloat(), ICON_SIZE.toFloat(), 192)
                if (fgRes != 0) drawLayer(res, fgRes, c, 0f, 0f, ICON_SIZE.toFloat(), ICON_SIZE.toFloat(), 192)
                c.restore()
                return out
            }
            return null
        }
        val out = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (!drawLayer(res, iconRes, c, 0f, 0f, ICON_SIZE.toFloat(), ICON_SIZE.toFloat(), ICON_SIZE)) {
            out.recycle()
            return null
        }
        return out
    }

    /** 解码单个资源层（位图按 [maxDim] 采样；矢量/颜色等走 Drawable），绘制到指定矩形。 */
    private fun drawLayer(
        res: Resources, resId: Int, c: Canvas, l: Float, t: Float, r: Float, b: Float, maxDim: Int,
    ): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeResource(res, resId, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w > 0 && h > 0) {
            var sample = 1
            while (w / (sample * 2) >= maxDim && h / (sample * 2) >= maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = runCatching { BitmapFactory.decodeResource(res, resId, opts) }.getOrNull() ?: return false
            tmpDst.set(l, t, r, b)
            c.drawBitmap(bmp, null, tmpDst, iconPaint)
            bmp.recycle()
            return true
        }
        val d = runCatching { res.getDrawable(resId, null) }.getOrNull() ?: return false
        d.setBounds(l.toInt(), t.toInt(), r.toInt(), b.toInt())
        d.draw(c)
        return true
    }

    private fun buildSearchKey(label: String, pkg: String): String {
        val lower = label.lowercase(Locale.ROOT)
        val sb = StringBuilder()
        sb.append(lower).append(' ').append(pkg.lowercase(Locale.ROOT))
        val py = runCatching {
            val h = hanLatin?.transliterate(label) ?: label
            (latinAscii?.transliterate(h) ?: h).lowercase(Locale.ROOT)
        }.getOrNull()
        if (!py.isNullOrBlank()) {
            val compact = py.replace(Regex("[^a-z0-9 ]"), " ").trim()
            if (compact.isNotEmpty()) {
                sb.append(' ').append(compact.replace(" ", ""))
                val init = compact.split(Regex("\\s+")).mapNotNull { it.firstOrNull() }.joinToString("")
                sb.append(' ').append(init)
            }
        }
        return sb.toString()
    }

    /** 当前有效的启动屏（0 上屏 / 1 下屏）；remember 关闭时使用默认值。 */
    fun effectiveScreen(entry: AppEntry): Int {
        if (!Prefs.getBool(context, Prefs.KEY_REMEMBER_SCREEN, true)) return defaultScreen()
        return entry.screen.coerceIn(0, 1)
    }

    fun isRemembered(pkg: String): Boolean = Prefs.rememberedScreen(context, pkg) >= 0

    fun saveScreen(entry: AppEntry, screen: Int) {
        val s = screen.coerceIn(0, 1)
        entry.screen = s
        Prefs.setRememberedScreen(context, entry.pkg, s)
    }

    fun resetRemembered() {
        Prefs.clearRememberedScreens(context)
        val def = defaultScreen()
        cached?.forEach { it.screen = def }
    }

    fun refreshScreensFromPrefs() {
        val def = defaultScreen()
        val remember = Prefs.getBool(context, Prefs.KEY_REMEMBER_SCREEN, true)
        cached?.forEach { e ->
            val stored = Prefs.rememberedScreen(context, e.pkg)
            e.screen = if (remember && stored >= 0) stored else def
        }
    }

    /* ======================= 最近使用与 Dock ======================= */

    fun recentPackages(): List<String> {
        val raw = Prefs.getString(context, Prefs.KEY_RECENT_APPS, "")
        if (raw.isEmpty()) return emptyList()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun recordLaunch(pkg: String) {
        val list = recentPackages().toMutableList()
        list.remove(pkg)
        list.add(0, pkg)
        while (list.size > 24) list.removeAt(list.size - 1)
        Prefs.setString(context, Prefs.KEY_RECENT_APPS, list.joinToString(","))
    }

    fun clearRecent() {
        Prefs.remove(context, Prefs.KEY_RECENT_APPS)
    }

    /** Dock 应用：最近使用的应用优先，不足时按名称补齐（保证 Dock 始终可用）。 */
    fun dockApps(apps: List<AppEntry>, max: Int): List<AppEntry> {
        val result = ArrayList<AppEntry>(max)
        val byPkg = HashMap<String, AppEntry>(apps.size)
        for (a in apps) byPkg[a.pkg] = a
        for (pkg in recentPackages()) {
            val e = byPkg[pkg]
            if (e != null && result.none { it.pkg == pkg }) result.add(e)
            if (result.size >= max) break
        }
        if (result.size < max) {
            for (a in apps) {
                if (result.none { it.pkg == a.pkg }) result.add(a)
                if (result.size >= max) break
            }
        }
        return result
    }

    /* ======================= 筛选 / 排序 ======================= */

    fun filter(apps: List<AppEntry>, query: String, filter: Int, sort: Int): List<AppEntry> {
        val q = query.trim().lowercase(Locale.ROOT)
        val out = ArrayList<AppEntry>(apps.size)
        for (a in apps) {
            if (filter == 1 && a.screen != 0) continue
            if (filter == 2 && a.screen != 1) continue
            if (q.isNotEmpty() && !a.searchKey.contains(q)) continue
            out.add(a)
        }
        when (sort) {
            1 -> out.sortWith { a, b -> collator.compare(a.label, b.label) }
            2 -> out.sortWith { a, b ->
                if (a.screen != b.screen) a.screen - b.screen else collator.compare(a.label, b.label)
            }
            else -> {
                val order = HashMap<String, Int>()
                recentPackages().forEachIndexed { idx, pkg -> if (!order.containsKey(pkg)) order[pkg] = idx }
                out.sortWith { a, b ->
                    val oa = order[a.pkg] ?: Int.MAX_VALUE
                    val ob = order[b.pkg] ?: Int.MAX_VALUE
                    if (oa != ob) oa - ob else collator.compare(a.label, b.label)
                }
            }
        }
        return out
    }

    /* ======================= 启动 ======================= */

    fun launch(entry: AppEntry, screen: Int, onResult: (Boolean, Boolean) -> Unit) {
        val targetDisplay = if (screen == 0) 0 else lowerDisplayId
        val cmd = "am start --display $targetDisplay --activity-reorder-to-front -n ${entry.pkg}/${entry.cls}"
        Shell.exec(cmd) { r ->
            if (r.ok) {
                recordLaunch(entry.pkg)
                onResult(true, false)
            } else {
                val ok = fallbackLaunch(entry)
                if (ok) recordLaunch(entry.pkg)
                onResult(ok, true)
            }
        }
    }

    private fun fallbackLaunch(entry: AppEntry): Boolean {
        val intent = runCatching { pm.getLaunchIntentForPackage(entry.pkg) }.getOrNull() ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun releaseIcons() {
        cached?.forEach { it.icon?.recycle() }
        cached = null
    }

    companion object {
        private const val ICON_SIZE = 96
        private const val ICON_GC_BATCH = 8
        private const val ADAPTIVE_RADIUS = 22f
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"


        val TINTS = intArrayOf(
            Color.parseColor("#5B8DEF"), Color.parseColor("#3CCB7F"), Color.parseColor("#FF8A5C"),
            Color.parseColor("#F06AA8"), Color.parseColor("#9AA3B2"), Color.parseColor("#F2C94C"),
            Color.parseColor("#8C6BFF"), Color.parseColor("#5BB7D6"), Color.parseColor("#F2A65A"),
            Color.parseColor("#7AD38B"), Color.parseColor("#FFB454"), Color.parseColor("#7C8CFF"),
        )
    }
}
