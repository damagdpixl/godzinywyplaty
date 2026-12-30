package pl.godzinywyplaty.ui.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.ui.theme.LocalReduceMotion
import pl.godzinywyplaty.ui.theme.Paper

/** Visual weight of a [PaperButton]. */
enum class BtnKind { Primary, Ghost, Danger }

/** Height class of a [PaperButton]. */
enum class BtnSize { Normal, Small, Icon }

/** Overshoot of the reference: cubic-bezier(.34, 1.56, .64, 1). */
private val Overshoot = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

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
            .background(Paper.Shadow, shape),
    )
}

/** 0..1 press progress, 90 ms, hard cut under reduce motion. */
@Composable
private fun pressProgress(interaction: MutableInteractionSource, enabled: Boolean): Float {
    val pressed by interaction.collectIsPressedAsState()
    val spec: AnimationSpec<Float> = if (LocalReduceMotion.current) snap() else tween(90, easing = FastOutSlowInEasing)
    return animateFloatAsState(if (pressed && enabled) 1f else 0f, spec, label = "press").value
}

/** Paper card: 10 dp ink slab, 2 dp ink border, straight edges, 2 dp press. */
@Composable
fun PaperCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = pressProgress(interaction, onClick != null)
    val rotation = 0f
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
                .border(Paper.border, Paper.Border, shape)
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

/** Square ink chassis with a plate that slides 2 dp over it on press. */
@Composable
fun PaperButton(
    text: String,
    onClick: () -> Unit,
    kind: BtnKind = BtnKind.Primary,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    size: BtnSize = BtnSize.Normal,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = pressProgress(interaction, enabled)
    val chassis = if (enabled) Paper.Ink else Paper.Dim
    val plate = when {
        !enabled -> Paper.Sand
        kind == BtnKind.Primary -> Paper.TerraInk
        kind == BtnKind.Danger -> Paper.Danger
        else -> Paper.Paper
    }
    val textColor = when {
        !enabled -> Paper.Muted
        kind == BtnKind.Ghost -> Paper.Ink
        else -> Paper.OnAccent
    }
    val small = size == BtnSize.Small
    val icon = size == BtnSize.Icon
    val chassisHeight = if (small) 42.dp else 48.dp
    val textInset = if (small) 14.dp else 20.dp
    Box(Modifier.padding(end = 4.dp, bottom = 4.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    translationX = 4.dp.toPx()
                    translationY = 4.dp.toPx()
                }
                .background(Paper.Shadow, RectangleShape),
        )
        Box(
            modifier
                .then(if (icon) Modifier.size(48.dp) else Modifier.defaultMinSize(minHeight = chassisHeight))
                .clipToBounds()
                .background(chassis, RectangleShape)
                .drawBehind {
                    val inset = 2.dp.toPx()
                    val shift = 2.dp.toPx() * press
                    drawRect(
                        color = plate,
                        topLeft = Offset(inset + shift, inset + shift),
                        size = Size(this.size.width - 2 * inset, this.size.height - 2 * inset),
                    )
                }
                .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 4.dp + if (icon) 0.dp else textInset),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                color = textColor,
                fontSize = if (icon) 20.sp else 15.5.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.SansSerif,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer {
                    translationX = (2 * press).dp.toPx()
                    translationY = (2 * press).dp.toPx()
                },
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
                .border(Paper.border, Paper.Border, shape)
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
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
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
                .border(Paper.border, Paper.Border, shape)
                .heightIn(min = 50.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = Paper.Ink,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Black,
                fontSize = 17.sp,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            singleLine = singleLine,
            visualTransformation = visualTransformation,
            interactionSource = interaction,
            cursorBrush = SolidColor(Paper.Ink),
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
                    if (trailing != null) {
                        Spacer(Modifier.width(4.dp))
                        trailing()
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
            .border(Paper.border, Paper.Border, shape)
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

/** Sand tray with a terracotta island that slides x+width in 220 ms. */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (options.isEmpty()) return
    val shape = RoundedCornerShape(2.dp)
    val inset = 2.dp
    val height = if (compact) 36.dp else 44.dp
    val interactions = remember(options.size) { List(options.size) { MutableInteractionSource() } }
    val spec: AnimationSpec<Dp> = if (LocalReduceMotion.current) snap() else tween(220, easing = Overshoot)
    BoxWithConstraints(modifier.padding(end = 4.dp, bottom = 4.dp)) {
        val index = selected.coerceIn(0, options.lastIndex)
        val slot = (maxWidth - inset * 2) / options.size
        val islandX by animateDpAsState(inset + slot * index, spec, label = "islandX")
        val islandW by animateDpAsState(slot, spec, label = "islandW")
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    translationX = 4.dp.toPx()
                    translationY = 4.dp.toPx()
                }
                .background(Paper.Shadow, shape),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .clip(shape)
                .background(Paper.Sand)
                .border(Paper.border, Paper.Border, shape),
        ) {
            Box(
                Modifier
                    .offset(islandX, inset)
                    .width(islandW)
                    .height(height - inset * 2)
                    .background(Paper.TerraInk, shape),
            )
            Row(Modifier.fillMaxSize()) {
                options.forEachIndexed { i, option ->
                    val active = i == index
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .selectable(
                                selected = active,
                                interactionSource = interactions[i],
                                indication = null,
                                role = Role.Tab,
                            ) { onSelect(i) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = option,
                            color = if (active) Paper.OnAccent else Paper.Ink,
                            fontSize = if (compact) 13.sp else 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 56×32 pixel switch in a 48 dp touch target; the knob travels 24 dp. */
@Composable
fun PaperSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(2.dp)
    val spec: AnimationSpec<Dp> = if (LocalReduceMotion.current) snap() else tween(180, easing = Overshoot)
    val travel by animateDpAsState(if (checked) 24.dp else 0.dp, spec, label = "knob")
    val stateText = stringResource(if (checked) R.string.set_switch_on else R.string.set_switch_off)
    Box(
        modifier
            .size(width = 56.dp, height = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .semantics { stateDescription = stateText }
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 56.dp, height = 32.dp)
                .clip(shape)
                .background(if (checked) Paper.TerraInk else Paper.Sand)
                .border(Paper.border, Paper.Border, shape),
        ) {
            Box(Modifier.offset(x = 4.dp + travel, y = 3.dp).size(24.dp)) {
                Box(
                    Modifier
                        .matchParentSize()
                        .offset(x = 2.dp, y = 2.dp)
                        .background(Paper.Shadow, shape),
                )
                Box(
                    Modifier
                        .size(24.dp)
                        .background(Paper.Paper, shape)
                        .border(Paper.border, Paper.Border, shape),
                )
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
                .border(Paper.border, Paper.Border, shape)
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
