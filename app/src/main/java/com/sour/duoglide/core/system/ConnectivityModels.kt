package com.sour.duoglide.core.system

/**
 * Wi-Fi / 蓝牙展开面板的数据模型与解析器（纯 Kotlin，无 android.* 依赖，可 JVM 单测）。
 *
 * 数据来源是 Shizuku（shell 身份）的**只读**输出：
 * - `cmd wifi status`
 * - `cmd wifi list-scan-results`
 * - `dumpsys bluetooth_manager`
 *
 * Android 11–16 各版本的输出格式差异很大（有的按列对齐、有的 `key=value`、有的字段带引号），
 * 因此解析策略统一为「按行取特征 + 多套正则兜底」：认不出的行直接跳过，
 * 认不出的字段回落到安全默认值（ssid="" / rssi=-100 / linkSpeed=0），绝不抛异常。
 */
data class WifiNetworkItem(
    val ssid: String,
    val bssid: String,
    val rssi: Int,          // dBm，如 -52
    val freqMhz: Int,       // 如 5180 → 5 GHz，2437 → 2.4 GHz
    val secured: Boolean,
    val connected: Boolean,
) {
    /** 频段展示文本："6 GHz" / "5 GHz" / "2.4 GHz" / ""（频段未知）。 */
    val bandLabel: String get() = ConnectivityParsers.bandLabelOf(freqMhz)

    /** 信号格数 1..4（阈值与系统设置页一致：-55 / -67 / -78 dBm）。 */
    val signalBars: Int get() = when {
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -78 -> 2
        else -> 1
    }
}

/** Wi-Fi 当前连接摘要（[parseWifiStatus] 的结果）。 */
data class WifiStatusSummary(
    val enabled: Boolean = false,
    val connected: Boolean = false,
    val ssid: String = "",
    val freqMhz: Int = 0,
    val rssi: Int = -100,
    val linkSpeedMbps: Int = 0,
)

/** 蓝牙设备条目（已配对 / 已连接的统一模型）。 */
data class BtDeviceItem(
    val name: String,
    val address: String,
    val connected: Boolean,
    val batteryPercent: Int, // -1 表示未知
    val typeLabel: String,   // "手柄" / "音频" / "键盘" / "设备"
)

object ConnectivityParsers {

    /** 扫描列表最多展示条数（面板高度有限，超出部分丢弃弱信号项）。 */
    const val MAX_SCAN_ITEMS = 12

    /** SSID 长度上限（802.11 SSID 最大 32 字节）。 */
    const val SSID_MAX_CHARS = 32

    const val TYPE_GAMEPAD = "手柄"
    const val TYPE_AUDIO = "音频"
    const val TYPE_KEYBOARD = "键盘"
    const val TYPE_OTHER = "设备"

    /* ======================= 公共正则 ======================= */

    private val MAC_RE = Regex("(?i)\\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\\b")

    // SSID
    private val CONNECTED_TO_RE = Regex("(?i)wifi\\s+is\\s+connected\\s+to\\b")
    private val CONNECTED_SSID_RE = Regex("(?i)wifi\\s+is\\s+connected\\s+to\\s+[\"“]([^\"”]*)[\"”]")
    private val QUOTED_SSID_RE = Regex("(?i)\\bssid\\s*[=:]\\s*\"([^\"]*)\"")
    private val BARE_SSID_RE = Regex("(?i)\\bssid\\s*[=:]\\s*([^,;\\n]+)")

    // 开关状态
    private val WIFI_ENABLED_RE = Regex("(?i)wifi\\s+is\\s+enabled|wifi\\s+enabled\\s*[:=]\\s*true")
    private val WIFI_DISABLED_RE = Regex("(?i)wifi\\s+is\\s+disabled|wifi\\s+enabled\\s*[:=]\\s*false")
    private val SUPP_COMPLETED_RE = Regex("(?i)supplicant\\s+state\\s*:\\s*COMPLETED")

    // 频段 / 信号 / 速率
    private val KV_FREQ_RE = Regex("(?i)\\b(?:frequency|freq)\\s*[=:]?\\s*(\\d{2,5})\\s*(?:mhz)?")
    private val KV_RSSI_RE = Regex("(?i)\\b(?:rssi|level|signal(?:strength)?)\\s*[=:]?\\s*(-?\\d{1,3})")
    private val PURE_FREQ_TOKEN = Regex("^(\\d{4,5})(?:mhz)?\$", RegexOption.IGNORE_CASE)
    private val PURE_RSSI_TOKEN = Regex("^-\\d{1,3}\$")
    private val LINK_SPEED_RE = Regex("(?i)(?<!tx\\s)link\\s*speed\\s*[=:]?\\s*(\\d+)\\s*mbps")

    // 扫描列表
    private val SCAN_KV_SSID_RE = Regex("(?i)\\bssid\\s*[=:]\\s*\"?([^,\"]*)\"?")
    private val SECURED_RE = Regex(
        "(?i)(wpa|wep|sae|owe|psk|eap|ccmp|tkip|802\\.1x|enterprise)"
    )
    private val SCAN_INDEX_PREFIX_RE = Regex("^(?:#\\d+[:.)\\]]?\\s*|\\d+\\s+|[-*•|]+\\s+)")

    // 蓝牙
    private val BONDED_HEADER_RE = Regex("(?i)bonded devices")
    private val BT_MAP_HEADER_RE = Regex("(?i)mConnectedDevices")
    private val BT_LIST_HEADER_RE = Regex("(?i)^connected devices\\s*:?\\s*\$")
    private val BT_CONNECTED_MARK_RE = Regex(
        "(?i)connected\\s*[=:]\\s*true|state\\s*[=:]\\s*(?:\\d+\\s*)?CONNECTED\\b"
    )
    private val BATTERY_RE = Regex("(?i)\\bbattery\\b[^\\d\\n]{0,16}?(\\d{1,3})\\s*%?")
    private val NAME_KV_RE = Regex("(?i)\\bname\\s*[=:]\\s*([^,}\\)\\]]+)")
    private val BT_ENABLED_RE = Regex("(?i)\\benabled\\s*[:=]\\s*(true|false|1|0)")
    private val BT_STATE_RE = Regex("(?i)\\bstate\\s*[:=]\\s*(ON|OFF|TURNING_ON|TURNING_OFF)\\b")

    private val BT_GAMEPAD_RE = Regex(
        "(?i)controller|gamepad|game\\s?pad|joy-?con|xbox|dualsense|dualshock|8bitdo|手柄|switch pro"
    )
    private val BT_AUDIO_RE = Regex(
        "(?i)buds|pods|\\bwh-|\\bwf-|\\bwh\\d|headphone|headset|speaker|soundbar|earphone|earbud|" +
            "耳机|音箱|airpods|freebuds|soundcore|\\bbose\\b|\\bjbl\\b|beats|momentum|1000xm"
    )
    private val BT_KEYBOARD_RE = Regex(
        "(?i)keyboard|keychron|\\bmouse\\b|trackpad|keypad|键盘|鼠标|触控板"
    )

    /** `Wifi is enabled` / 行尾状态里出现过但不能当作 SSID 的占位值。 */
    private val INVALID_SSIDS = setOf(
        "<unknown ssid>", "<none>", "<hidden>", "<hidden network>", "unknown", "unknown ssid",
        "none", "null", "0x", "[ess]",
    )

    /* ======================= Wi-Fi 状态 ======================= */

    /**
     * 解析 `cmd wifi status`。
     *
     * 兼容以下常见行（顺序即优先级）：
     * - `Wifi is enabled` / `Wifi is disabled`（Android 12+ 新格式）
     * - `Wifi is connected to "SSID"`（Android 13+）
     * - `WifiInfo: SSID: "SSID", ..., RSSI: -52, Link speed: 866Mbps, Frequency: 5180MHz`（Android 11–14）
     * - `SSID: "x"` + `Frequency: 5180MHz` + `RSSI: -52` + `Link speed: 866Mbps`（分行格式）
     *
     * 未连接时 [WifiStatusSummary.ssid] 为空串（面板据此显示「已开启」而不是残留的旧网络名）。
     */
    fun parseWifiStatus(out: String): WifiStatusSummary {
        if (out.isBlank()) return WifiStatusSummary()
        val rawSsid = extractStatusSsid(out)
        val freqMhz = KV_FREQ_RE.find(out)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { isValidFreq(it) }
            ?: firstFreqToken(out)
            ?: 0
        val rssi = KV_RSSI_RE.find(out)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in -120..-1 } ?: -100
        val linkSpeed = LINK_SPEED_RE.find(out)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val connected = rawSsid.isNotEmpty() &&
            (CONNECTED_TO_RE.containsMatchIn(out) || SUPP_COMPLETED_RE.containsMatchIn(out))
        val enabled = when {
            WIFI_DISABLED_RE.containsMatchIn(out) -> false
            WIFI_ENABLED_RE.containsMatchIn(out) -> true
            rawSsid.isNotEmpty() -> true
            else -> false
        }
        return WifiStatusSummary(
            enabled = enabled,
            connected = connected,
            ssid = if (connected) rawSsid else "",
            freqMhz = if (connected) freqMhz else 0,
            rssi = if (connected) rssi else -100,
            linkSpeedMbps = if (connected) linkSpeed else 0,
        )
    }

    private fun extractStatusSsid(out: String): String {
        CONNECTED_SSID_RE.find(out)?.groupValues?.get(1)?.let { raw ->
            normalizeSsid(raw)?.let { return it }
        }
        QUOTED_SSID_RE.find(out)?.groupValues?.get(1)?.let { raw ->
            normalizeSsid(raw)?.let { return it }
        }
        BARE_SSID_RE.find(out)?.groupValues?.get(1)?.let { raw ->
            normalizeSsid(raw)?.let { return it }
        }
        return ""
    }

    private fun normalizeSsid(raw: String): String? {
        val s = raw.trim().trim('"', '\'', '“', '”').trim()
        if (s.isEmpty()) return null
        val lower = s.lowercase()
        if (lower in INVALID_SSIDS) return null
        // <unknown ssid> 之类占位值统一以尖括号包裹
        if (lower.startsWith("<") && lower.endsWith(">")) return null
        return s
    }

    private fun firstFreqToken(text: String): Int? {
        for (raw in text.split(' ', '\t', ',', ';')) {
            val token = raw.trim()
            if (token.isEmpty()) continue
            val v = PURE_FREQ_TOKEN.find(token)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (isValidFreq(v)) return v
        }
        return null
    }

    /* ======================= Wi-Fi 扫描列表 ======================= */

    /**
     * 解析 `cmd wifi list-scan-results`。
     *
     * 支持两种主流输出：按列对齐（`0  SSID  bssid  freq  level  flags`）与 `key=value`。
     * 规则：
     * - 按 SSID 去重，保留信号最强的那条 BSSID；
     * - 跳过空 SSID / 隐藏网络 / 表头 / 注释行；
     * - [currentSsid] 对应项标记 connected 并排最前，其余按 RSSI 降序；
     * - 最多返回 [MAX_SCAN_ITEMS] 条。
     */
    fun parseWifiScanResults(out: String, currentSsid: String): List<WifiNetworkItem> {
        if (out.isBlank()) return emptyList()
        val strongest = LinkedHashMap<String, WifiNetworkItem>()
        for (raw in out.lines()) {
            val item = parseScanLine(raw) ?: continue
            val key = item.ssid.lowercase()
            val prev = strongest[key]
            if (prev == null || item.rssi > prev.rssi) strongest[key] = item
        }
        if (strongest.isEmpty()) return emptyList()
        val currentKey = currentSsid.trim().lowercase()
        return strongest.values
            .map { it.copy(connected = currentKey.isNotEmpty() && it.ssid.lowercase() == currentKey) }
            .sortedWith(
                compareByDescending<WifiNetworkItem> { it.connected }
                    .thenByDescending { it.rssi }
                    .thenBy { it.ssid }
            )
            .take(MAX_SCAN_ITEMS)
    }

    private fun parseScanLine(raw: String): WifiNetworkItem? {
        val line = raw.trim()
        if (line.isEmpty()) return null
        val macMatch = MAC_RE.find(line)
        val bssid = macMatch?.value ?: ""
        val quotedSsid = QUOTED_SSID_RE.find(line)?.groupValues?.get(1)
        val kvSsid = SCAN_KV_SSID_RE.find(line)?.groupValues?.get(1)
        val headText = if (macMatch != null) line.substring(0, macMatch.range.first) else ""
        // 依次尝试：引号 SSID → key=value SSID → 行首 SSID；被 cleanScanSsid 拒掉的候选顺延下一个
        var rawSsid: String? = null
        var ssid: String? = null
        for (candidate in listOfNotNull(quotedSsid, kvSsid, if (macMatch != null) headText else null)) {
            val cleaned = cleanScanSsid(candidate)
            if (cleaned != null) {
                rawSsid = candidate
                ssid = cleaned
                break
            }
        }
        val chosenSsid = ssid ?: return null

        val kvFreq = KV_FREQ_RE.find(line)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { isValidFreq(it) }
        val kvRssi = KV_RSSI_RE.find(line)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in -120..-1 }
        var freqMhz = kvFreq ?: 0
        var rssi = kvRssi ?: -100
        if (kvFreq == null || kvRssi == null) {
            // 表格格式：频率 / 信号是裸数字列
            for (rawToken in line.split(' ', '\t')) {
                val token = rawToken.trim()
                if (token.isEmpty()) continue
                if (freqMhz == 0) {
                    val v = PURE_FREQ_TOKEN.find(token)?.groupValues?.get(1)?.toIntOrNull()
                    if (v != null && isValidFreq(v)) {
                        freqMhz = v
                        continue
                    }
                }
                if (kvRssi == null && PURE_RSSI_TOKEN.matches(token)) {
                    val v = token.toIntOrNull() ?: continue
                    if (v in -120..-20) rssi = v
                }
            }
        }
        val flags = if (rawSsid != null) line.replace(rawSsid, " ") else line
        val secured = SECURED_RE.containsMatchIn(flags)
        return WifiNetworkItem(
            ssid = chosenSsid,
            bssid = bssid,
            rssi = rssi,
            freqMhz = freqMhz,
            secured = secured,
            connected = false,
        )
    }

    /** 去掉行首序号 / 项目符号与引号，过滤隐藏网络与占位值。 */
    private fun cleanScanSsid(raw: String): String? {
        var s = raw.trim().trim('"').trim()
        s = s.removePrefix("*").trim()
        s = s.replace(SCAN_INDEX_PREFIX_RE, "").trim()
        s = s.trim('"', '\'', ',', '|', ':').trim()
        if (s.isEmpty()) return null
        // `bssid=aa:bb:.. freq=5180` 这类结构化尾巴不是 SSID
        if (s.contains('=') || MAC_RE.containsMatchIn(s)) return null
        val lower = s.lowercase()
        if (lower in INVALID_SSIDS) return null
        return s
    }

    /* ======================= 蓝牙 ======================= */

    /**
     * 解析 `dumpsys bluetooth_manager`。
     *
     * 提取 `Bonded devices:` 段里的 `MAC [名字]` 行、`mConnectedDevices` / `Connected devices:`
     * 段里的已连接地址，以及设备块内的 `battery level: NN`；按名称关键词推断类型标签；
     * 已连接设备排在最前。无法识别的行一律忽略。
     */
    fun parseBluetoothDevices(dumpsysOut: String): List<BtDeviceItem> {
        if (dumpsysOut.isBlank()) return emptyList()
        val lines = dumpsysOut.lines()
        val connected = collectConnectedAddresses(lines)
        val found = LinkedHashMap<String, MutableBtDevice>()
        var inBonded = false
        var lastAddress: String? = null

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val macMatch = MAC_RE.find(line)
            if (macMatch == null) {
                if (BONDED_HEADER_RE.containsMatchIn(line)) {
                    inBonded = true
                    continue
                }
                // 新的段落标题（如 `AdapterProperties:` / `Profile:`）结束配对设备段
                if (inBonded && !line.contains('=') && line.length < 48 &&
                    line.endsWith(':') && line.count { it == ':' } == 1
                ) {
                    inBonded = false
                }
                val level = BATTERY_RE.find(line)?.groupValues?.get(1)?.toIntOrNull()
                if (level != null && level in 0..100) {
                    val addr = lastAddress
                    val dev = if (addr != null) found[addr] else null
                    if (dev != null && dev.batteryPercent < 0) dev.batteryPercent = level
                }
                continue
            }
            val address = macMatch.value.uppercase()
            if (!inBonded && address !in connected) {
                lastAddress = null
                continue
            }
            val dev = found.getOrPut(address) { MutableBtDevice(address) }
            val name = deviceNameFromLine(line, macMatch)
            if (dev.name.isEmpty() && name.isNotEmpty()) dev.name = name
            lastAddress = address
        }

        if (found.isEmpty()) return emptyList()
        return found.values
            .map { dev ->
                BtDeviceItem(
                    name = dev.name.ifEmpty { dev.address },
                    address = dev.address,
                    connected = dev.address in connected,
                    batteryPercent = dev.batteryPercent,
                    typeLabel = btTypeLabel(dev.name),
                )
            }
            .sortedWith(
                compareByDescending<BtDeviceItem> { it.connected }
                    .thenBy { it.name.lowercase() }
            )
    }

    /** `dumpsys bluetooth_manager` 开头的启用状态；认不出返回 null（调用方保留原状态）。 */
    fun parseBluetoothEnabled(dumpsysOut: String): Boolean? {
        if (dumpsysOut.isBlank()) return null
        BT_ENABLED_RE.find(dumpsysOut)?.groupValues?.get(1)?.let { v ->
            return v.equals("true", true) || v == "1"
        }
        return when (BT_STATE_RE.find(dumpsysOut)?.groupValues?.get(1)?.uppercase()) {
            "ON" -> true
            "OFF" -> false
            else -> null
        }
    }

    /** 已连接设备摘要（快捷磁贴副标题）："手柄已连" / "2 台已连" / "已开启" / "已关闭"。 */
    fun btConnectedSummary(devices: List<BtDeviceItem>, enabled: Boolean): String {
        if (!enabled) return "已关闭"
        val connected = devices.filter { it.connected }
        if (connected.isEmpty()) return "已开启"
        if (connected.size == 1) {
            val type = connected[0].typeLabel
            return if (type.isNotEmpty() && type != TYPE_OTHER) "${type}已连" else "1 台已连"
        }
        return "${connected.size} 台已连"
    }

    /** 名称关键词 → 类型标签（顺序敏感：手柄 → 音频 → 键盘 → 设备）。 */
    fun btTypeLabel(name: String): String = when {
        BT_GAMEPAD_RE.containsMatchIn(name) -> TYPE_GAMEPAD
        BT_AUDIO_RE.containsMatchIn(name) -> TYPE_AUDIO
        BT_KEYBOARD_RE.containsMatchIn(name) -> TYPE_KEYBOARD
        else -> TYPE_OTHER
    }

    /** 频段标签（[WifiNetworkItem.bandLabel] 与状态摘要共用同一规则）。 */
    fun bandLabelOf(freqMhz: Int): String = when {
        freqMhz >= 5925 -> "6 GHz"
        freqMhz >= 4900 -> "5 GHz"
        freqMhz > 0 -> "2.4 GHz"
        else -> ""
    }

    /* ======================= SSID 安全校验 ======================= */

    /** SSID 里一律拒绝的 shell 元字符（命令参数统一用双引号包裹，这里是纵深防御）。 */
    private val FORBIDDEN_SSID_CHARS = charArrayOf(
        '`', '$', '"', '\\', ';', '|', '&', '<', '>',
    )

    /**
     * SSID 安全校验（防 shell 注入）。
     *
     * 拒绝：空白串、超过 32 字符、首字符为 `-`（会被 `cmd` 当成参数开关）、
     * 换行 / 回车 / 其他控制字符，以及反引号 `$` `"` `\` `;` `|` `&` `<` `>`。
     * 允许空格与中文（命令里一律用双引号包裹参数）。
     *
     * @return 合法 SSID（已 trim），非法返回 null。
     */
    fun sanitizeSsid(ssid: String): String? {
        val s = ssid.trim()
        if (s.isEmpty() || s.length > SSID_MAX_CHARS) return null
        if (s.first() == '-') return null
        for (c in s) {
            if (c.code < 0x20 || c.code == 0x7F) return null
            if (c in FORBIDDEN_SSID_CHARS) return null
        }
        return s
    }

    /* ======================= 内部工具 ======================= */

    private fun isValidFreq(freqMhz: Int): Boolean =
        freqMhz in 2400..2500 || freqMhz in 4900..5895 || freqMhz in 5925..7125

    private class MutableBtDevice(val address: String) {
        var name: String = ""
        var batteryPercent: Int = -1
    }

    /**
     * 已连接设备地址集合：`mConnectedDevices: {MAC=..., MAC=...}`（可跨行的大括号块）、
     * `Connected devices:` 列表段，以及显式 `connected=true` / `state=CONNECTED` 的行。
     */
    private fun collectConnectedAddresses(lines: List<String>): Set<String> {
        val out = LinkedHashSet<String>()
        var depth = 0
        var listMode = false
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) {
                if (depth <= 0) listMode = false
                continue
            }
            val isMapHeader = BT_MAP_HEADER_RE.containsMatchIn(line)
            val isListHeader = BT_LIST_HEADER_RE.matches(line)
            if (isMapHeader) depth = 0
            if (isListHeader) listMode = true
            if (isMapHeader || depth > 0 || listMode) {
                MAC_RE.findAll(line).forEach { out.add(it.value.uppercase()) }
            } else if (BT_CONNECTED_MARK_RE.containsMatchIn(line)) {
                MAC_RE.find(line)?.let { out.add(it.value.uppercase()) }
            }
            if (isMapHeader) {
                depth = (depth + line.count { it == '{' } - line.count { it == '}' }).coerceAtLeast(0)
            } else if (depth > 0) {
                depth = (depth + line.count { it == '{' } - line.count { it == '}' }).coerceAtLeast(0)
            }
            if (listMode && !isListHeader && line.endsWith(':') && !line.contains('=')) {
                listMode = false
            }
        }
        return out
    }

    /** 从含 MAC 的行里取设备名：优先 `name=xxx`，其次 AOSP 的 `MAC [名字]`，否则取 MAC 之后的文本。 */
    private fun deviceNameFromLine(line: String, macMatch: MatchResult): String {
        NAME_KV_RE.find(line)?.groupValues?.get(1)?.let { raw ->
            sanitizeDeviceName(raw).takeIf { it.isNotEmpty() }?.let { return it }
        }
        val rest = line.substring(macMatch.range.last + 1).trim()
        if (rest.isEmpty()) return ""
        // AOSP `Bonded devices:` 段的标准格式：`MAC [设备名]`
        if (rest.startsWith("[")) {
            return sanitizeDeviceName(rest.substringAfter('[').substringBefore(']'))
        }
        // `{MAC=[class=HID], ...}` / `=1,` 这类结构化尾巴不算名字
        if (rest.first() in "={(),}") return ""
        val name = rest.substringBefore(" [").substringBefore(" {").trim()
        return sanitizeDeviceName(name.trimEnd(',', ';', '|', '}', ')', '"', '\''))
    }

    private fun sanitizeDeviceName(raw: String): String {
        var name = raw.trim().trim('"', '\'').trim()
        if (name.isEmpty()) return ""
        if (name.equals("null", true) || name.startsWith("class=", true)) return ""
        if (MAC_RE.matches(name)) return ""
        if (name.length > 64) name = name.take(64).trim()
        return name
    }
}
