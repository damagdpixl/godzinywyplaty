package pl.godzinywyplaty.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.PlanRequest
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.core.buildShifts
import pl.godzinywyplaty.core.resolvePlan
import pl.godzinywyplaty.core.supersededPlanned
import pl.godzinywyplaty.ui.components.IconSticker
import pl.godzinywyplaty.ui.components.PaperButton
import pl.godzinywyplaty.ui.components.PaperChip
import pl.godzinywyplaty.ui.components.PaperSwitch
import pl.godzinywyplaty.ui.components.WheelTimePicker
import pl.godzinywyplaty.ui.components.Pill
import androidx.compose.foundation.layout.Box
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun CalendarScreen(
    month: YearMonth,
    shifts: List<Shift>,
    today: LocalDate,
    onMonthChange: (YearMonth) -> Unit,
    onDayClick: (LocalDate) -> Unit,
    onPlan: (List<Shift>) -> Unit,
    onDeleteShift: (String) -> Unit,
    onEditShift: (Shift) -> Unit,
    onBack: () -> Unit,
) {
    var selectedStr by rememberSaveable(month.toString()) { mutableStateOf<String?>(null) }
    var rangeFrom by rememberSaveable { mutableStateOf<String?>(null) }
    var rangeTo by rememberSaveable { mutableStateOf<String?>(null) }
    var planOpen by rememberSaveable { mutableStateOf(false) }
    val selected = selectedStr?.let { LocalDate.parse(it) }
    val byDay = remember(shifts) { shifts.groupBy { it.date } }

    Column(
        Modifier
            .fillMaxSize()
            .enter()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconSticker("←", onBack, stringResource(R.string.common_back))
            Spacer(Modifier.width(12.dp))
            Column {
                Eyebrow(stringResource(R.string.cal_eyebrow))
                Text(stringResource(R.string.cal_title), style = TitleStyle, color = ink)
            }
        }

        SectionCard() {
            MonthGrid(
                month = month,
                selected = selected,
                today = today,
                onMonthChange = onMonthChange,
                info = { date ->
                    val dayShifts = byDay[date].orEmpty()
                    val worked = dayShifts.filter { !it.planned }
                    DayInfo(
                        hours = if (worked.isEmpty()) null else hoursLabel(worked.sumOf { shiftMinutes(it) }),
                        planned = worked.isEmpty() && dayShifts.isNotEmpty(),
                    )
                },
                onDay = { selectedStr = it.toString() },
                rangeStart = rangeFrom?.let { LocalDate.parse(it) },
                rangeEnd = rangeTo?.let { LocalDate.parse(it) },
                onRangeStart = {
                    rangeFrom = it.toString()
                    rangeTo = it.toString()
                },
                onRangeExtend = { if (rangeFrom != null) rangeTo = it.toString() },
                onRangeDone = {
                    val a = rangeFrom?.let { LocalDate.parse(it) }
                    val b = rangeTo?.let { LocalDate.parse(it) }
                    if (a != null && b != null) planOpen = true
                },
            )
        }

        if (selected == null) {
            SectionCard() {
                Text(stringResource(R.string.cal_select_hint), style = BodyStyle, color = muted)
            }
        } else {
            val dayShifts = byDay[selected].orEmpty()
            SectionCard(eyebrow = selected.format(DateFmt)) {
                Text(
                    pluralStringResource(R.plurals.shifts_count, dayShifts.size, dayShifts.size),
                    style = MetaStyle,
                    color = muted,
                )
                if (dayShifts.isEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.cal_no_shifts), style = CardTitleStyle, color = ink)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.cal_no_shifts_line), style = MetaStyle, color = muted)
                } else {
                    dayShifts.forEachIndexed { index, shift ->
                        if (index > 0) Rule()
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { onEditShift(shift) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(
                                    R.string.time_range,
                                    formatTime(shift.startMin),
                                    formatTime(shift.endMin),
                                ),
                                style = CardTitleStyle,
                                color = ink,
                                modifier = Modifier.weight(1f),
                            )
                            if (shift.planned) Pill(stringResource(R.string.badge_planned))
                            Spacer(Modifier.width(8.dp))
                            Text(hoursLabel(shiftMinutes(shift)), style = MetaStyle, color = muted)
                        }
                        val night = nightMinutes(shift)
                        if (night > 0) {
                            Text(
                                stringResource(R.string.meta_night, hoursLabel(night)),
                                style = MetaStyle,
                                color = muted,
                            )
                        }
                        if (shift.note.isNotBlank()) {
                            Text(shift.note, style = MetaStyle, color = muted, maxLines = 2)
                        }
                    }
                }
            }
            PaperButton(
                text = stringResource(R.string.cal_add),
                onClick = { onDayClick(selected) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (planOpen && rangeFrom != null && rangeTo != null) {
            PlanSheet(
                start = LocalDate.parse(rangeFrom!!),
                end = LocalDate.parse(rangeTo!!),
                existing = shifts,
                today = today,
                onDismiss = {
                    planOpen = false
                    rangeFrom = null
                    rangeTo = null
                },
                onApply = { list ->
                    supersededPlanned(shifts, list).forEach(onDeleteShift)
                    onPlan(list)
                    planOpen = false
                    rangeFrom = null
                    rangeTo = null
                },
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PlanSheet(
    start: LocalDate,
    end: LocalDate,
    existing: List<Shift>,
    today: LocalDate,
    onDismiss: () -> Unit,
    onApply: (List<Shift>) -> Unit,
) {
    val low = minOf(start, end)
    val high = maxOf(start, end)
    val weekdayNames = stringArrayResource(R.array.cal_weekdays)
    var weekdays by remember {
        mutableStateOf(
            generateSequence(low) { it.plusDays(1) }
                .takeWhile { it <= high }
                .map { it.dayOfWeek }
                .toSet()
        )
    }
    var startMin by remember { mutableStateOf(6 * 60) }
    var endMin by remember { mutableStateOf(14 * 60) }
    var weeks by remember { mutableStateOf(1) }
    var overwrite by remember { mutableStateOf(false) }

    // Planning backwards is meaningless: never start before today.
    val planFrom = if (low.isBefore(today)) today else low
    val request = PlanRequest(planFrom, weekdays, startMin, endMin, weeks, overwrite)
    val result = remember(request, existing, today) { resolvePlan(request, existing, today) }

    PickerSheet(stringResource(R.string.plan_title), onDismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.forEach { dow ->
                Box(Modifier.weight(1f)) {
                    PaperChip(
                        text = weekdayNames[dow.value - 1],
                        selected = dow in weekdays,
                        onClick = { weekdays = if (dow in weekdays) weekdays - dow else weekdays + dow },
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Eyebrow(stringResource(R.string.add_start))
                Spacer(Modifier.height(6.dp))
                WheelTimePicker(value = startMin, onChange = { startMin = it })
            }
            Column(Modifier.weight(1f)) {
                Eyebrow(stringResource(R.string.add_end))
                Spacer(Modifier.height(6.dp))
                WheelTimePicker(value = endMin, onChange = { endMin = it })
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.plan_weeks), style = BodyStyle, color = ink, modifier = Modifier.weight(1f))
            IconSticker("-", onClick = { weeks = (weeks - 1).coerceAtLeast(1) })
            Text(" $weeks ", style = CardTitleStyle, color = ink)
            IconSticker("+", onClick = { weeks = (weeks + 1).coerceAtMost(8) })
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.plan_overwrite), style = BodyStyle, color = ink, modifier = Modifier.weight(1f))
            PaperSwitch(checked = overwrite, onCheckedChange = { overwrite = it })
        }
        if (result.skippedWorked > 0 || result.skippedPlanned > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.plan_skipped, result.skippedWorked, result.skippedPlanned),
                style = MetaStyle,
                color = muted,
            )
        }
        Spacer(Modifier.height(14.dp))
        PaperButton(
            text = stringResource(R.string.plan_apply, result.dates.size),
            onClick = {
                onApply(buildShifts(result, request))
            },
            enabled = result.dates.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
