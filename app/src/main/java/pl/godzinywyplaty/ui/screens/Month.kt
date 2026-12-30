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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.MonthResult
import pl.godzinywyplaty.core.Money
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.ui.components.EmptyState
import pl.godzinywyplaty.ui.components.IconSticker
import pl.godzinywyplaty.ui.components.Pill
import pl.godzinywyplaty.ui.components.PaperButton
import pl.godzinywyplaty.ui.components.BtnKind
import java.math.BigDecimal
import java.time.DayOfWeek

@Composable
fun MonthScreen(
    monthLabel: String,
    result: MonthResult,
    shifts: List<Shift>,
    onBack: () -> Unit,
    onEditShift: (Shift) -> Unit,
    onOpenPayslip: () -> Unit = {},
    calcError: String? = null,
) {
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
                Eyebrow(stringResource(R.string.month_eyebrow))
                Text(monthLabel, style = TitleStyle, color = ink)
            }
        }

        if (calcError != null) {
            Text(
                stringResource(R.string.home_calc_error, calcError),
                style = MetaStyle,
                color = terra,
            )
        }

        SectionCard {
            Eyebrow(stringResource(R.string.month_do_wyplaty))
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(stringResource(R.string.home_approx), style = HeroStyle.copy(fontSize = 30.sp), color = terra)
                Spacer(Modifier.width(6.dp))
                Text(Money.zl(result.doWyplaty), style = HeroStyle, color = ink)
            }
            Text(stringResource(R.string.home_estimated), style = MetaStyle, color = muted)
        }

        PaperButton(
            text = stringResource(R.string.month_check_payslip),
            onClick = onOpenPayslip,
            kind = BtnKind.Ghost,
            modifier = Modifier.fillMaxWidth(),
        )

        SectionCard() {
            Row(Modifier.fillMaxWidth()) {
                Stat(stringResource(R.string.month_hours), Money.hours(result.workedHours), Modifier.weight(1f))
                Stat(stringResource(R.string.home_stat_night), Money.hours(result.nightHours), Modifier.weight(1f))
                Stat(
                    stringResource(R.string.home_stat_overtime),
                    sumHours(result.overtime50, result.overtime100),
                    Modifier.weight(1f),
                )
            }
        }

        if (shifts.isEmpty()) {
            EmptyState(
                emoji = "🗓",
                title = stringResource(R.string.month_empty_title),
                line = stringResource(R.string.month_empty_line),
            )
        } else {
            SectionCard(eyebrow = stringResource(R.string.month_components)) {
                result.lines.forEachIndexed { index, line ->
                    if (index > 0) Rule()
                    val labelRes = monthLineLabelRes(line.kind, line.label)
                    MoneyRow(
                        if (labelRes != null) stringResource(labelRes) else line.label,
                        Money.zl(line.amount),
                    )
                }
            }

            SectionCard(eyebrow = stringResource(R.string.month_deductions)) {
                MoneyRow(stringResource(R.string.month_zus_emerytalna), minus(result.zusEmerytalna))
                MoneyRow(stringResource(R.string.month_zus_rentowa), minus(result.zusRentowa))
                MoneyRow(stringResource(R.string.month_zus_chorobowa), minus(result.zusChorobowa))
                MoneyRow(stringResource(R.string.month_zdrowotna), minus(result.zdrowotna))
                MoneyRow(stringResource(R.string.month_pit), minus(result.pit))
                if (!isZero(result.ppk)) MoneyRow(stringResource(R.string.month_ppk), minus(result.ppk))
                result.deductions.forEach { MoneyRow(it.name, minus(it.amount)) }
            }

            SectionCard() {
                MoneyRow(stringResource(R.string.month_brutto), Money.zl(result.brutto), strong = true)
                MoneyRow(stringResource(R.string.month_netto), Money.zl(result.netto), strong = true)
                result.extras.forEach { MoneyRow(it.name, plus(it.amount)) }
                Spacer(Modifier.height(6.dp))
                Rule()
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(stringResource(R.string.month_do_wyplaty), style = CardTitleStyle, color = ink, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.home_approx), style = MetaStyle.copy(fontSize = 18.sp), color = terra)
                    Spacer(Modifier.width(4.dp))
                    Text(Money.zl(result.doWyplaty), style = CardTitleStyle.copy(fontSize = 22.sp), color = ink)
                }
            }

            SectionCard(eyebrow = stringResource(R.string.month_days)) {
                shifts.forEachIndexed { index, shift ->
                    if (index > 0) Rule()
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
                        Text(shift.date.format(DateFmt), style = CardTitleStyle, color = ink)
                        Spacer(Modifier.width(8.dp))
                        if (shift.date.dayOfWeek == DayOfWeek.SATURDAY) {
                            Pill(stringResource(R.string.badge_saturday))
                            Spacer(Modifier.width(6.dp))
                        }
                        if (shiftMinutes(shift) > 480) {
                            Pill(stringResource(R.string.badge_overtime), accent = true)
                        }
                        Spacer(Modifier.weight(1f))
                        Text(hoursLabel(shiftMinutes(shift)), style = CardTitleStyle, color = ink)
                    }
                    val range = stringResource(
                        R.string.time_range,
                        formatTime(shift.startMin),
                        formatTime(shift.endMin),
                    )
                    val night = nightMinutes(shift)
                    Text(
                        text = if (night > 0) {
                            stringResource(R.string.meta_join_night, range, hoursLabel(shiftMinutes(shift)), hoursLabel(night))
                        } else {
                            range
                        },
                        style = MetaStyle,
                        color = muted,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private fun isZero(value: String): Boolean = (value.toBigDecimalOrNull() ?: BigDecimal.ZERO).signum() == 0

/**
 * Maps a native pay-line kind to a localized label. Bonus names (user text) and unknown kinds
 * return null so the caller falls back to the core label.
 */
internal fun monthLineLabelRes(kind: String, label: String): Int? = when (kind) {
    "wage" -> R.string.month_line_wage
    "saturday" -> R.string.month_line_saturday
    "overtime" -> R.string.month_line_overtime
    "night" -> R.string.month_line_night
    "overtimeBonus" ->
        if (label.contains("50")) R.string.month_line_overtime_bonus else R.string.month_line_overtime_bonus_mixed
    "sunday" -> R.string.month_line_sunday
    "holiday" -> R.string.month_line_holiday
    else -> null
}

@Composable
private fun minus(amount: String): String =
    if (isZero(amount)) Money.zl(amount) else stringResource(R.string.money_minus, Money.zl(amount))

@Composable
private fun plus(amount: String): String = stringResource(R.string.money_plus, Money.zl(amount))
