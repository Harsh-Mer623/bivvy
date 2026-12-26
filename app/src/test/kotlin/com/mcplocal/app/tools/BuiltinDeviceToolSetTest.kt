package com.mcplocal.app.tools

import com.mcplocal.app.actions.DeviceActions
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class BuiltinDeviceToolSetTest {

    private val deviceActions = mock(DeviceActions::class.java)
    private val toolSet = BuiltinDeviceToolSet(deviceActions)

    @Test
    fun `notify forwards the message verbatim`() {
        `when`(deviceActions.notify("hello")).thenReturn("notify_shown")
        assertEquals("notify_shown", toolSet.notify("hello"))
    }

    @Test
    fun `setAlarm without a label passes just the time through`() {
        `when`(deviceActions.setAlarm("07:30")).thenReturn("alarm_set")
        assertEquals("alarm_set", toolSet.setAlarm("07:30"))
    }

    @Test
    fun `setAlarm with a label joins time and label with the existing delimiter`() {
        `when`(deviceActions.setAlarm("07:30 | Wake up")).thenReturn("alarm_set")
        assertEquals("alarm_set", toolSet.setAlarm("07:30", "Wake up"))
    }

    @Test
    fun `addToCalendar joins date-time and title with the existing delimiter`() {
        `when`(deviceActions.addToCalendar("2026-09-01 09:00 | Standup")).thenReturn("calendar_event_added")
        assertEquals("calendar_event_added", toolSet.addToCalendar("2026-09-01 09:00", "Standup"))
    }
}
