package de.autosugar.ui.settings

import androidx.compose.foundation.lazy.LazyListItemInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class DragDropStateTest {

    private data class Item(
        override val index: Int,
        override val offset: Int,
        override val size: Int = 100,
        override val key: Any = index,
        override val contentType: Any? = null,
    ) : LazyListItemInfo

    // Five rows, 100 px each: list index i spans i*100 until (i+1)*100.
    private val rows = (0..4).map { Item(index = it, offset = it * 100) }

    @Test
    fun `drag start follows a header count changed after the state was created`() {
        // The gesture handler keeps the instance from the first touch; a row appearing or
        // disappearing afterwards must still map touches to the right card.
        val state = DragDropState(visibleItems = { rows }, headerCount = 4, onSwap = { _, _ -> })
        state.headerCount = 2

        state.onDragStart(touchY = 250f) // list index 2, the first card with two header rows

        assertEquals(0, state.draggingIndex)
    }

    @Test
    fun `drag swaps cards using the current header count`() {
        val swaps = mutableListOf<Pair<Int, Int>>()
        val state = DragDropState(visibleItems = { rows }, headerCount = 4) { from, to -> swaps += from to to }
        state.headerCount = 2

        state.onDragStart(touchY = 250f)
        state.onDrag(dy = 100f) // the card's centre moves onto list index 3, the second card

        assertEquals(listOf(0 to 1), swaps)
        assertEquals(1, state.draggingIndex)
    }
}
