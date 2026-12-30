package pl.godzinywyplaty.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.Settings
import pl.godzinywyplaty.data.SettingsEdit
import pl.godzinywyplaty.ui.components.BtnKind
import pl.godzinywyplaty.ui.components.PaperButton
import pl.godzinywyplaty.ui.components.PaperSwitch
import pl.godzinywyplaty.ui.components.Segmented

/** Night-supplement field binding: edits only [Settings.nightPercent]. Pure for the JVM test. */
internal fun Settings.withNightPercent(value: String): Settings = copy(nightPercent = value)

@Composable
fun SettingsScreen(settings: Settings, onEdit: (SettingsEdit) -> Unit, onOpenAccount: () -> Unit = {}) {
    Column(
        Modifier
            .fillMaxSize()
            .enter()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.set_title), style = TitleStyle, color = ink, modifier = Modifier.padding(top = 4.dp))

        SectionCard(eyebrow = stringResource(R.string.set_sec_theme)) {
            val modes = listOf(
                stringResource(R.string.theme_auto),
                stringResource(R.string.theme_light),
                stringResource(R.string.theme_dark),
            )
            Segmented(
                options = modes,
                selected = when (settings.themeMode) {
                    "light" -> 1
                    "dark" -> 2
                    else -> 0
                },
                onSelect = { index ->
                    onEdit { s -> s.copy(themeMode = when (index) { 1 -> "light"; 2 -> "dark"; else -> "auto" }) }
                },
            )
        }

        SectionCard(eyebrow = stringResource(R.string.set_sec_rates)) {
            MoneyField(
                label = stringResource(R.string.set_rate),
                initial = settings.rate,
                suffix = stringResource(R.string.set_rate_suffix),
                onCommit = { onEdit { s -> s.copy(rate = it) } },
            )
            Spacer(Modifier.height(12.dp))
            MoneyField(
                label = stringResource(R.string.set_min_rate),
                initial = settings.minimumRate,
                scale = 4,
                onCommit = { onEdit { s -> s.copy(minimumRate = it) } },
            )
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.set_min_rate_helper), style = MetaStyle, color = muted)
        }

        SectionCard(eyebrow = stringResource(R.string.set_sec_night), ) {
            Eyebrow(stringResource(R.string.set_night_base))
            Spacer(Modifier.height(8.dp))
            val bases = stringArrayResource(R.array.set_night_base_options)
            Segmented(
                options = bases.toList(),
                selected = if (settings.nightBase == "own") 1 else 0,
                onSelect = { index -> onEdit { s -> s.copy(nightBase = if (index == 1) "own" else "minimum") } },
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) {
                    TimeField(
                        label = stringResource(R.string.set_night_from),
                        initialMin = settings.nightFromMin,
                        onCommit = { onEdit { s -> s.copy(nightFromMin = it) } },
                    )
                }
                Box(Modifier.weight(1f)) {
                    TimeField(
                        label = stringResource(R.string.set_night_to),
                        initialMin = settings.nightToMin,
                        onCommit = { onEdit { s -> s.copy(nightToMin = it) } },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            PercentField(
                label = stringResource(R.string.set_night_percent),
                initial = settings.nightPercent,
                onCommit = { onEdit { s -> s.withNightPercent(it) } },
            )
        }

        SectionCard(eyebrow = stringResource(R.string.set_sec_overtime)) {
            PercentField(
                label = stringResource(R.string.set_ot_day),
                initial = settings.overtimeDayPercent,
                onCommit = { onEdit { s -> s.copy(overtimeDayPercent = it) } },
            )
            Spacer(Modifier.height(12.dp))
            PercentField(
                label = stringResource(R.string.set_ot_night),
                initial = settings.overtimeNightPercent,
                onCommit = { onEdit { s -> s.copy(overtimeNightPercent = it) } },
            )
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.set_ot_helper), style = MetaStyle, color = muted)
            Spacer(Modifier.height(12.dp))
            PercentField(
                label = stringResource(R.string.set_sunday),
                initial = settings.sundayPercent,
                onCommit = { onEdit { s -> s.copy(sundayPercent = it) } },
            )
            Spacer(Modifier.height(12.dp))
            PercentField(
                label = stringResource(R.string.set_holiday),
                initial = settings.holidayPercent,
                onCommit = { onEdit { s -> s.copy(holidayPercent = it) } },
            )
        }

        SectionCard(eyebrow = stringResource(R.string.set_sec_weekend), ) {
            MoneyField(
                label = stringResource(R.string.set_saturday),
                initial = settings.saturdayFlat,
                onCommit = { onEdit { s -> s.copy(saturdayFlat = it) } },
            )
        }

        SectionCard(eyebrow = stringResource(R.string.set_sec_break)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    MinutesField(
                        label = stringResource(R.string.set_break_minutes),
                        initial = settings.breakMinutes.toString(),
                        onCommit = { onEdit { s -> s.copy(breakMinutes = it) } },
                    )
                }
                Spacer(Modifier.width(12.dp))
                PaperSwitch(
                    checked = settings.breakPaid,
                    onCheckedChange = { checked -> onEdit { s -> s.copy(breakPaid = checked) } },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.set_break_helper), style = MetaStyle, color = muted)
        }

        SectionCard(eyebrow = stringResource(R.string.set_sec_deductions), ) {
            PercentField(
                label = stringResource(R.string.set_ppk),
                initial = settings.ppkPercent,
                onCommit = { onEdit { s -> s.copy(ppkPercent = it) } },
            )
            Spacer(Modifier.height(12.dp))
            MoneyField(
                label = stringResource(R.string.set_multisport),
                initial = settings.multisport,
                onCommit = { onEdit { s -> s.copy(multisport = it) } },
            )
            Spacer(Modifier.height(12.dp))
            SwitchRow(
                label = stringResource(R.string.set_pit_under26),
                checked = settings.pitUnder26,
                onToggle = { checked -> onEdit { s -> s.copy(pitUnder26 = checked) } },
            )
        }

        SectionCard(eyebrow = stringResource(R.string.set_sec_a11y)) {
            SwitchRow(
                label = stringResource(R.string.set_reduce_motion),
                checked = settings.reduceMotion,
                onToggle = { checked -> onEdit { s -> s.copy(reduceMotion = checked) } },
            )
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.set_reduce_helper), style = MetaStyle, color = muted)
        }

        SectionCard(eyebrow = stringResource(R.string.set_sec_lang)) {
            val langs = listOf(
                "system" to stringResource(R.string.set_lang_auto),
                "pl" to "Polski",
                "en" to "English",
                "uk" to "Українська",
                "ru" to "Русский",
            )
            val short = listOf(stringResource(R.string.set_lang_auto), "PL", "EN", "UK", "RU")
            Segmented(
                options = short,
                selected = langs.indexOfFirst { it.first == settings.appLanguage }.coerceAtLeast(0),
                onSelect = { index -> onEdit { s -> s.copy(appLanguage = langs[index].first) } },
                compact = true,
            )
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.set_lang_helper), style = MetaStyle, color = muted)
        }

        SectionCard(eyebrow = stringResource(R.string.acct_sec)) {
            Text(stringResource(R.string.acct_set_line), style = MetaStyle, color = muted)
            Spacer(Modifier.height(12.dp))
            PaperButton(
                text = stringResource(R.string.acct_manage),
                onClick = onOpenAccount,
                kind = BtnKind.Ghost,
            )
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = BodyStyle, color = ink)
        PaperSwitch(checked = checked, onCheckedChange = onToggle)
    }
}
