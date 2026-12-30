package pl.godzinywyplaty.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.godzinywyplaty.ui.theme.LocalReduceMotion
import pl.godzinywyplaty.ui.theme.Paper
import kotlin.math.roundToInt

/**
 * A day row that reveals a terracotta "add" action when swiped right (V5). Past 45 % of the width
 * on release it fires [onAdd]; otherwise a spring pulls it back. A plain tap also fires it, so
 * TalkBack and switch access keep working.
 */
@Composable
fun SwipeToAddRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val reduce = LocalReduceMotion.current
    val shape = RoundedCornerShape(Paper.radius)
    var width by remember { mutableIntStateOf(0) }
    var x by remember { mutableFloatStateOf(0f) }
    val threshold = width * 0.45f

    fun springBack() {
        if (reduce) {
            x = 0f
            return
        }
        scope.launch {
            animate(x, 0f, animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)) { v, _ -> x = v }
        }
    }

    fun commit() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            if (!reduce) animate(x, width.toFloat(), animationSpec = tween(120)) { v, _ -> x = v } else x = width.toFloat()
            onAdd()
            delay(180)
            x = 0f
        }
    }

    Box(modifier.fillMaxWidth().height(76.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { translationX = 5.dp.toPx(); translationY = 5.dp.toPx() }
                .background(Paper.Shadow, shape),
        )
        // action layer behind the row
        Row(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(Paper.TerraInk)
                .border(Paper.border, Paper.Border, shape)
                .padding(start = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("+", color = Paper.Paper, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Box(Modifier.width(8.dp))
            Text(actionLabel, color = Paper.Paper, fontSize = 15.sp, fontWeight = FontWeight.Black)
        }
        // the paper face that moves
        Row(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(x.roundToInt(), 0) }
                .clip(shape)
                .background(Paper.Paper)
                .border(Paper.border, Paper.Border, shape)
                .onSizeChanged { width = it.width }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                ) { commit() }
                .pointerInput(enabled, threshold) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = { if (threshold > 0 && x >= threshold) commit() else springBack() },
                        onDragCancel = { springBack() },
                    ) { change, drag ->
                        change.consume()
                        x = (x + drag).coerceIn(0f, width.toFloat())
                    }
                }
                .semantics {
                    contentDescription = "$title. $subtitle. $actionLabel"
                }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Paper.Ink, fontSize = 16.sp, fontWeight = FontWeight.Black)
                Text(subtitle, color = Paper.Muted, fontSize = 12.5.sp)
            }
            Text("»", color = Paper.TerraInk, fontSize = 24.sp, fontWeight = FontWeight.Black)
        }
    }
}
