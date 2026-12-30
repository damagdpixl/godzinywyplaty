package pl.godzinywyplaty.payslip

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.Money
import pl.godzinywyplaty.core.MonthResult
import pl.godzinywyplaty.ui.components.BtnKind
import pl.godzinywyplaty.ui.components.PaperButton
import pl.godzinywyplaty.ui.components.PaperCard
import pl.godzinywyplaty.ui.components.PaperInput
import pl.godzinywyplaty.ui.components.Pill
import pl.godzinywyplaty.ui.theme.Paper
import pl.godzinywyplaty.ui.theme.PaperBackground
import java.math.BigDecimal

/** What the payslip screen is showing. Owned by the caller; the screen only renders it. */
sealed interface PayslipUiState {
    /** No photo picked yet. */
    object Idle : PayslipUiState

    /** ML Kit is reading the photo. */
    object Scanning : PayslipUiState

    /** Values to check and edit, read from a photo or typed by hand. */
    data class Editing(val payslip: ParsedPayslip) : PayslipUiState

    /** OCR failed; [error] picks the sentence. */
    data class Failed(val error: OcrError) : PayslipUiState
}

/** The money lines that make a slip worth comparing; used for the "read 4 of 7" hint. */
private val CORE = listOf(
    PayslipFields.BRUTTO,
    PayslipFields.NETTO,
    PayslipFields.DO_WYPLATY,
    PayslipFields.EMERYTALNA,
    PayslipFields.RENTOWA,
    PayslipFields.CHOROBOWA,
    PayslipFields.ZDROWOTNA,
)

/**
 * Photo of a payslip -> recognised values -> side-by-side comparison with the app's month.
 * The screen never writes a month: it reports through [onConfirm] and the caller decides.
 */
@Composable
fun PayslipScreen(
    appResult: MonthResult,
    state: PayslipUiState,
    onPickPhoto: () -> Unit,
    onManualEdit: (ParsedPayslip) -> Unit,
    onConfirm: (ParsedPayslip) -> Unit,
    onBack: () -> Unit,
    calcError: String? = null,
) {
    PaperBackground {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .padding(bottom = 40.dp),
        ) {
            Text(
                text = stringResource(R.string.payslip_title),
                style = MaterialTheme.typography.displaySmall,
                color = Paper.Ink,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.payslip_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = Paper.Muted,
            )
            if (calcError != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.home_calc_error, calcError),
                    style = MaterialTheme.typography.bodySmall,
                    color = Paper.TerraInk,
                )
            }
            Spacer(Modifier.height(16.dp))

            val compare = calcError == null
            when (state) {
                PayslipUiState.Idle -> IdleBody(appResult, compare, onPickPhoto, onManualEdit)
                PayslipUiState.Scanning -> ScanningBody(onManualEdit)
                is PayslipUiState.Failed -> FailedBody(state.error, onPickPhoto, onManualEdit)
                is PayslipUiState.Editing -> EditingBody(appResult, state.payslip, compare, onManualEdit, onConfirm)
            }

            Spacer(Modifier.height(14.dp))
            PaperButton(stringResource(R.string.payslip_back), onBack, BtnKind.Ghost)
        }
    }
}

@Composable
private fun IdleBody(
    app: MonthResult,
    compare: Boolean,
    onPickPhoto: () -> Unit,
    onManualEdit: (ParsedPayslip) -> Unit,
) {
    PaperCard {
        Text("📷", fontSize = 28.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.payslip_pick_title),
            style = MaterialTheme.typography.headlineSmall,
            color = Paper.Ink,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.payslip_pick_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = Paper.Muted,
        )
        Spacer(Modifier.height(12.dp))
        if (compare) {
            Text(
                text = stringResource(R.string.payslip_compare_with, Money.zl(app.doWyplaty)),
                style = MaterialTheme.typography.bodySmall,
                color = Paper.Muted,
            )
        }
        Spacer(Modifier.height(14.dp))
        PaperButton(stringResource(R.string.payslip_pick), onPickPhoto)
    }
    Spacer(Modifier.height(10.dp))
    PaperButton(stringResource(R.string.payslip_manual), { onManualEdit(ParsedPayslip()) }, BtnKind.Ghost)
}

@Composable
private fun ScanningBody(onManualEdit: (ParsedPayslip) -> Unit) {
    PaperCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = Paper.TerraInk,
                strokeWidth = 3.dp,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.payslip_scanning),
                style = MaterialTheme.typography.titleMedium,
                color = Paper.Ink,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.payslip_scanning_hint),
            style = MaterialTheme.typography.bodySmall,
            color = Paper.Muted,
        )
    }
    Spacer(Modifier.height(10.dp))
    PaperButton(stringResource(R.string.payslip_manual), { onManualEdit(ParsedPayslip()) }, BtnKind.Ghost)
}

@Composable
private fun FailedBody(
    error: OcrError,
    onPickPhoto: () -> Unit,
    onManualEdit: (ParsedPayslip) -> Unit,
) {
    PaperCard {
        Text("🖨️", fontSize = 28.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.payslip_error_title),
            style = MaterialTheme.typography.headlineSmall,
            color = Paper.Ink,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(
                if (error == OcrError.NOT_A_PAYSLIP) R.string.payslip_err_not_slip else R.string.payslip_err_unreadable,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = Paper.Muted,
        )
        Spacer(Modifier.height(14.dp))
        PaperButton(stringResource(R.string.payslip_retry), onPickPhoto)
    }
    Spacer(Modifier.height(10.dp))
    PaperButton(stringResource(R.string.payslip_manual), { onManualEdit(ParsedPayslip()) }, BtnKind.Ghost)
}

@Composable
private fun EditingBody(
    app: MonthResult,
    initial: ParsedPayslip,
    compare: Boolean,
    onManualEdit: (ParsedPayslip) -> Unit,
    onConfirm: (ParsedPayslip) -> Unit,
) {
    // Local draft so typing stays responsive; every change is also reported to the caller.
    var draft by remember(initial) { mutableStateOf(initial) }
    val filled = CORE.count { draft.value(it) != null }
    val reconciliation = remember(draft, app) { Reconcile.compare(app, draft) }

    Text(
        text = stringResource(if (initial.rawText.isEmpty()) R.string.payslip_manual_title else R.string.payslip_check_title),
        style = MaterialTheme.typography.headlineMedium,
        color = Paper.Ink,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        text = stringResource(R.string.payslip_check_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = Paper.Muted,
    )

    if (initial.rawText.isNotEmpty() && filled in 1 until CORE.size) {
        Spacer(Modifier.height(8.dp))
        Pill(stringResource(R.string.payslip_partial, filled, CORE.size), accent = true)
    }

    Spacer(Modifier.height(14.dp))
    draft.fields.forEach { field ->
        val label = fieldLabel(field.name)
        PaperInput(
            value = field.value.orEmpty(),
            onValueChange = {
                val next = draft.edit(field.name, it)
                draft = next
                onManualEdit(next)
            },
            label = label,
            keyboard = KeyboardType.Decimal,
        )
        if (field.value != null && field.confidence < 0.8f) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.payslip_check_field, label),
                style = MaterialTheme.typography.bodySmall,
                color = Paper.TerraInk,
            )
        }
        Spacer(Modifier.height(12.dp))
    }

    if (!draft.isEmpty && compare) {
        Spacer(Modifier.height(4.dp))
        ComparisonCard(reconciliation)
    }

    Spacer(Modifier.height(16.dp))
    PaperButton(
        text = stringResource(R.string.payslip_save),
        onClick = { onConfirm(draft.cleaned()) },
        enabled = !draft.isEmpty,
    )
}

@Composable
private fun ComparisonCard(reconciliation: Reconciliation) {
    PaperCard() {
        Text(
            text = stringResource(R.string.payslip_compare_title),
            style = MaterialTheme.typography.headlineSmall,
            color = Paper.Ink,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(
                when (reconciliation.verdict) {
                    Verdict.OK -> R.string.payslip_verdict_ok
                    Verdict.MINOR -> R.string.payslip_verdict_minor
                    Verdict.MAJOR -> R.string.payslip_verdict_major
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = Paper.Muted,
        )
        Spacer(Modifier.height(12.dp))
        reconciliation.lines.forEach { line ->
            DiffRow(line)
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun DiffRow(line: DiffLine) {
    val hours = line.label in PayslipFields.HOURS
    val delta = BigDecimal(line.delta)
    val color = when {
        delta.signum() == 0 -> Paper.Muted
        delta.signum() > 0 -> Paper.SageDark
        else -> Paper.Danger
    }
    fun format(value: String) = if (hours) Money.hours(value) else Money.zl(value)

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = fieldLabel(line.label),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = Paper.Ink,
        )
        Text(
            text = if (delta.signum() == 0) "✓" else deltaText(line.delta),
            style = MaterialTheme.typography.titleSmall,
            color = color,
            textAlign = TextAlign.End,
        )
    }
    Text(
        text = stringResource(R.string.payslip_slip_vs_mine, format(line.slipValue), format(line.appValue)),
        style = MaterialTheme.typography.bodySmall,
        color = Paper.Muted,
    )
    if (delta.signum() != 0) {
        Text(
            text = causeText(line.cause),
            style = MaterialTheme.typography.bodySmall,
            color = Paper.Muted,
        )
    }
}

private fun deltaText(delta: String): String {
    val value = BigDecimal(delta)
    return if (value.signum() < 0) "−" + Money.zl(value.abs().toPlainString())
    else "+" + Money.zl(value.toPlainString())
}

@Composable
private fun fieldLabel(key: String): String = stringResource(
    when (key) {
        PayslipFields.BRUTTO -> R.string.payslip_field_brutto
        PayslipFields.NETTO -> R.string.payslip_field_netto
        PayslipFields.DO_WYPLATY -> R.string.payslip_field_do_wyplaty
        PayslipFields.EMERYTALNA -> R.string.payslip_field_emerytalna
        PayslipFields.RENTOWA -> R.string.payslip_field_rentowa
        PayslipFields.CHOROBOWA -> R.string.payslip_field_chorobowa
        PayslipFields.ZDROWOTNA -> R.string.payslip_field_zdrowotna
        PayslipFields.PIT -> R.string.payslip_field_pit
        PayslipFields.PIT_PERCENT -> R.string.payslip_field_pit_percent
        PayslipFields.MULTISPORT -> R.string.payslip_field_multisport
        PayslipFields.WORKED -> R.string.payslip_field_worked
        PayslipFields.NIGHT -> R.string.payslip_field_night
        PayslipFields.OVERTIME -> R.string.payslip_field_overtime
        PayslipFields.RATE -> R.string.payslip_field_rate
        else -> R.string.payslip_compare_title
    },
)

@Composable
private fun causeText(cause: Cause): String = stringResource(
    when (cause) {
        Cause.NIGHTS -> R.string.payslip_cause_nights
        Cause.OVERTIME -> R.string.payslip_cause_overtime
        Cause.BONUSES -> R.string.payslip_cause_bonuses
        Cause.DEDUCTIONS -> R.string.payslip_cause_deductions
        Cause.RATE -> R.string.payslip_cause_rate
        Cause.UNKNOWN -> R.string.payslip_cause_unknown
    },
)
