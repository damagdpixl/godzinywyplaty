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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.MonthResult
import pl.godzinywyplaty.core.Money
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.ui.components.EmptyState
import pl.godzinywyplaty.ui.components.Pill
import pl.godzinywyplaty.ui.components.SwipeToAddRow
import java.time.LocalDate

@Composable
fun HomeScreen(
    result: MonthResult,
    calcError: String?,
    monthLabel: String,
    nextShift: Shift?,
    shiftCount: Int,
    shifts: List<Shift>,
    onAddShift: (LocalDate) -> Unit,
    onOpenMonth: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .enter()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (calcError != null) {
            Text(
                stringResource(R.string.home_calc_error, calcError),
                style = MetaStyle,
                color = terra,
            )
        }

        SectionCard(eyebrow = stringResource(R.string.home_eyebrow), onClick = onOpenMonth) {
            Text(stringResource(R.string.home_hero_title, monthLabel), style = TitleStyle, color = ink)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(stringResource(R.string.home_approx), style = HeroStyle.copy(fontSize = 30.sp), color = terra)
                Spacer(Modifier.width(6.dp))
                Text(Money.zl(result.doWyplaty), style = HeroStyle, color = ink)
            }
            Text(stringResource(R.string.home_estimated), style = MetaStyle, color = muted)
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(
                    R.string.home_brutto_netto,
                    Money.zl(result.brutto),
                    Money.zl(result.netto),
                ),
                style = MetaStyle,
                color = muted,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                pluralStringResource(R.plurals.shifts_count, shiftCount, shiftCount),
                style = MetaStyle,
                color = muted,
            )
        }

        SectionCard() {
            Row(Modifier.fillMaxWidth()) {
                Stat(stringResource(R.string.home_stat_hours), Money.hours(result.workedHours), Modifier.weight(1f))
                Stat(stringResource(R.string.home_stat_night), Money.hours(result.nightHours), Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Stat(
                    stringResource(R.string.home_stat_overtime),
                    sumHours(result.overtime50, result.overtime100),
                    Modifier.weight(1f),
                )
                Stat(stringResource(R.string.home_stat_saturdays), result.saturdays.toString(), Modifier.weight(1f))
            }
        }

        if (nextShift != null) {
            SectionCard(eyebrow = stringResource(R.string.home_next_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(nextShift.date.format(DateFmt), style = CardTitleStyle.copy(fontSize = 20.sp), color = ink)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(
                                R.string.meta_join,
                                stringResource(
                                    R.string.time_range,
                                    formatTime(nextShift.startMin),
                                    formatTime(nextShift.endMin),
                                ),
                                hoursLabel(shiftMinutes(nextShift)),
                            ),
                            style = MetaStyle,
                            color = muted,
                        )
                    }
                    if (nextShift.planned) {
                        Pill(stringResource(R.string.badge_planned))
                    }
                }
                if (nextShift.note.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(nextShift.note, style = MetaStyle, color = muted, maxLines = 2)
                }
            }
        } else {
            EmptyState(
                emoji = "☀️",
                title = stringResource(R.string.home_next_empty_title),
                line = stringResource(R.string.home_next_empty_line),
            )
        }

        Eyebrow(stringResource(R.string.home_add))
        val today = LocalDate.now()
        val tomorrow = today.plusDays(1)
        SwipeToAddRow(
            title = stringResource(R.string.swipe_today, "%02d.%02d".format(today.dayOfMonth, today.monthValue)),
            subtitle = daySubtitle(shifts.filter { it.date == today }),
            actionLabel = stringResource(R.string.swipe_add_label),
            onAdd = { onAddShift(today) },
        )
        SwipeToAddRow(
            title = stringResource(R.string.swipe_tomorrow, "%02d.%02d".format(tomorrow.dayOfMonth, tomorrow.monthValue)),
            subtitle = daySubtitle(shifts.filter { it.date == tomorrow }),
            actionLabel = stringResource(R.string.swipe_add_label),
            onAdd = { onAddShift(tomorrow) },
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun daySubtitle(dayShifts: List<Shift>): String {
    val worked = dayShifts.filter { !it.planned }
    if (worked.isEmpty()) return stringResource(R.string.swipe_no_entry)
    return worked.joinToString(" · ") {
        "${formatTime(it.startMin)}–${formatTime(it.endMin)} · ${hoursLabel(shiftMinutes(it))}"
    }
}
