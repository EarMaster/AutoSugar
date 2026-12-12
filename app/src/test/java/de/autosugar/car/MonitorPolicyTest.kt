package de.autosugar.car

import org.junit.Assert.assertEquals
import org.junit.Test

class MonitorPolicyTest {

    private fun mode(
        widget: Boolean = false,
        setting: Boolean = false,
        car: Boolean = false,
        session: Boolean = false,
        screenOn: Boolean = true,
        alwaysOn: Boolean = true,
    ) = pollMode(widget, setting, car, session, screenOn, alwaysOn)

    @Test
    fun `nothing wanted stops`() {
        assertEquals(PollMode.STOP, mode())
    }

    @Test
    fun `widget with screen on polls for the widget`() {
        assertEquals(PollMode.WIDGET, mode(widget = true, screenOn = true))
    }

    @Test
    fun `widget with screen off waits`() {
        assertEquals(PollMode.WAIT, mode(widget = true, screenOn = false))
    }

    @Test
    fun `setting only waits for the car`() {
        assertEquals(PollMode.WAIT, mode(setting = true))
    }

    @Test
    fun `setting only and car connected alerts`() {
        assertEquals(PollMode.CAR, mode(setting = true, car = true))
    }

    @Test
    fun `widget and car connected alerts without a session`() {
        assertEquals(PollMode.CAR, mode(widget = true, car = true, screenOn = false))
    }

    @Test
    fun `no widget no setting but session and car alerts`() {
        assertEquals(PollMode.CAR, mode(session = true, car = true))
    }

    @Test
    fun `car connected without widget setting or session stops`() {
        assertEquals(PollMode.STOP, mode(car = true))
    }

    @Test
    fun `session without car stops`() {
        assertEquals(PollMode.STOP, mode(session = true))
    }

    @Test
    fun `legacy mode never waits`() {
        assertEquals(PollMode.STOP, mode(widget = true, alwaysOn = false))
    }

    @Test
    fun `legacy mode still alerts after a session`() {
        assertEquals(PollMode.CAR, mode(session = true, car = true, alwaysOn = false))
    }

    @Test
    fun `legacy mode ignores the widget for car alerts`() {
        assertEquals(PollMode.STOP, mode(widget = true, car = true, alwaysOn = false))
    }
}
