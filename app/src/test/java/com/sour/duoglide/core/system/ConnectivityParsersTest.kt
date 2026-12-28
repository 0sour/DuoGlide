package com.sour.duoglide.core.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wi-Fi / 蓝牙解析器的 JVM 单测。
 *
 * 样本取自 Android 11–16 `cmd wifi status` / `cmd wifi list-scan-results` /
 * `dumpsys bluetooth_manager` 的常见输出（字段冗余、列对齐、`key=value` 混合），
 * 目的有二：证明格式兼容性，并锁死「认不出的行不抛异常、字段回落到安全默认值」的降级约定。
 */
class ConnectivityParsersTest {

    /* ======================= cmd wifi status ======================= */

    @Test
    fun wifiStatus_connectedOnFiveGhz() {
        val out = """
            Wifi is enabled
            Wifi is connected to "DuoHome-5G"
            WifiInfo: SSID: "DuoHome-5G", BSSID: aa:bb:cc:dd:ee:ff, Supplicant state: COMPLETED, RSSI: -52, Link speed: 866Mbps, Frequency: 5180MHz
        """.trimIndent()

        val s = ConnectivityParsers.parseWifiStatus(out)

        assertTrue(s.enabled)
        assertTrue(s.connected)
        assertEquals("DuoHome-5G", s.ssid)
        assertEquals(5180, s.freqMhz)
        assertEquals(-52, s.rssi)
        assertEquals(866, s.linkSpeedMbps)
        assertEquals("5 GHz", ConnectivityParsers.bandLabelOf(s.freqMhz))
        assertEquals(4, network(s.ssid, s.rssi, s.freqMhz).signalBars)
    }

    @Test
    fun wifiStatus_connectedOn24Ghz() {
        // 老版本没有 "Wifi is connected to"，只有 WifiInfo 一行；频段/信号/速率仍是 key: value
        val out = """
            Wifi is enabled
            WifiInfo: SSID: "DuoHome", Supplicant state: COMPLETED, RSSI: -61, Link speed: 144Mbps, Frequency: 2437MHz
        """.trimIndent()

        val s = ConnectivityParsers.parseWifiStatus(out)

        assertTrue(s.enabled)
        assertTrue(s.connected)
        assertEquals("DuoHome", s.ssid)
        assertEquals(2437, s.freqMhz)
        assertEquals(-61, s.rssi)
        assertEquals(144, s.linkSpeedMbps)
        assertEquals("2.4 GHz", ConnectivityParsers.bandLabelOf(s.freqMhz))
        assertEquals(3, network(s.ssid, s.rssi, s.freqMhz).signalBars)
    }

    @Test
    fun wifiStatus_enabledButNotConnected_clearsStaleDetails() {
        // 未连接时 SSID 是 <unknown ssid> 占位值，必须判成「无连接」而不是把占位串当网络名
        val out = """
            Wifi is enabled
            WifiInfo: SSID: <unknown ssid>, BSSID: 02:00:00:00:00:00, Supplicant state: DISCONNECTED, RSSI: -127, Link speed: -1Mbps, Frequency: 0MHz
            WifiState: DISCONNECTED
        """.trimIndent()

        val s = ConnectivityParsers.parseWifiStatus(out)

        assertTrue(s.enabled)
        assertFalse(s.connected)
        assertEquals("", s.ssid)
        assertEquals(0, s.freqMhz)
        assertEquals(-100, s.rssi)
        assertEquals(0, s.linkSpeedMbps)
        assertEquals("", ConnectivityParsers.bandLabelOf(s.freqMhz))
    }

    @Test
    fun wifiStatus_disabled() {
        val s = ConnectivityParsers.parseWifiStatus("Wifi is disabled\n")

        assertFalse(s.enabled)
        assertFalse(s.connected)
        assertEquals("", s.ssid)
        assertEquals(-100, s.rssi)
    }

    @Test
    fun wifiStatus_blankInputFallsBackToDefaults() {
        val s = ConnectivityParsers.parseWifiStatus("")

        assertFalse(s.enabled)
        assertFalse(s.connected)
        assertEquals(-100, s.rssi)
        assertEquals(0, s.linkSpeedMbps)
    }

    /* ======================= cmd wifi list-scan-results ======================= */

    @Test
    fun scanResults_dedupesHiddenNetworksAndSorts() {
        val out = buildString {
            appendLine("SSID                              BSSID              FREQ   LEVEL   FLAGS")
            appendLine(scanLine("DuoHome", "aa:bb:cc:00:00:01", 2437, -60, "[WPA2-PSK-CCMP][ESS]"))
            // 同一 SSID 的第二个 BSSID：信号更强，应保留这一条（freq 也随之更新）
            appendLine(scanLine("DuoHome", "aa:bb:cc:00:00:09", 5745, -48, "[WPA2-PSK-CCMP][ESS]"))
            appendLine(scanLine("Guest-Net", "aa:bb:cc:00:00:02", 5180, -72, "[ESS]"))
            appendLine(scanLine("Cafe-Open", "aa:bb:cc:00:00:03", 2437, -80, "[ESS]"))
            // 空 SSID（隐藏网络）必须跳过
            appendLine(scanLine("", "aa:bb:cc:00:00:04", 2437, -55, "[ESS]"))
            appendLine(scanLine("<hidden>", "aa:bb:cc:00:00:05", 5180, -50, "[ESS]"))
        }

        val list = ConnectivityParsers.parseWifiScanResults(out, "DuoHome")

        assertEquals(3, list.size)
        // 已连接网络排最前，其余按 RSSI 降序
        assertEquals("DuoHome", list[0].ssid)
        assertTrue(list[0].connected)
        assertEquals(-48, list[0].rssi)
        assertEquals(5745, list[0].freqMhz)
        assertEquals("aa:bb:cc:00:00:09", list[0].bssid)
        assertTrue(list[0].secured)

        assertEquals("Guest-Net", list[1].ssid)
        assertFalse(list[1].connected)
        assertFalse(list[1].secured)

        assertEquals("Cafe-Open", list[2].ssid)
        assertEquals(-80, list[2].rssi)
        assertEquals(1, list[2].signalBars)
    }

    @Test
    fun scanResults_keepsTwelveStrongest() {
        val out = buildString {
            for (i in 0 until 20) {
                val ssid = "Net-" + i.toString().padStart(2, '0')
                val bssid = "aa:bb:cc:00:" + i.toString().padStart(2, '0') + ":01"
                appendLine(scanLine(ssid, bssid, 2437, -40 - i, "[ESS]"))
            }
        }

        val list = ConnectivityParsers.parseWifiScanResults(out, "")

        assertEquals(ConnectivityParsers.MAX_SCAN_ITEMS, list.size)
        assertEquals("Net-00", list.first().ssid)
        assertEquals("Net-11", list.last().ssid)
        for (i in 1 until list.size) {
            assertTrue("第 $i 项应按 RSSI 降序", list[i - 1].rssi >= list[i].rssi)
        }
    }

    @Test
    fun scanResults_blankInputIsEmpty() {
        assertTrue(ConnectivityParsers.parseWifiScanResults("", "DuoHome").isEmpty())
        assertTrue(ConnectivityParsers.parseWifiScanResults("   \n\n", "").isEmpty())
    }

    /* ======================= dumpsys bluetooth_manager ======================= */

    @Test
    fun btDevices_parsesTypesBatteryAndConnectedFirst() {
        val out = """
            Bluetooth Status
              enabled: true
              state: ON
            Bonded devices:
              38:18:4C:AA:BB:01 [Xbox Wireless Controller]
              00:1B:DC:11:22:33 [WH-1000XM4]
              AA:BB:CC:DD:EE:01 [Keychron K3]
              D4:11:22:33:44:55 [Mi Speaker]
            mConnectedDevices: {38:18:4C:AA:BB:01=1, 00:1B:DC:11:22:33=22}
            Devices:
              38:18:4C:AA:BB:01
                Battery level: 65
              00:1B:DC:11:22:33
                Battery level: 80
        """.trimIndent()

        val list = ConnectivityParsers.parseBluetoothDevices(out)

        assertEquals(4, list.size)
        // 已连接优先，其次按名字排序
        assertEquals("WH-1000XM4", list[0].name)
        assertTrue(list[0].connected)
        assertEquals(80, list[0].batteryPercent)
        assertEquals(ConnectivityParsers.TYPE_AUDIO, list[0].typeLabel)
        assertEquals("00:1B:DC:11:22:33", list[0].address)

        assertEquals("Xbox Wireless Controller", list[1].name)
        assertTrue(list[1].connected)
        assertEquals(65, list[1].batteryPercent)
        assertEquals(ConnectivityParsers.TYPE_GAMEPAD, list[1].typeLabel)

        assertEquals("Keychron K3", list[2].name)
        assertFalse(list[2].connected)
        assertEquals(-1, list[2].batteryPercent)
        assertEquals(ConnectivityParsers.TYPE_KEYBOARD, list[2].typeLabel)

        assertEquals("Mi Speaker", list[3].name)
        assertFalse(list[3].connected)
        assertEquals(ConnectivityParsers.TYPE_AUDIO, list[3].typeLabel)

        assertTrue(ConnectivityParsers.parseBluetoothEnabled(out) == true)
        assertEquals("2 台已连", ConnectivityParsers.btConnectedSummary(list, true))
    }

    @Test
    fun btDevices_singleConnectedGamepadGetsTypeSummary() {
        val out = """
            Bluetooth Status
              enabled: true
            Bonded devices:
              38:18:4C:AA:BB:01 [8BitDo Pro 2]
            mConnectedDevices: {38:18:4C:AA:BB:01=1}
        """.trimIndent()

        val list = ConnectivityParsers.parseBluetoothDevices(out)

        assertEquals(1, list.size)
        assertTrue(list[0].connected)
        assertEquals(ConnectivityParsers.TYPE_GAMEPAD, list[0].typeLabel)
        assertEquals("手柄已连", ConnectivityParsers.btConnectedSummary(list, true))

        // 开关状态决定摘要；设备为空时回到「已开启 / 已关闭」
        assertEquals("已开启", ConnectivityParsers.btConnectedSummary(emptyList(), true))
        assertEquals("已关闭", ConnectivityParsers.btConnectedSummary(list, false))
    }

    @Test
    fun btDevices_blankInputIsEmptyAndEnabledUnknown() {
        assertTrue(ConnectivityParsers.parseBluetoothDevices("").isEmpty())
        assertNull(ConnectivityParsers.parseBluetoothEnabled(""))
        assertNull(ConnectivityParsers.parseBluetoothEnabled("Bluetooth Status\n  address: 11:22:33:44:55:66\n"))
    }

    @Test
    fun btEnabled_parsesKeyValueAndStateForms() {
        assertEquals(true, ConnectivityParsers.parseBluetoothEnabled("enabled: true\n"))
        assertEquals(false, ConnectivityParsers.parseBluetoothEnabled("enabled=false\n"))
        assertEquals(true, ConnectivityParsers.parseBluetoothEnabled("BluetoothManagerService: state: ON\n"))
        assertEquals(false, ConnectivityParsers.parseBluetoothEnabled("BluetoothManagerService: state: OFF\n"))
    }

    /* ======================= 类型推断 / 频段 / 信号 ======================= */

    @Test
    fun btTypeLabel_matchesKeywordsCaseInsensitively() {
        assertEquals(ConnectivityParsers.TYPE_GAMEPAD, ConnectivityParsers.btTypeLabel("DualSense Wireless"))
        assertEquals(ConnectivityParsers.TYPE_GAMEPAD, ConnectivityParsers.btTypeLabel("switch pro controller"))
        assertEquals(ConnectivityParsers.TYPE_AUDIO, ConnectivityParsers.btTypeLabel("Buds2 Pro"))
        assertEquals(ConnectivityParsers.TYPE_AUDIO, ConnectivityParsers.btTypeLabel("JBL Flip 6"))
        assertEquals(ConnectivityParsers.TYPE_KEYBOARD, ConnectivityParsers.btTypeLabel("MX Mouse"))
        assertEquals(ConnectivityParsers.TYPE_KEYBOARD, ConnectivityParsers.btTypeLabel("蓝牙键盘"))
        assertEquals(ConnectivityParsers.TYPE_OTHER, ConnectivityParsers.btTypeLabel("Pixel 8"))
    }

    @Test
    fun bandLabelAndSignalBars_thresholds() {
        assertEquals("6 GHz", ConnectivityParsers.bandLabelOf(5955))
        assertEquals("6 GHz", ConnectivityParsers.bandLabelOf(5925))
        assertEquals("5 GHz", ConnectivityParsers.bandLabelOf(5180))
        assertEquals("5 GHz", ConnectivityParsers.bandLabelOf(4900))
        assertEquals("2.4 GHz", ConnectivityParsers.bandLabelOf(2437))
        assertEquals("2.4 GHz", ConnectivityParsers.bandLabelOf(2484))
        assertEquals("", ConnectivityParsers.bandLabelOf(0))

        assertEquals(4, network("a", -50).signalBars)
        assertEquals(4, network("a", -55).signalBars)
        assertEquals(3, network("a", -56).signalBars)
        assertEquals(3, network("a", -67).signalBars)
        assertEquals(2, network("a", -68).signalBars)
        assertEquals(2, network("a", -78).signalBars)
        assertEquals(1, network("a", -79).signalBars)
        assertEquals(1, network("a", -100).signalBars)
    }

    /* ======================= sanitizeSsid 注入防护 ======================= */

    @Test
    fun sanitizeSsid_rejectsShellInjection() {
        assertNull(ConnectivityParsers.sanitizeSsid(""))
        assertNull(ConnectivityParsers.sanitizeSsid("    "))
        assertNull(ConnectivityParsers.sanitizeSsid("evil\nSSID"))
        assertNull(ConnectivityParsers.sanitizeSsid("evil\rSSID"))
        assertNull(ConnectivityParsers.sanitizeSsid("a;reboot"))
        assertNull(ConnectivityParsers.sanitizeSsid("a && rm -rf /"))
        assertNull(ConnectivityParsers.sanitizeSsid("`id`"))
        assertNull(ConnectivityParsers.sanitizeSsid("\$(whoami)"))
        assertNull(ConnectivityParsers.sanitizeSsid("a\"b"))
        assertNull(ConnectivityParsers.sanitizeSsid("a\\b"))
        assertNull(ConnectivityParsers.sanitizeSsid("a|b"))
        assertNull(ConnectivityParsers.sanitizeSsid("a<b>c"))
        // 首字符为 '-' 会被 cmd 当成参数开关
        assertNull(ConnectivityParsers.sanitizeSsid("-oops"))
        // 超长（> 32）
        assertNull(ConnectivityParsers.sanitizeSsid("x".repeat(33)))
    }

    @Test
    fun sanitizeSsid_allowsNormalNames() {
        assertEquals("DuoHome 5G", ConnectivityParsers.sanitizeSsid("  DuoHome 5G  "))
        assertEquals("咖啡厅 Wi-Fi", ConnectivityParsers.sanitizeSsid("咖啡厅 Wi-Fi"))
        assertEquals("My_Net.2", ConnectivityParsers.sanitizeSsid("My_Net.2"))
        assertEquals("x".repeat(32), ConnectivityParsers.sanitizeSsid("x".repeat(32)))
        assertNotNull(ConnectivityParsers.sanitizeSsid("Home"))
    }

    /* ======================= 工具 ======================= */

    /** 构造一列对齐的扫描结果行：`SSID（补空格）BSSID FREQ LEVEL FLAGS`。 */
    private fun scanLine(ssid: String, bssid: String, freq: Int, level: Int, flags: String): String =
        ssid.padEnd(32) + "  " + bssid + "  " + freq + "     " + level + "     " + flags

    private fun network(ssid: String, rssi: Int, freqMhz: Int = 0): WifiNetworkItem =
        WifiNetworkItem(
            ssid = ssid,
            bssid = "",
            rssi = rssi,
            freqMhz = freqMhz,
            secured = false,
            connected = false,
        )
}
