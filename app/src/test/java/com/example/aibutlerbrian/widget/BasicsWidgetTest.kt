package com.example.aibutlerbrian.widget

import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaDeviceFunction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BasicsWidgetTest {

    @Test
    fun widgetLayout_hasExactly9RowsUnderGlance10ChildLimitWithExpectedLabelsAndKeycodes() {
        val rows = AiBrianBasicsWidget.ROWS
        assertEquals(9, rows.size)

        assertEquals(listOf("Big Lamp ON", "Big Lamp OFF"), rows[0].map { it.label })
        assertEquals(listOf("Spots ON", "Spots OFF"), rows[1].map { it.label })
        assertEquals(listOf("Vol -", "▲", "Vol +"), rows[2].map { it.label })
        assertEquals(listOf("◀", "OK", "▶"), rows[3].map { it.label })
        assertEquals(listOf("Back", "▼", "Home"), rows[4].map { it.label })
        assertEquals(listOf("1", "2", "3"), rows[5].map { it.label })
        assertEquals(listOf("4", "5", "6"), rows[6].map { it.label })
        assertEquals(listOf("7", "8", "9"), rows[7].map { it.label })
        assertEquals(listOf("TV Guide", "0", "Mute"), rows[8].map { it.label })

        // Verify exact Android TV ADB keycodes
        assertEquals(25, rows[2][0].keyCode) // Vol -
        assertEquals(19, rows[2][1].keyCode) // DPAD_UP
        assertEquals(24, rows[2][2].keyCode) // Vol +
        assertEquals(21, rows[3][0].keyCode) // DPAD_LEFT
        assertEquals(23, rows[3][1].keyCode) // DPAD_CENTER
        assertEquals(22, rows[3][2].keyCode) // DPAD_RIGHT
        assertEquals(4, rows[4][0].keyCode)  // BACK
        assertEquals(20, rows[4][1].keyCode) // DPAD_DOWN
        assertEquals(3, rows[4][2].keyCode)  // HOME

        assertEquals(listOf(8, 9, 10), rows[5].map { it.keyCode })   // 1..3
        assertEquals(listOf(11, 12, 13), rows[6].map { it.keyCode }) // 4..6
        assertEquals(listOf(14, 15, 16), rows[7].map { it.keyCode }) // 7..9
        assertEquals(172, rows[8][0].keyCode) // GUIDE
        assertEquals(7, rows[8][1].keyCode)   // 0
        assertEquals(164, rows[8][2].keyCode) // VOLUME_MUTE
    }

    @Test
    fun actionCallback_hasPublicZeroArgConstructorForR8AndGlanceReflection() {
        val ctor = AiBrianBasicsActionCallback::class.java.getConstructor()
        assertNotNull(ctor.newInstance())
    }

    @Test
    fun tclTvGuideAndBigLampHelpers_matchExpectedCommandsAndDevices() {
        assertEquals("input keyevent 172", BasicsWidgetCommandExecutor.buildKeyEventCommand(172))
        assertEquals(
            "am start -a android.intent.action.VIEW -d app://com.tcl.tv/epg",
            BasicsWidgetCommandExecutor.CMD_TCL_EPG_START,
        )
        assertEquals(400L, BasicsWidgetCommandExecutor.TCL_EPG_DOUBLE_START_DELAY_MS)

        assertTrue(BasicsWidgetCommandExecutor.isTclTvInForeground("mCurrentFocus=Window{abc com.tcl.tv/com.tcl.tv.TVActivity}"))
        assertFalse(BasicsWidgetCommandExecutor.isTclTvInForeground("mCurrentFocus=Window{abc com.netflix.ninja/MainActivity}"))
        assertTrue(BasicsWidgetCommandExecutor.isTclTvEpgOpen("mCurrentFocus=Window{abc com.tcl.tv/com.tcl.tv.epg.EpgActivity}"))
        assertFalse(BasicsWidgetCommandExecutor.isTclTvEpgOpen("mCurrentFocus=Window{abc com.tcl.tv/com.tcl.tv.TVActivity}"))

        val devices = listOf(
            TuyaDevice(
                id = "dev_little",
                name = "Little Lamp",
                category = "dj",
                productName = "Bulb",
                online = true,
                status = emptyList(),
                functions = listOf(TuyaDeviceFunction("switch_led", "Boolean", "{}")),
            ),
            TuyaDevice(
                id = "dev_big",
                name = "Big Lamp",
                category = "dj",
                productName = "Bulb",
                online = true,
                status = emptyList(),
                functions = listOf(TuyaDeviceFunction("switch_led", "Boolean", "{}")),
            ),
        )
        assertEquals("dev_big", BasicsWidgetCommandExecutor.findBigLampDevice(devices)?.id)
    }
}
