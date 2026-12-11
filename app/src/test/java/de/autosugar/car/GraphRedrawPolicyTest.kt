package de.autosugar.car

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphRedrawPolicyTest {

    private val t = 10_000_000L

    @Test
    fun `first render always draws`() {
        assertTrue(shouldRedrawGraph(renderedNewestMs = null, newestMs = t, scaleChanged = false, throttle = true))
    }

    @Test
    fun `scale change always draws`() {
        assertTrue(shouldRedrawGraph(renderedNewestMs = t, newestMs = t, scaleChanged = true, throttle = true))
    }

    @Test
    fun `unthrottled redraws on any newer reading`() {
        assertTrue(shouldRedrawGraph(renderedNewestMs = t, newestMs = t + 60_000L, scaleChanged = false, throttle = false))
    }

    @Test
    fun `unthrottled does not redraw without a newer reading`() {
        assertFalse(shouldRedrawGraph(renderedNewestMs = t, newestMs = t, scaleChanged = false, throttle = false))
    }

    @Test
    fun `throttled waits for MIN_GRAPH_ADVANCE_MS`() {
        assertFalse(shouldRedrawGraph(renderedNewestMs = t, newestMs = t + 60_000L, scaleChanged = false, throttle = true))
        assertTrue(shouldRedrawGraph(renderedNewestMs = t, newestMs = t + 270_000L, scaleChanged = false, throttle = true))
    }

    @Test
    fun `redraw per reading is the shipped default`() {
        assertFalse(GRAPH_REDRAW_THROTTLE_ENABLED)
    }
}
