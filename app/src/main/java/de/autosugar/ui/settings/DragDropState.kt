package de.autosugar.ui.settings

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

/**
 * Long-press reordering of the profile cards. [visibleItems] are the list's laid-out rows;
 * [headerCount] rows sit above the first card. The screen keeps one instance and updates
 * [headerCount] in place, because the gesture handler holds on to the instance it first saw.
 * [draggingIndex] is a profile index, so a drag in progress survives a header change.
 */
internal class DragDropState(
    private val visibleItems: () -> List<LazyListItemInfo>,
    headerCount: Int,
    private val onSwap: (Int, Int) -> Unit,
) {
    var headerCount by mutableIntStateOf(headerCount)
    var draggingIndex by mutableStateOf<Int?>(null)
        private set
    var dragOffset by mutableFloatStateOf(0f)
        private set

    fun onDragStart(touchY: Float) {
        val item = visibleItems()
            .filter { it.index >= headerCount }
            .firstOrNull { touchY.roundToInt() in it.offset..(it.offset + it.size) }
        draggingIndex = item?.let { it.index - headerCount }
        dragOffset = 0f
    }

    fun onDrag(dy: Float) {
        val idx = draggingIndex ?: return
        dragOffset += dy
        val absoluteIdx = idx + headerCount
        val items = visibleItems()
        val dragged = items.firstOrNull { it.index == absoluteIdx } ?: return
        val centerY = dragged.offset.toFloat() + dragOffset + dragged.size / 2f
        val target = items
            .filter { it.index >= headerCount && it.index != absoluteIdx }
            .firstOrNull { centerY.roundToInt() in it.offset..(it.offset + it.size) }
        if (target != null) {
            val targetIdx = target.index - headerCount
            dragOffset += dragged.offset - target.offset
            onSwap(idx, targetIdx)
            draggingIndex = targetIdx
        }
    }

    fun onDragEnd() {
        draggingIndex = null
        dragOffset = 0f
    }
}
