package de.autosugar.car

import org.junit.Assert.assertEquals
import org.junit.Test

class MonitorStarterTest {

    @Test
    fun `nothing wanted is not started`() {
        assertEquals(StartOutcome.NOT_WANTED, startDecision(widgetPlaced = false, autoStartSetting = false, startAccepted = true))
    }

    @Test
    fun `accepted start is started`() {
        assertEquals(StartOutcome.STARTED, startDecision(widgetPlaced = false, autoStartSetting = true, startAccepted = true))
    }

    @Test
    fun `refused with widget relies on the widget`() {
        assertEquals(StartOutcome.REFUSED_WIDGET, startDecision(widgetPlaced = true, autoStartSetting = true, startAccepted = false))
    }

    @Test
    fun `refused without widget notifies`() {
        assertEquals(StartOutcome.REFUSED_NOTIFY, startDecision(widgetPlaced = false, autoStartSetting = true, startAccepted = false))
    }
}
