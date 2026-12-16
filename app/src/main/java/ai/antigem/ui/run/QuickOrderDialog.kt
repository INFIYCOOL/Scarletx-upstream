package ai.antigem.ui.run

import ai.antigem.i18n.L
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import java.text.Collator
import kotlinx.coroutines.launch

/** Indices keep equal labels distinct. The library stays untouched until Save. */
@Composable
internal fun <T> QuickOrderDialog(
    title: String, entries: List<T>, label: (T) -> String, detail: (T) -> String,
    close: () -> Unit, save: (List<T>) -> Unit
) {
    val t = L.quick
    val order = remember(entries) { entries.indices.toList().toMutableStateList() }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var dragging by remember { mutableIntStateOf(-1) }
    var center by remember { mutableFloatStateOf(0f) }

    fun move(from: Int, to: Int) {
        if (to == from || from !in order.indices || to !in order.indices) return
        order.add(to, order.removeAt(from))
    }
    fun step(from: Int, to: Int) {
        move(from, to)
        val info = state.layoutInfo
        if (info.visibleItemsInfo.none { it.index == to && it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset }) {
            scope.launch { state.scrollToItem(to) }
        }
    }
    fun sort(descending: Boolean) {
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        val byName = Comparator<Int> { a, b -> collator.compare(label(entries[a]), label(entries[b])) }
        val sorted = order.sortedWith(if (descending) byName.reversed() else byName)
        order.clear()
        order.addAll(sorted)
        scope.launch { state.scrollToItem(0) }
    }
    fun follow() {
        val info = state.layoutInfo
        val target = info.visibleItemsInfo.minByOrNull { kotlin.math.abs(center - it.offset - it.size / 2f) } ?: return
        if (dragging >= 0 && target.index != dragging) {
            move(dragging, target.index)
            dragging = target.index
        }
    }
    LaunchedEffect(dragging >= 0) {
        while (dragging >= 0) {
            withFrameNanos { }
            val info = state.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull()?.size ?: break
            val edge = minOf(row * .7f, info.viewportEndOffset / 3f)
            val delta = when {
                center < edge -> -row / 12f
                center > info.viewportEndOffset - edge -> row / 12f
                else -> 0f
            }
            if (delta != 0f && state.scrollBy(delta) != 0f) follow()
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 680.dp).fillMaxWidth(.96f).fillMaxHeight(.93f),
            shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Text("${t.sortList} · $title", style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Note(t.sortHint)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ sort(false) }, Modifier.weight(1f), enabled = dragging < 0) { Text(t.sortAscending) }
                    OutlinedButton({ sort(true) }, Modifier.weight(1f), enabled = dragging < 0) { Text(t.sortDescending) }
                }
                // The gesture belongs to the viewport. It survives the original row scrolling off screen.
                LazyColumn(Modifier.weight(1f).fillMaxWidth().pointerInput(state, rtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val x = if (rtl) size.width - down.position.x else down.position.x
                        if (x > 56.dp.toPx()) return@awaitEachGesture
                        val hit = state.layoutInfo.visibleItemsInfo.firstOrNull {
                            down.position.y >= it.offset && down.position.y < it.offset + it.size
                        } ?: return@awaitEachGesture
                        down.consume()
                        center = hit.offset + hit.size / 2f
                        dragging = hit.index
                        try {
                            var last = down.position.y
                            verticalDrag(down.id) { change ->
                                center = (center + change.position.y - last).coerceIn(0f, size.height.toFloat())
                                last = change.position.y
                                change.consume()
                                follow()
                            }
                        } finally {
                            dragging = -1
                        }
                    }
                }, state = state) {
                    items(order.size) { position ->
                        val entry = entries[order[position]]
                        val active = position == dragging
                        Surface(Modifier.fillMaxWidth().height(68.dp).zIndex(if (active) 1f else 0f)
                            .graphicsLayer {
                                val row = if (active) state.layoutInfo.visibleItemsInfo.find { it.index == position } else null
                                translationY = if (row == null) 0f else center - row.offset - row.size / 2f
                            }, shape = RoundedCornerShape(12.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(56.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.DragHandle, t.dragHandle, tint = MaterialTheme.colorScheme.primary)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(label(entry), style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val extra = detail(entry)
                                    if (extra.isNotEmpty()) Text(extra, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton({ step(position, position - 1) }, enabled = position > 0 && dragging < 0) {
                                    Icon(Icons.Default.KeyboardArrowUp, t.moveUp)
                                }
                                IconButton({ step(position, position + 1) }, enabled = position < order.lastIndex && dragging < 0) {
                                    Icon(Icons.Default.KeyboardArrowDown, t.moveDown)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = close) { Text(L.common.cancel) }
                    Button(onClick = { save(order.map(entries::get)) }, enabled = dragging < 0) { Text(L.common.save) }
                }
            }
        }
    }
}
