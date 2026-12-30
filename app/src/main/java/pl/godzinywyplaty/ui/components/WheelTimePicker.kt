package pl.godzinywyplaty.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.ui.theme.LocalReduceMotion
import pl.godzinywyplaty.ui.theme.Paper
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first

private val RowHeight = 46.dp

/**
 * Exactly three rows tall: with one row of content padding this is the geometry that centres the
 * row chosen by `initialFirstVisibleItemIndex` / `scrollToItem` without any pixel correction.
 */
private val DrumHeight = RowHeight * 3

private fun twoDigits(n: Int) = "%02d".format(Locale.ROOT, n)

private fun clock(minutes: Int) = "%02d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60)

/** Index of the row nearest the drum centre; [fallback] answers the pre-layout composition. */
private fun centredIndex(state: LazyListState, fallback: Int): Int {
    val info = state.layoutInfo
    if (info.visibleItemsInfo.isEmpty()) return fallback
    val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - centre) }?.index
        ?: fallback
}

/**
 * Two-drum paper time picker over minutes of day [value]. Emits a clamped value once both drums
 * settle, never while dragging. 00:00 and 23:59 are hard ends, no wrap-around.
 *
 * Place it outside a vertical scroller: a drag that runs off the end of a drum otherwise scrolls
 * the page underneath.
 */
@Composable
fun WheelTimePicker(
    value: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
) {
    val safe = value.coerceIn(0, 24 * 60 - 1)
    val hourState = rememberLazyListState(initialFirstVisibleItemIndex = safe / 60)
    val minuteState = rememberLazyListState(initialFirstVisibleItemIndex = safe % 60)
    val hour by remember { derivedStateOf { centredIndex(hourState, safe / 60) } }
    val minute by remember { derivedStateOf { centredIndex(minuteState, safe % 60) } }
    val shown = hour * 60 + minute

    val onChangeNow by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(safe)
    val reduceMotion by rememberUpdatedState(LocalReduceMotion.current)
    val haptic = LocalHapticFeedback.current

    // One emission per settle, and only when the drums disagree with the caller.
    LaunchedEffect(hourState, minuteState) {
        snapshotFlow { hourState.isScrollInProgress || minuteState.isScrollInProgress }
            .collect { scrolling ->
                if (scrolling) return@collect
                // Before the first measure both drums report index 0; do not emit that.
                if (hourState.layoutInfo.totalItemsCount == 0) return@collect
                val settled = centredIndex(hourState, 0) * 60 + centredIndex(minuteState, 0)
                if (settled != current) {
                    if (!reduceMotion) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onChangeNow(settled)
                }
            }
    }

    // External writes (presets, TalkBack actions) move the drums, after the first layout.
    LaunchedEffect(safe) {
        snapshotFlow { hourState.layoutInfo.totalItemsCount }.first { it > 0 }
        val h = safe / 60
        val m = safe % 60
        if (centredIndex(hourState, h) != h) hourState.scrollToItem(h)
        if (centredIndex(minuteState, m) != m) minuteState.scrollToItem(m)
    }

    fun bump(deltaMinutes: Int) {
        val next = (shown + deltaMinutes).coerceIn(0, 24 * 60 - 1)
        if (next != shown) onChange(next)
    }

    Column(modifier) {
        if (label != null) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = Paper.Muted,
                modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
            )
        }
        Box {
            Box(
                Modifier
                    .matchParentSize()
                    .offset(5.dp, 5.dp)
                    .background(Paper.Shadow, RoundedCornerShape(Paper.radius)),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 190.dp)
                    .clip(RoundedCornerShape(Paper.radius))
                    .background(Paper.Paper)
                    .border(Paper.border, Paper.Border, RoundedCornerShape(Paper.radius))
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = clock(shown),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Black,
                    ),
                    color = Paper.Ink,
                )
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth().height(DrumHeight)) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .height(RowHeight)
                            .background(Paper.Terra.copy(alpha = 0.10f), RoundedCornerShape(2.dp))
                            .border(Paper.border, Paper.Border, RoundedCornerShape(2.dp)),
                    )
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Wheel(
                            state = hourState,
                            count = 24,
                            name = stringResource(R.string.time_hours),
                            selected = hour,
                            enabled = enabled,
                            onStep = { bump(it * 60) },
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = ":",
                            color = Paper.Muted,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                        Wheel(
                            state = minuteState,
                            count = 60,
                            name = stringResource(R.string.time_minutes),
                            selected = minute,
                            enabled = enabled,
                            onStep = { bump(it) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Wheel(
    state: LazyListState,
    count: Int,
    name: String,
    selected: Int,
    enabled: Boolean,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.clearAndSetSemantics {
            contentDescription = "$name ${twoDigits(selected)}"
            if (enabled) {
                customActions = listOf(
                    CustomAccessibilityAction("$name +1") {
                        onStep(1)
                        true
                    },
                    CustomAccessibilityAction("$name -1") {
                        onStep(-1)
                        true
                    },
                )
            }
        },
    ) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = RowHeight),
            flingBehavior = rememberSnapFlingBehavior(state),
            userScrollEnabled = enabled,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(count) { index ->
                Box(
                    Modifier.fillMaxWidth().height(RowHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = twoDigits(index),
                        color = if (index == selected) Paper.Ink else Paper.Dim,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
