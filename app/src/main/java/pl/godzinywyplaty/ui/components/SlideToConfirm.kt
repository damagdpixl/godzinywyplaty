package pl.godzinywyplaty.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pl.godzinywyplaty.R
import pl.godzinywyplaty.ui.theme.LocalReduceMotion
import pl.godzinywyplaty.ui.theme.Paper
import kotlin.math.roundToInt

/**
 * Old-iPhone style "slide to unlock" control: a paper track, an orange pill on the left that has to
 * be dragged to the right edge. A plain tap also fires it, so TalkBack and switch access still work.
 */
@Composable
fun SlideToConfirm(
    label: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalReduceMotion.current

    val thumb = 52.dp
    val thumbPx = with(density) { thumb.toPx() }
    val shape = RoundedCornerShape(Paper.radius)
    var trackPx by remember { mutableIntStateOf(0) }
    var x by remember { mutableFloatStateOf(0f) }
    val maxX = (trackPx - thumbPx).coerceAtLeast(0f)

    fun reset() {
        if (reduceMotion) {
            x = 0f
        } else {
            scope.launch {
                animate(x, 0f, animationSpec = tween(180, easing = FastOutSlowInEasing)) { value, _ -> x = value }
            }
        }
    }

    fun confirm() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!reduceMotion) x = maxX
        onConfirm()
        reset()
    }

    Box(modifier.fillMaxWidth().height(60.dp)) {
        // hard ink slab
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { translationX = 5.dp.toPx(); translationY = 5.dp.toPx() }
                .background(Paper.Ink, shape),
        )
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(Paper.Paper)
                .border(Paper.border, Paper.Ink, shape)
                .onSizeChanged { trackPx = it.width }
                .semantics {
                    role = Role.Button
                    contentDescription = label
                    onClick(label = label) { confirm(); true }
                }
                .pointerInput(enabled, maxX) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = { if (x >= maxX * 0.85f) confirm() else reset() },
                        onDragCancel = { reset() },
                    ) { change, drag ->
                        change.consume()
                        x = (x + drag).coerceIn(0f, maxX)
                    }
                },
        ) {
            val fraction = if (trackPx > 0) ((x + thumbPx) / trackPx.toFloat()).coerceIn(0f, 1f) else 0f
            if (fraction > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(60.dp)
                        .background(Paper.Sand),
                )
            }
            Text(
                text = label,
                modifier = Modifier.align(Alignment.Center).padding(start = 56.dp, end = 14.dp),
                color = Paper.Muted,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // thumb
            Box(
                Modifier
                    .offset { IntOffset(x.roundToInt(), 0) }
                    .size(thumb)
                    .background(if (enabled) Paper.TerraInk else Paper.Sand, shape)
                    .border(Paper.border, if (enabled) Paper.Ink else Paper.Dim, shape)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "»",
                    color = if (enabled) Paper.Paper else Paper.Muted,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}
