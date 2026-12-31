package com.rayneodex.desktop

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaSafetyTest {
    @Test
    fun rilevaFontScaleEScreenLayoutAncheConMisurePareggiate() {
        val needed = CinemaSafety.neededChanges(
            deskFontScale = 1.15f,
            glassesFontScale = 1.0f,
            deskDpi = 240,
            glassesDpi = 240,
            deskW = 1920,
            deskH = 1080,
            glassesW = 1920,
            glassesH = 1080,
            deskScreenLayout = Configuration.SCREENLAYOUT_SIZE_LARGE or Configuration.SCREENLAYOUT_LONG_YES,
            glassesScreenLayout = Configuration.SCREENLAYOUT_SIZE_NORMAL or Configuration.SCREENLAYOUT_LONG_YES,
            deskColorMode = 0,
            glassesColorMode = 0,
            sizeMatched = true,
        )
        assertTrue(needed and ActivityInfo.CONFIG_FONT_SCALE != 0)
        assertTrue(needed and ActivityInfo.CONFIG_SCREEN_LAYOUT != 0)
        assertEquals(0, needed and ActivityInfo.CONFIG_DENSITY)

        // CloudGear non dichiara fontScale né screenLayout -> manca entrambi
        val declaredCloudGear = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_KEYBOARD_HIDDEN
        val missing = CinemaSafety.missingChanges(declaredCloudGear, needed)
        assertTrue(missing and ActivityInfo.CONFIG_FONT_SCALE != 0)
        assertTrue(missing and ActivityInfo.CONFIG_SCREEN_LAYOUT != 0)
        assertEquals("fontScale, screenLayout", CinemaSafety.describe(missing))

        // Un'app che li dichiara entrambi può passare nel Cinema sugli occhiali senza wm_relaunch
        val declaredSafe = declaredCloudGear or ActivityInfo.CONFIG_FONT_SCALE or ActivityInfo.CONFIG_SCREEN_LAYOUT
        assertEquals(0, CinemaSafety.missingChanges(declaredSafe, needed))
    }

    @Test
    fun riconosceDialogDiPermesso() {
        assertTrue(CinemaSafety.isPermissionDialog("com.google.android.permissioncontroller", false))
        assertTrue(CinemaSafety.isPermissionDialog("com.bitwise.cloudgear", true))
        assertFalse(CinemaSafety.isPermissionDialog("com.bitwise.cloudgear", false))
    }
}
