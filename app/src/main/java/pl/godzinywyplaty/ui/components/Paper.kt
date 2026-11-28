package pl.godzinywyplaty.ui.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.godzinywyplaty.ui.theme.LocalReduceMotion
import pl.godzinywyplaty.ui.theme.Paper

/** Visual weight of a [PaperButton]. */
enum class BtnKind { Primary, Ghost, Danger }

/** Hard ink slab behind a sticker; translation only, never blur. */
@Composable
private fun BoxScope.InkSlab(x: Dp, y: Dp = x, shape: Shape, rotation: Float = 0f) {
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer {
                rotationZ = rotation
                translationX = x.toPx()
                translationY = y.toPx()
            }
            .background(Paper.Ink, shape),
    )
}

/** 0..1 press progress, 90 ms, hard cut under reduce motion. */
@Composable
private fun pressProgress(interaction: MutableInteractionSource, enabled: Boolean): Float {
    val pressed by interaction.collectIsPressedAsState()
    val spec: AnimationSpec<Float> = if (LocalReduceMotion.current) snap() else tween(90, easing = FastOutSlowInEasing)
    return animateFloatAsState(if (pressed && enabled) 1f else 0f, spec, label = "press").value
}

/** Paper sticker card: 10 dp ink slab, 2 dp ink border, hand tilt, 2 dp press. */
@Composable
fun PaperCard(
    tilt: Float = -1.2f,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = pressProgress(interaction, onClick != null)
    val rotation = if (LocalReduceMotion.current || LocalDensity.current.fontScale > 1.2f) 0f else tilt
    val shape = RoundedCornerShape(Paper.radius)
    Box {
        InkSlab(Paper.shadow, shape = shape, rotation = rotation)
        Column(
            modifier
                .fillMaxWidth()
                .graphicsLayer {
                    rotationZ = rotation
                    translationX = (2 * press).dp.toPx()
                    translationY = (2 * press).dp.toPx()
                }
                .clip(shape)
                .background(Paper.Paper)
                .border(Paper.border, Paper.Ink, shape)
                .defaultMinSize(minHeight = 44.dp)
                .padding(16.dp)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ),
            content = content,
        )
    }
}

/** Paper button with a 5 dp ink slab that collapses to 3 dp on press. */
@Composable
fun PaperButton(
    text: String,
    onClick: () -> Unit,
    kind: BtnKind = BtnKind.Primary,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = pressProgress(interaction, enabled)
    val shape = RoundedCornerShape(Paper.radius)
    val fill = when {
        !enabled -> Paper.Sand
        kind == BtnKind.Primary -> Paper.TerraInk
        kind == BtnKind.Danger -> Paper.Danger
        else -> Paper.Paper
    }
    val textColor = when {
        !enabled -> Paper.Muted
        kind == BtnKind.Ghost -> Paper.Ink
        else -> Paper.Paper
    }
    Box {
        if (enabled) InkSlab(5.dp, shape = shape)
        Box(
            modifier
                .defaultMinSize(minHeight = 48.dp)
                .graphicsLayer {
                    translationX = (2 * press).dp.toPx()
                    translationY = (2 * press).dp.toPx()
                }
                .clip(shape)
                .background(fill)
                .border(Paper.border, if (enabled) Paper.Ink else Paper.Dim, shape)
                .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                color = textColor,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 44 dp paper square with a hard 3 dp shadow; optional click target. */
@Composable
fun IconSticker(
    symbol: String,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = pressProgress(interaction, onClick != null)
    val shape = RoundedCornerShape(Paper.radius)
    Box(modifier.padding(end = 3.dp, bottom = 3.dp)) {
        InkSlab(3.dp, shape = shape)
        Box(
            Modifier
                .size(44.dp)
                .graphicsLayer {
                    translationX = press.dp.toPx()
                    translationY = press.dp.toPx()
                }
                .clip(shape)
                .background(Paper.Paper)
                .border(Paper.border, Paper.Ink, shape)
                .then(
                    if (onClick != null) {
                        Modifier
                            .semantics { this.contentDescription = contentDescription ?: symbol }
                            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(symbol, color = Paper.Ink, fontSize = 20.sp)
        }
    }
}

/** 50 dp text field: cream fill, inset ink, 3 dp terra ring on focus. */
@Composable
fun PaperInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    suffix: String? = null,
    singleLine: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val spec: AnimationSpec<Float> = if (LocalReduceMotion.current) snap() else tween(180)
    val ring by animateFloatAsState(if (focused) 1f else 0f, spec, label = "focus")
    val shape = RoundedCornerShape(Paper.radius)
    Column(modifier) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = Paper.Muted,
            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (ring > 0f) {
                        val w = 3.dp.toPx()
                        drawRoundRect(
                            color = Paper.Terra.copy(alpha = ring),
                            topLeft = Offset(-w, -w),
                            size = Size(size.width + 2 * w, size.height + 2 * w),
                            cornerRadius = CornerRadius(Paper.radius.toPx() + w),
                            style = Stroke(w),
                        )
                    }
                }
                .clip(shape)
                .background(Paper.Cream)
                .drawBehind {
                    drawRoundRect(
                        color = Paper.Ink.copy(alpha = 0.08f),
                        topLeft = Offset(3.dp.toPx(), 3.dp.toPx()),
                        size = size,
                        cornerRadius = CornerRadius(Paper.radius.toPx()),
                    )
                }
                .border(Paper.border, Paper.Ink, shape)
                .heightIn(min = 50.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Paper.Ink),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            singleLine = singleLine,
            interactionSource = interaction,
            cursorBrush = SolidColor(Paper.TerraInk),
            decorationBox = { inner ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { inner() }
                    if (suffix != null) {
                        Text(suffix, style = MaterialTheme.typography.bodyMedium, color = Paper.Muted)
                    }
                }
            },
        )
    }
}

/** Small sand pill; [accent] renders it in terracotta. */
@Composable
fun Pill(text: String, accent: Boolean = false) {
    val shape = RoundedCornerShape(2.dp)
    Row(
        Modifier
            .clip(shape)
            .background(if (accent) Paper.TerraInk else Paper.Sand)
            .border(Paper.border, Paper.Ink, shape)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = if (accent) Paper.Paper else Paper.Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** Sand tray of equal-width tabs; selected option is ink-filled. */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Paper.radius)
    val interactions = remember(options.size) { List(options.size) { MutableInteractionSource() } }
    Box(modifier.padding(end = 4.dp, bottom = 4.dp)) {
        InkSlab(4.dp, shape = shape)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Paper.Sand)
                .border(Paper.border, Paper.Ink, shape)
                .padding(2.dp),
        ) {
            options.forEachIndexed { index, option ->
                val active = index == selected
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (active) Paper.Ink else Color.Transparent)
                        .selectable(
                            selected = active,
                            interactionSource = interactions[index],
                            indication = null,
                            role = Role.Tab,
                        ) { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = option,
                        color = if (active) Paper.Paper else Paper.Muted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 44 dp filter chip; sage-dark when selected. */
@Composable
fun PaperChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(2.dp)
    Box(Modifier.padding(end = 3.dp, bottom = 3.dp)) {
        InkSlab(if (selected) 2.dp else 3.dp, shape = shape)
        Row(
            Modifier
                .defaultMinSize(minHeight = 44.dp)
                .clip(shape)
                .background(if (selected) Paper.SageDark else Paper.Paper)
                .border(Paper.border, Paper.Ink, shape)
                .selectable(
                    selected = selected,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Checkbox,
                    onClick = onClick,
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                color = if (selected) Paper.Paper else Paper.Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

/** Centered emoji, title, muted line and optional ghost action. */
@Composable
fun EmptyState(
    emoji: String,
    title: String,
    line: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(emoji, color = Paper.Ink, fontSize = 34.sp)
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = Paper.Ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = line,
            style = MaterialTheme.typography.bodyMedium,
            color = Paper.Muted,
            textAlign = TextAlign.Center,
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            PaperButton(action, onAction, BtnKind.Ghost)
        }
    }
}
