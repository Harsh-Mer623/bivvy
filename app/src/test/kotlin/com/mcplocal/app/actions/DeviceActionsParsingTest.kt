package com.mcplocal.app.actions

import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceActionsParsingTest {

    @Test
    fun `alarm time is read from the part before the label`() {
        assertEquals(7 to 30, DeviceActions.parseAlarmTime("07:30 | gym"))
        assertEquals(7 to 30, DeviceActions.parseAlarmTime("7:30"))
    }

    @Test
    fun `a time inside the label is not mistaken for the alarm time`() {
        assertNull(DeviceActions.parseAlarmTime("soon | call at 9:15"))
    }

    @Test
    fun `calendar dates parse strictly`() {
        val parsed = DeviceActions.parseCalendarDateTime("2026-12-24 18:30")
        assertNotNull(parsed)
        val expected = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("2026-12-24 18:30")!!.time
        assertEquals(expected, parsed)
    }

    @Test
    fun `impossible dates are rejected instead of rolling over`() {
        assertNull(DeviceActions.parseCalendarDateTime("2026-13-45 25:99"))
        assertNull(DeviceActions.parseCalendarDateTime("2026-02-30 10:00"))
        assertNull(DeviceActions.parseCalendarDateTime("tomorrow"))
    }
}
