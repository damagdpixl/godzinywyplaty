package pl.godzinywyplaty.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.Money
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.ui.components.IconSticker
import pl.godzinywyplaty.ui.components.PaperCard
import pl.godzinywyplaty.ui.components.PaperInput
import pl.godzinywyplaty.ui.theme.LocalReduceMotion
import pl.godzinywyplaty.ui.theme.Paper
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

// Colour aliases: if ui.theme renames a token, this is the only file to touch.
// Getters, not vals: a val would freeze the palette at class-init and never follow a theme change.
internal val cream: Color get() = Paper.Cream
internal val paperBg: Color get() = Paper.Paper
internal val sand: Color get() = Paper.Sand
internal val ink: Color get() = Paper.Ink
internal val borderCol: Color get() = Paper.Border
internal val muted: Color get() = Paper.Muted
internal val terra: Color get() = Paper.Terra
internal val terraInk: Color get() = Paper.TerraInk
internal val sageDark: Color get() = Paper.SageDark
internal val dangerInk: Color get() = Paper.Danger

internal val HeroStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black, fontSize = 36.sp, letterSpacing = (-0.9).sp)
internal val TitleStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black, fontSize = 33.sp, letterSpacing = (-0.8).sp)
internal val CardTitleStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black, fontSize = 17.sp, letterSpacing = (-0.3).sp)
internal val BodyStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 17.sp, lineHeight = 26.sp)
internal val MetaStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, lineHeight = 19.sp)
internal val EyebrowStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.3.sp)

internal val CellShape = RoundedCornerShape(3.dp)
internal val SheetShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
internal val DateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

// ---------- formatting ----------

internal fun formatTime(minOfDay: Int): String = "%02d:%02d".format(minOfDay / 60, minOfDay % 60)

private val timeRx = Regex("^(\\d{1,2}):(\\d{2})$")

internal fun parseTime(raw: String): Int? {
    val t = raw.trim()
    val m = timeRx.matchEntire(t)
    if (m != null) {
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return h * 60 + min
    }
    // number keyboards have no colon: accept 600 / 2200 as HHMM
    if (t.length in 3..4 && t.all { it.isDigit() }) {
        val h = t.dropLast(2).toIntOrNull() ?: return null
        val min = t.takeLast(2).toIntOrNull() ?: return null
        if (h in 0..23 && min in 0..59) return h * 60 + min
    }
    return null
}

internal fun hoursLabel(minutes: Int): String =
    Money.hours(BigDecimal(minutes).divide(BigDecimal(60), 2, RoundingMode.HALF_UP).toPlainString())

internal fun sumHours(a: String, b: String): String =
    Money.hours((a.toBigDecimalOrNull() ?: BigDecimal.ZERO).add(b.toBigDecimalOrNull() ?: BigDecimal.ZERO).toPlainString())

/** Minutes from start to end, crossing midnight included. */
internal fun shiftMinutes(s: Shift): Int =
    if (s.endMin > s.startMin) s.endMin - s.startMin else 1440 - s.startMin + s.endMin

/** Night minutes using the default 22:00–06:00 window.
 *  shortcut: MonthScreen/Calendar get no Settings, so a custom night window is ignored here;
 *  upgrade when those screens receive Settings. */
internal fun nightMinutes(s: Shift): Int {
    val start = s.startMin
    val end = if (s.endMin > s.startMin) s.endMin else s.endMin + 1440
    var sum = 0
    for (day in -1..1) {
        val from = day * 1440 + 22 * 60
        val to = day * 1440 + 30 * 60
        sum += (minOf(end, to) - maxOf(start, from)).coerceAtLeast(0)
    }
    return sum
}

/** 180 ms enter: alpha 0→1 + 8 dp rise; hard cut when reduce motion is on. */
@Composable
internal fun Modifier.enter(): Modifier {
    if (LocalReduceMotion.current) return this
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "screen-enter",
    )
    return graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * 8.dp.toPx()
    }
}

// ---------- building blocks ----------

@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = EyebrowStyle, color = muted, modifier = modifier)
}

@Composable
internal fun Rule() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.14f)))
}

@Composable
internal fun SectionCard(
    eyebrow: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    PaperCard(modifier = modifier.fillMaxWidth(), onClick = onClick) {
        if (eyebrow != null) {
            Eyebrow(eyebrow)
            Spacer(Modifier.height(10.dp))
        }
        content()
    }
}

@Composable
internal fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Eyebrow(label)
        Spacer(Modifier.height(4.dp))
        Text(value, style = CardTitleStyle.copy(fontSize = 22.sp), color = ink)
    }
}

@Composable
internal fun MoneyRow(label: String, value: String, strong: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = if (strong) CardTitleStyle else BodyStyle.copy(fontSize = 15.sp),
            color = if (strong) ink else muted,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = if (strong) CardTitleStyle.copy(fontSize = 18.sp) else MetaStyle.copy(fontWeight = FontWeight.Bold),
            color = ink,
        )
    }
}

internal fun Modifier.dashedBorder(color: Color, width: Dp = 2.dp, radius: Dp = 3.dp): Modifier = drawBehind {
    drawRoundRect(
        color = color,
        style = Stroke(
            width = width.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())),
        ),
        cornerRadius = CornerRadius(radius.toPx(), radius.toPx()),
    )
}

/** Tappable read-only field: same slab as PaperInput, opens a picker instead of a keyboard. */
@Composable
internal fun TapField(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Eyebrow(label)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .background(cream, CellShape)
                .border(2.dp, borderCol, CellShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                )
                .padding(horizontal = 12.dp, vertical = 14.dp),
        ) {
            Text(value, style = BodyStyle, color = ink)
        }
    }
}

// ---------- validated inputs (commit on every valid change) ----------

/**
 * Field text when `initial` changes from outside (sync-pulled settings). Keeps the user's own
 * typing when its canonical value is already `initial` (e.g. "31,5" → "31.50"); otherwise shows
 * the new value. Pure so the sync rule is JVM-testable.
 */
internal fun syncedFieldText(
    initial: String,
    lastSynced: String,
    text: String,
    canonical: (String) -> String?,
): String = when {
    initial == lastSynced -> text
    canonical(text) == initial -> text
    else -> initial
}

@Composable
private fun ValidatedInput(
    label: String,
    initial: String,
    suffix: String?,
    keyboard: KeyboardType,
    errorText: String,
    parse: (String) -> Boolean,
    canonical: (String) -> String?,
    commit: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var bad by rememberSaveable { mutableStateOf(false) }
    var lastSynced by rememberSaveable { mutableStateOf(initial) }
    LaunchedEffect(initial) {
        val next = syncedFieldText(initial, lastSynced, text, canonical)
        if (next != text) {
            text = next
            bad = false
        }
        lastSynced = initial
    }
    PaperInput(
        value = text,
        onValueChange = { v ->
            text = v
            if (parse(v)) {
                bad = false
                commit(v)
            } else {
                bad = true
            }
        },
        label = label,
        keyboard = keyboard,
        suffix = suffix,
    )
    if (bad) Text(errorText, style = MetaStyle, color = dangerInk)
}

@Composable
internal fun MoneyField(label: String, initial: String, suffix: String? = null, scale: Int = 2, onCommit: (String) -> Unit) {
    ValidatedInput(
        label = label,
        initial = initial,
        suffix = suffix,
        keyboard = KeyboardType.Decimal,
        errorText = stringResource(R.string.set_err_amount),
        parse = { Money.parseInput(it, scale) != null },
        canonical = { Money.parseInput(it, scale) },
        commit = { v -> Money.parseInput(v, scale)?.let(onCommit) },
    )
}

@Composable
internal fun PercentField(label: String, initial: String, onCommit: (String) -> Unit) {
    ValidatedInput(
        label = label,
        initial = initial,
        suffix = stringResource(R.string.set_suffix_percent),
        keyboard = KeyboardType.Decimal,
        errorText = stringResource(R.string.set_err_percent),
        parse = { v -> Money.parseInput(v, 2)?.toBigDecimal()?.let { it <= BigDecimal(100) } == true },
        canonical = { v -> Money.parseInput(v, 2)?.takeIf { BigDecimal(it) <= BigDecimal(100) } },
        commit = { v -> Money.parseInput(v, 2)?.let(onCommit) },
    )
}

@Composable
internal fun MinutesField(label: String, initial: String, onCommit: (Int) -> Unit) {
    ValidatedInput(
        label = label,
        initial = initial,
        suffix = stringResource(R.string.set_min_suffix),
        keyboard = KeyboardType.Number,
        errorText = stringResource(R.string.set_err_minutes),
        parse = { v -> v.trim().toIntOrNull()?.let { it in 0..480 } == true },
        canonical = { v -> v.trim().toIntOrNull()?.takeIf { it in 0..480 }?.toString() },
        commit = { v -> v.trim().toIntOrNull()?.let(onCommit) },
    )
}

@Composable
internal fun TimeField(label: String, initialMin: Int, onCommit: (Int) -> Unit) {
    ValidatedInput(
        label = label,
        initial = formatTime(initialMin),
        suffix = null,
        keyboard = KeyboardType.Number,
        errorText = stringResource(R.string.set_err_time),
        parse = { parseTime(it) != null },
        canonical = { v -> parseTime(v)?.let { formatTime(it) } },
        commit = { v -> parseTime(v)?.let(onCommit) },
    )
}

// ---------- picker sheet ----------

@Composable
internal fun PickerSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(ink.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .background(paperBg, SheetShape)
                    .border(2.dp, borderCol, SheetShape)
                    .navigationBarsPadding()
                    .padding(20.dp),
            ) {
                Text(title, style = CardTitleStyle, color = ink)
                Spacer(Modifier.height(14.dp))
                content()
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

// ---------- month grid ----------

internal data class DayInfo(val hours: String? = null, val planned: Boolean = false)

@Composable
internal fun MonthGrid(
    month: YearMonth,
    selected: LocalDate?,
    today: LocalDate,
    onMonthChange: (YearMonth) -> Unit,
    info: (LocalDate) -> DayInfo,
    onDay: (LocalDate) -> Unit,
    rangeStart: LocalDate? = null,
    rangeEnd: LocalDate? = null,
    onRangeStart: ((LocalDate) -> Unit)? = null,
    onRangeExtend: ((LocalDate) -> Unit)? = null,
    onRangeDone: (() -> Unit)? = null,
) {
    val weekdays = stringArrayResource(R.array.cal_weekdays)
    val names = stringArrayResource(R.array.month_nominative)
    val title = stringResource(
        R.string.month_title,
        names[month.monthValue - 1].replaceFirstChar { it.titlecase() },
        month.year,
    )
    val lead = month.atDay(1).dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    val rows = (lead + days + 6) / 7

    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconSticker("‹", { onMonthChange(month.minusMonths(1)) }, stringResource(R.string.cal_prev))
            Text(title, style = CardTitleStyle, color = ink, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            IconSticker("›", { onMonthChange(month.plusMonths(1)) }, stringResource(R.string.cal_next))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            weekdays.forEach { w ->
                Text(
                    text = w,
                    style = MetaStyle.copy(fontSize = 11.sp),
                    color = muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .pointerInput(month, onRangeStart) {
                    if (onRangeStart == null) return@pointerInput
                    val gap = 4.dp.toPx()
                    val rowH = 50.dp.toPx()
                    fun dateAt(pos: Offset): LocalDate? {
                        val colW = (size.width - 6 * gap) / 7f
                        if (colW <= 0f) return null
                        val c = (pos.x / (colW + gap)).toInt()
                        val r = (pos.y / rowH).toInt()
                        if (c !in 0..6 || r !in 0 until rows) return null
                        val dayNumber = r * 7 + c - lead + 1
                        return if (dayNumber in 1..days) month.atDay(dayNumber) else null
                    }
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset -> dateAt(offset)?.let(onRangeStart) },
                        onDrag = { change, _ -> dateAt(change.position)?.let { onRangeExtend?.invoke(it) } },
                        onDragEnd = { onRangeDone?.invoke() },
                        onDragCancel = { onRangeDone?.invoke() },
                    )
                },
        ) {
            Column {
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (c in 0 until 7) {
                            val dayNumber = r * 7 + c - lead + 1
                            Box(Modifier.weight(1f)) {
                                if (dayNumber in 1..days) {
                                    val date = month.atDay(dayNumber)
                                    val inRange = rangeStart != null && rangeEnd != null &&
                                        date >= minOf(rangeStart, rangeEnd) && date <= maxOf(rangeStart, rangeEnd)
                                    DayCell(date, today, selected, info(date), onDay, inRange)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, today: LocalDate, selected: LocalDate?, info: DayInfo, onClick: (LocalDate) -> Unit, inRange: Boolean = false) {
    val fill = when {
        inRange -> terra.copy(alpha = 0.20f)
        info.planned -> Color.Transparent
        info.hours != null || date == selected -> sand
        else -> paperBg
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .then(if (date == today) Modifier.border(2.dp, terra, CellShape) else Modifier)
            .padding(if (date == today) 2.dp else 0.dp)
            .background(fill, CellShape)
            .then(if (info.planned) Modifier.dashedBorder(ink) else Modifier.border(2.dp, borderCol, CellShape))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClick(date) },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = date.dayOfMonth.toString(),
                style = MetaStyle.copy(
                    fontSize = 13.sp,
                    fontWeight = if (date == selected) FontWeight.Black else FontWeight.Medium,
                ),
                color = if (date == selected) terraInk else ink,
                maxLines = 1,
            )
            if (info.hours != null) {
                Text(info.hours, fontSize = 9.sp, color = muted, maxLines = 1)
            }
        }
    }
}
