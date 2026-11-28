package pl.godzinywyplaty.ui.screens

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.ui.components.IconSticker
import pl.godzinywyplaty.ui.components.PaperButton
import pl.godzinywyplaty.ui.components.Pill
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun CalendarScreen(
    month: YearMonth,
    shifts: List<Shift>,
    onMonthChange: (YearMonth) -> Unit,
    onDayClick: (LocalDate) -> Unit,
    onBack: () -> Unit,
) {
    val today = remember { LocalDate.now() }
    var selectedStr by rememberSaveable(month.toString()) { mutableStateOf<String?>(null) }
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

        SectionCard(tilt = 0f) {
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
            )
        }

        if (selected == null) {
            SectionCard(tilt = 0.8f) {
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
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
        Spacer(Modifier.height(8.dp))
    }
}
