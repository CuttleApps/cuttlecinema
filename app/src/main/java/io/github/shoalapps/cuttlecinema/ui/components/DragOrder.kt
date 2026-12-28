package io.github.shoalapps.cuttlecinema.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import kotlin.math.abs

/**
 * A list whose rows, keyed by [id], can be dragged into another order.
 * [items] is what to show: the stored list, except while a row is under your finger.
 */
@Stable
class DragOrder<T>(private val list: LazyListState, stored: List<T>, private val id: (T) -> String, private val onDrop: (List<String>) -> Unit) {
    var items by mutableStateOf(stored)
        private set
    var dragged by mutableStateOf<String?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set

    /** The stored list has changed. */
    internal fun follow(stored: List<T>) { if (dragged == null) items = stored }

    internal fun start(key: String) { offset = 0f; dragged = key }

    internal fun drag(key: String, amount: Float) {
        offset += amount
        val rows = list.layoutInfo.visibleItemsInfo
        while (true) {
            val from = items.indexOfFirst { id(it) == key }
            if (from < 0) return
            val to = if (offset > 0) from + 1 else from - 1
            val neighbour = items.getOrNull(to)
            // Nothing beyond the ends to change places with.
            if (neighbour == null) { offset = 0f; return }
            val height = rows.firstOrNull { it.key == id(neighbour) }?.size ?: return
            if (abs(offset) <= height / 2f) return
            // The list holds on to its first row; without this it would follow that row down.
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
            items = items.toMutableList().apply { add(to, removeAt(from)) }
            offset -= if (to > from) height else -height
        }
    }

    internal fun drop() {
        if (dragged == null) return
        dragged = null
        offset = 0f
        onDrop(items.map(id))
    }

    /** Near an edge, the list moves along so a row can go further than the screen shows. */
    internal suspend fun scrollAlong(speed: Float) {
        val key = dragged ?: return
        while (true) {
            withFrameNanos { }
            val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: continue
            val top = row.offset + offset
            val step = when {
                offset < 0 && top < list.layoutInfo.viewportStartOffset -> -speed
                offset > 0 && top + row.size > list.layoutInfo.viewportEndOffset - list.layoutInfo.afterContentPadding -> speed
                else -> 0f
            }
            if (step != 0f) drag(key, list.scrollBy(step))
        }
    }
}

/** [onDrop] is given the ids in their new order, to store. */
@Composable
fun <T> rememberDragOrder(list: LazyListState, stored: List<T>, id: (T) -> String, onDrop: (List<String>) -> Unit): DragOrder<T> {
    val store by rememberUpdatedState(onDrop)
    val order = remember(list) { DragOrder(list, stored, id) { store(it) } }
    LaunchedEffect(order, stored, order.dragged) { order.follow(stored) }
    val speed = with(LocalDensity.current) { 8.dp.toPx() }
    LaunchedEffect(order, order.dragged) { order.scrollAlong(speed) }
    return order
}

/** The handle a row in a [DragOrder] is dragged by. */
@Composable
fun DragHandle(order: DragOrder<*>, key: String) {
    Box(
        Modifier
            .testTag("dragHandle")
            .pointerInput(order, key) {
                detectDragGestures(
                    onDragStart = { order.start(key) },
                    onDragEnd = { order.drop() },
                    onDragCancel = { order.drop() },
                ) { change, amount -> change.consume(); order.drag(key, amount.y) }
            }
            .size(48.dp),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.DragHandle, "Drag to reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}
