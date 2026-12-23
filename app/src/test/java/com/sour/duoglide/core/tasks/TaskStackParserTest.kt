package com.sour.duoglide.core.tasks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `am stack list` 解析单测（fixture 取自 RP Duo Android 16 实机输出格式）。 */
class TaskStackParserTest {

    private val fixture = """
RootTask id=1012 bounds=[0,0][1280,960] displayId=2 userId=0
 configuration={1.0 ?mcc0mnc [zh_CN_#Hans] ldltr sw480dp w640dp h480dp 320dpi lrg hdr widecg land night finger -keyb/v/h -nav/h winConfig={ mBounds=Rect(0, 0 - 1280, 960) mAppBounds=Rect(0, 0 - 1280, 960) mMaxBounds=Rect(0, 0 - 1280, 960) mDisplayRotation=ROTATION_0 mWindowingMode=fullscreen mActivityType=standard mAlwaysOnTop=undefined mRotation=ROTATION_0} s.472 fontWeightAdjustment=0}
  taskId=1012: com.android.settings/com.android.settings.homepage.SettingsHomepageActivity bounds=[0,0][1280,960] userId=0 visible=true topActivity=ComponentInfo{com.android.settings/com.android.settings.homepage.SettingsHomepageActivity}

RootTask id=998 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={1.0 ?mcc0mnc [zh_CN_#Hans] ldltr sw468dp w833dp h468dp 369dpi nrml long hdr widecg land night finger -keyb/v/h -nav/h winConfig={ mBounds=Rect(0, 0 - 1920, 1080) mAppBounds=Rect(0, 0 - 1920, 1080) mMaxBounds=Rect(0, 0 - 1920, 1080) mDisplayRotation=ROTATION_90 mWindowingMode=fullscreen mActivityType=home mAlwaysOnTop=undefined mRotation=ROTATION_90} s.472 fontWeightAdjustment=0}
  taskId=1007: rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity bounds=[0,0][1920,1080] userId=0 visible=false topActivity=ComponentInfo{rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity}

RootTask id=810 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={1.0 ?mcc0mnc [zh_CN_#Hans] ldltr sw468dp w833dp h468dp 369dpi nrml long hdr widecg land night finger -keyb/v/h -nav/h winConfig={ mBounds=Rect(0, 0 - 1920, 1080) mAppBounds=Rect(0, 0 - 1920, 1080) mMaxBounds=Rect(0, 0 - 1920, 1080) mDisplayRotation=ROTATION_90 mWindowingMode=fullscreen mActivityType=recents mAlwaysOnTop=undefined mRotation=ROTATION_90} s.472 fontWeightAdjustment=0}
  taskId=810: com.android.launcher3/com.android.quickstep.RecentsActivity bounds=[0,0][1920,1080] userId=0 visible=false topActivity=ComponentInfo{com.android.launcher3/com.android.quickstep.RecentsActivity}

RootTask id=3 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={1.0 ?mcc0mnc [zh_CN_#Hans] ldltr sw468dp w833dp h468dp 369dpi nrml long hdr widecg land night finger -keyb/v/h -nav/h winConfig={ mBounds=Rect(0, 0 - 1920, 1080) mAppBounds=Rect(0, 0 - 1920, 1080) mMaxBounds=Rect(0, 0 - 1920, 1080) mDisplayRotation=ROTATION_90 mWindowingMode=fullscreen mActivityType=undefined mAlwaysOnTop=undefined mRotation=ROTATION_90} s.472 fontWeightAdjustment=0}
  taskId=4: unknown bounds=[0,0][1920,1080] userId=0 visible=false
  taskId=5: unknown bounds=[1920,0][2880,1080] userId=0 visible=false

RootTask id=917 bounds=[0,0][1280,960] displayId=2 userId=0
 configuration={1.0 ?mcc0mnc [zh_CN_#Hans] ldltr sw480dp w640dp h480dp 320dpi lrg hdr widecg land night finger -keyb/v/h -nav/h winConfig={ mBounds=Rect(0, 0 - 1280, 960) mAppBounds=Rect(0, 0 - 1280, 960) mMaxBounds=Rect(0, 0 - 1280, 960) mDisplayRotation=ROTATION_0 mWindowingMode=fullscreen mActivityType=home mAlwaysOnTop=undefined mRotation=ROTATION_0} s.472 fontWeightAdjustment=0}
  taskId=1001: com.android.launcher3/com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher bounds=[0,0][1280,960] userId=0 visible=true topActivity=ComponentInfo{rip.moth.cocoonshell/rip.moth.cocoonshell.ExternalDisplayActivity}
  taskId=1006: rip.moth.cocoonshell/rip.moth.cocoonshell.ExternalDisplayActivity bounds=[0,0][1280,960] userId=0 visible=true topActivity=ComponentInfo{rip.moth.cocoonshell/rip.moth.cocoonshell.ExternalDisplayActivity}
    """.trimIndent()

    @Test
    fun parsesOnlyStandardNonExcludedTasks() {
        val list = TaskStackParser.parse(fixture)
        assertEquals(1, list.size)
        val t = list[0]
        assertEquals(1012, t.rootId)
        assertEquals(1012, t.taskId)
        assertEquals(2, t.displayId)
        assertEquals("com.android.settings", t.pkg)
        assertEquals("com.android.settings.homepage.SettingsHomepageActivity", t.cls)
        assertEquals("com.android.settings/com.android.settings.homepage.SettingsHomepageActivity", t.component)
        assertTrue(t.visible)
    }

    @Test
    fun visibleTasksFirst_keepingRelativeOrder() {
        val out = """
RootTask id=20 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=20: com.a/.Bg bounds=[0,0][1920,1080] userId=0 visible=false topActivity=ComponentInfo{com.a/com.a.Bg}
RootTask id=21 bounds=[0,0][1280,960] displayId=2 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=21: com.b/.Fg2 bounds=[0,0][1280,960] userId=0 visible=true topActivity=ComponentInfo{com.b/com.b.Fg2}
RootTask id=22 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=22: com.c/.Fg1 bounds=[0,0][1920,1080] userId=0 visible=true topActivity=ComponentInfo{com.c/com.c.Fg1}
        """.trimIndent()
        val list = TaskStackParser.parse(out)
        assertEquals(listOf(21, 22, 20), list.map { it.taskId })
        assertEquals("com.b.Fg2", list[0].cls)
        assertEquals(2, list[0].displayId)
        assertFalse(list[2].visible)
    }

    @Test
    fun excludesSystemPackagesAndOwnPackage() {
        val out = """
RootTask id=1 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=1: com.android.systemui/.SystemUi bounds=[0,0][1920,1080] userId=0 visible=true topActivity=ComponentInfo{com.android.systemui/com.android.systemui.SystemUi}
RootTask id=2 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=2: com.sour.duoglide/.MainActivity bounds=[0,0][1920,1080] userId=0 visible=true topActivity=ComponentInfo{com.sour.duoglide/com.sour.duoglide.MainActivity}
RootTask id=3 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=3: android/com.android.internal.app.ResolverActivity bounds=[0,0][1920,1080] userId=0 visible=true topActivity=ComponentInfo{android/com.android.internal.app.ResolverActivity}
RootTask id=4 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=4: com.keep.me/.MainActivity bounds=[0,0][1920,1080] userId=0 visible=true topActivity=ComponentInfo{com.keep.me/com.keep.me.MainActivity}
        """.trimIndent()
        val list = TaskStackParser.parse(out)
        assertEquals(listOf("com.keep.me"), list.map { it.pkg })
    }

    @Test
    fun topActivityMissing_fallsBackToTaskClass() {
        val out = """
RootTask id=40 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=40: com.x/.Main bounds=[0,0][1920,1080] userId=0 visible=true
        """.trimIndent()
        val list = TaskStackParser.parse(out)
        assertEquals(1, list.size)
        assertEquals("com.x", list[0].pkg)
        assertEquals("com.x.Main", list[0].cls)
    }

    @Test
    fun parseComponent_expandsRelativeAndRejectsUnsafeChars() {
        assertEquals(Pair("com.a.b", "com.a.b.MainActivity"), TaskStackParser.parseComponent("com.a.b/.MainActivity"))
        assertEquals(Pair("com.a", "com.a.Outer\$Inner"), TaskStackParser.parseComponent("com.a/com.a.Outer\$Inner"))
        assertNull(TaskStackParser.parseComponent("unknown"))
        assertNull(TaskStackParser.parseComponent("com.a;rm -rf /"))
        assertNull(TaskStackParser.parseComponent("com.a/com.a.Main;reboot"))
        assertNull(TaskStackParser.parseComponent("com.a/"))
    }

    @Test
    fun ignoresTasksWithoutVisibleOrRoot() {
        val out = """
RootTask id=50 bounds=[0,0][1920,1080] displayId=0 userId=0
 configuration={winConfig={ mActivityType=standard }}
  taskId=50: com.y/.A bounds=[0,0][1920,1080] userId=0 topActivity=ComponentInfo{com.y/com.y.A}
        """.trimIndent()
        assertTrue(TaskStackParser.parse(out).isEmpty())
    }
}
