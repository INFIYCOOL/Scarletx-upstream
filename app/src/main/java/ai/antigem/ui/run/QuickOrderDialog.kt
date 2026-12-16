package ai.antigem.ui.run

import ai.antigem.i18n.L
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import ai.antigem.data.ide.QuickDrag
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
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
    var drag by remember { mutableStateOf<QuickDrag?>(null) }
    var target by remember { mutableIntStateOf(-1) }
    var top by remember { mutableFloatStateOf(0f) }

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
    fun follow(active: QuickDrag) {
        target = active.destination(top, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset, order.lastIndex)
    }
    LaunchedEffect(drag) {
        val active = drag ?: return@LaunchedEffect
        state.scroll {
            var previous = withFrameNanos { it }
            while (drag === active) {
                val now = withFrameNanos { it }
                val seconds = ((now - previous) / 1_000_000_000f).coerceIn(0f, .05f)
                previous = now
                if (drag !== active) break
                val speed = active.velocity(top, state.layoutInfo.viewportEndOffset)
                if (speed != 0f && scrollBy(speed * seconds) != 0f) follow(active)
            }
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
                    OutlinedButton({ sort(false) }, Modifier.weight(1f), enabled = drag == null) { Text(t.sortAscending) }
                    OutlinedButton({ sort(true) }, Modifier.weight(1f), enabled = drag == null) { Text(t.sortDescending) }
                }
                // The handle owns its pointer before LazyColumn can consume a direction
                // change. An independent overlay stays under the finger while rows scroll.
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(state, rtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val x = if (rtl) size.width - down.position.x else down.position.x
                        if (x > 56.dp.toPx()) return@awaitEachGesture
                        val hit = state.layoutInfo.visibleItemsInfo.firstOrNull {
                            down.position.y >= it.offset && down.position.y < it.offset + it.size
                        } ?: return@awaitEachGesture
                        down.consume()
                        val active = QuickDrag(hit.index, hit.size, down.position.y - hit.offset)
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                change.consume()
                                if (!change.pressed) {
                                    if (drag === active) move(active.source, target)
                                    break
                                }
                                if (drag == null && kotlin.math.abs(change.position.y - down.position.y) < viewConfiguration.touchSlop) continue
                                top = active.top(change.position.y, size.height)
                                follow(active)
                                drag = active
                            }
                        } finally {
                            drag = null
                            target = -1
                        }
                    }
                }) {
                    val active = drag
                    LazyColumn(Modifier.fillMaxSize(), state = state, userScrollEnabled = active == null) {
                        items(order.size) { position ->
                            val entry = entries[order[position]]
                            if (active?.source == position) {
                                Spacer(Modifier.height(68.dp))
                            } else {
                                val row = if (active == null) Modifier else {
                                    val offset = animateFloatAsState(active.shift(position, target).toFloat(),
                                        animationSpec = tween(115), label = "row")
                                    Modifier.graphicsLayer { translationY = offset.value }
                                }
                                OrderEntry(label(entry), detail(entry), row, false,
                                    up = if (active == null && position > 0) ({ step(position, position - 1) }) else null,
                                    down = if (active == null && position < order.lastIndex) ({ step(position, position + 1) }) else null)
                            }
                        }
                    }
                    if (active != null) {
                        val held = entries[order[active.source]]
                        OrderEntry(label(held), detail(held), Modifier.offset { IntOffset(0, top.roundToInt()) },
                            true, null, null)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = close) { Text(L.common.cancel) }
                    Button(onClick = { save(order.map(entries::get)) }, enabled = drag == null) { Text(L.common.save) }
                }
            }
        }
    }
}

@Composable
private fun OrderEntry(
    title: String, extra: String, modifier: Modifier, active: Boolean, up: (() -> Unit)?, down: (() -> Unit)?
) {
    val t = L.quick
    Surface(modifier.fillMaxWidth().height(68.dp), shape = RoundedCornerShape(12.dp),
        shadowElevation = if (active) 6.dp else 0.dp,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(56.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.DragHandle, t.dragHandle, tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (extra.isNotEmpty()) Text(extra, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall)
            }
            IconButton(up ?: {}, enabled = up != null) { Icon(Icons.Default.KeyboardArrowUp, t.moveUp) }
            IconButton(down ?: {}, enabled = down != null) { Icon(Icons.Default.KeyboardArrowDown, t.moveDown) }
        }
    }
}
