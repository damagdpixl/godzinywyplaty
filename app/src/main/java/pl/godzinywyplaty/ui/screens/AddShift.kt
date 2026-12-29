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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.Settings
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.ui.components.BtnKind
import pl.godzinywyplaty.ui.components.IconSticker
import pl.godzinywyplaty.ui.components.PaperButton
import pl.godzinywyplaty.ui.components.PaperChip
import pl.godzinywyplaty.ui.components.PaperInput
import pl.godzinywyplaty.ui.components.PaperSwitch
import pl.godzinywyplaty.ui.components.WheelTimePicker
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

@Composable
fun AddShiftScreen(
    initial: Shift?,
    defaultDate: LocalDate,
    settings: Settings,
    onSave: (Shift) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
) {
    val stateKey = initial?.id ?: "new:$defaultDate"
    var dateStr by rememberSaveable(stateKey) { mutableStateOf((initial?.date ?: defaultDate).toString()) }
    var startMin by rememberSaveable(stateKey) { mutableStateOf(initial?.startMin ?: 6 * 60) }
    var endMin by rememberSaveable(stateKey) { mutableStateOf(initial?.endMin ?: 14 * 60) }
    var breakMin by rememberSaveable(stateKey) { mutableStateOf(initial?.breakMin ?: settings.breakMinutes) }
    var paidBreak by rememberSaveable(stateKey) { mutableStateOf(initial?.paidBreak ?: settings.breakPaid) }
    var planned by rememberSaveable(stateKey) { mutableStateOf(initial?.planned ?: false) }
    var note by rememberSaveable(stateKey) { mutableStateOf(initial?.note ?: "") }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showStart by rememberSaveable { mutableStateOf(false) }
    var showEnd by rememberSaveable { mutableStateOf(false) }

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
                Eyebrow(stringResource(R.string.add_eyebrow))
                Text(
                    stringResource(if (initial == null) R.string.add_title_new else R.string.add_title_edit),
                    style = TitleStyle,
                    color = ink,
                )
            }
        }

        SectionCard() {
            TapField(
                label = stringResource(R.string.add_date),
                value = LocalDate.parse(dateStr).format(DateFmt),
                onClick = { showDate = true },
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TapField(
                    label = stringResource(R.string.add_start),
                    value = formatTime(startMin),
                    onClick = { showStart = true },
                    modifier = Modifier.weight(1f),
                )
                TapField(
                    label = stringResource(R.string.add_end),
                    value = formatTime(endMin),
                    onClick = { showEnd = true },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(14.dp))
            Eyebrow(stringResource(R.string.add_presets))
            Spacer(Modifier.height(8.dp))
            val presetLabels = stringArrayResource(R.array.add_preset_labels)
            val presets = listOf(360 to 840, 240 to 720, 840 to 1320, 600 to 1080)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                presets.forEachIndexed { index, (from, to) ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        PaperChip(
                            text = presetLabels[index],
                            selected = startMin == from && endMin == to,
                            onClick = {
                                startMin = from
                                endMin = to
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    MinutesField(
                        label = stringResource(R.string.add_break),
                        initial = breakMin.toString(),
                        onCommit = { breakMin = it },
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.add_break_paid_label), style = MetaStyle, color = muted)
                    Spacer(Modifier.height(4.dp))
                    PaperSwitch(checked = paidBreak, onCheckedChange = { paidBreak = it })
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.add_planned),
                    style = BodyStyle,
                    color = ink,
                    modifier = Modifier.weight(1f),
                )
                PaperSwitch(checked = planned, onCheckedChange = { planned = it })
            }
            Spacer(Modifier.height(14.dp))
            PaperInput(
                value = note,
                onValueChange = { note = it },
                label = stringResource(R.string.add_note),
            )
        }

        PaperButton(
            text = stringResource(R.string.add_save),
            onClick = {
                onSave(
                    Shift(
                        id = initial?.id ?: UUID.randomUUID().toString(),
                        date = LocalDate.parse(dateStr),
                        startMin = startMin,
                        endMin = endMin,
                        breakMin = breakMin,
                        paidBreak = paidBreak,
                        planned = planned,
                        note = note.trim(),
                    )
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (initial != null) {
            PaperButton(
                text = stringResource(R.string.add_delete),
                onClick = { onDelete(initial.id) },
                kind = BtnKind.Danger,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showDate) {
        DateSheet(
            initial = LocalDate.parse(dateStr),
            onPick = {
                dateStr = it.toString()
                showDate = false
            },
            onDismiss = { showDate = false },
        )
    }
    if (showStart) {
        TimeSheet(
            title = stringResource(R.string.add_pick_start),
            initialMin = startMin,
            onPick = {
                startMin = it
                showStart = false
            },
            onDismiss = { showStart = false },
        )
    }
    if (showEnd) {
        TimeSheet(
            title = stringResource(R.string.add_pick_end),
            initialMin = endMin,
            onPick = {
                endMin = it
                showEnd = false
            },
            onDismiss = { showEnd = false },
        )
    }
}

@Composable
private fun DateSheet(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    var monthStr by rememberSaveable { mutableStateOf(YearMonth.from(initial).toString()) }
    PickerSheet(stringResource(R.string.add_pick_date), onDismiss) {
        MonthGrid(
            month = YearMonth.parse(monthStr),
            selected = initial,
            today = LocalDate.now(),
            onMonthChange = { monthStr = it.toString() },
            info = { DayInfo() },
            onDay = { onPick(it) },
        )
    }
}

@Composable
private fun TimeSheet(title: String, initialMin: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by rememberSaveable { mutableStateOf(initialMin) }
    PickerSheet(title, onDismiss) {
        WheelTimePicker(value = value, onChange = { value = it })
        Spacer(Modifier.height(16.dp))
        PaperButton(
            text = stringResource(R.string.common_done),
            onClick = { onPick(value) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ChipGrid(count: Int, perRow: Int, label: (Int) -> String, selected: (Int) -> Boolean, onClick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (0 until count).chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { i ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        PaperChip(text = label(i), selected = selected(i), onClick = { onClick(i) })
                    }
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
