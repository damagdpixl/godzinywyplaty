package pl.godzinywyplaty.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.Calc
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.core.MonthResult
import pl.godzinywyplaty.core.Settings
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.payslip.OcrResult
import pl.godzinywyplaty.payslip.ParsedPayslip
import pl.godzinywyplaty.payslip.PayslipOcr
import pl.godzinywyplaty.payslip.PayslipParser
import pl.godzinywyplaty.payslip.PayslipScreen
import pl.godzinywyplaty.payslip.PayslipUiState
import pl.godzinywyplaty.ui.theme.PaperBackground
import java.time.LocalDate
import java.time.YearMonth

private enum class Route { Home, Month, Add, Calendar, Settings, Payslip }

@Composable
fun AppNav(
    shifts: List<Shift>,
    settings: Settings,
    month: YearMonth,
    additions: MonthAdditions,
    onAddShift: (Shift) -> Unit,
    onSaveAdditions: (MonthAdditions) -> Unit,
    onSaveSettings: (Settings) -> Unit,
    onDeleteShift: (String) -> Unit,
) {
    var route by rememberSaveable { mutableStateOf(Route.Home) }
    var returnTo by rememberSaveable { mutableStateOf(Route.Home) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var addDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var calMonthStr by rememberSaveable { mutableStateOf(month.toString()) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var payslipState by remember { mutableStateOf<PayslipUiState>(PayslipUiState.Idle) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            payslipState = PayslipUiState.Scanning
            scope.launch {
                payslipState = when (val read = PayslipOcr.recognize(context, uri)) {
                    is OcrResult.Success -> PayslipUiState.Editing(PayslipParser.parse(read.text))
                    is OcrResult.Failure -> PayslipUiState.Failed(read.error)
                }
            }
        }
    }

    val today = remember { LocalDate.now() }
    val result = remember(shifts, settings, month, additions) {
        runCatching { Calc.month(month.year, month.monthValue, shifts, settings, additions) }
            .getOrDefault(MonthResult())
    }
    val monthShifts = remember(shifts, month) {
        shifts.filter { it.date.year == month.year && it.date.monthValue == month.monthValue }
            .sortedWith(compareBy({ it.date }, { it.startMin }))
    }
    val nextShift = remember(shifts, today) {
        shifts.filter { !it.date.isBefore(today) }.minWithOrNull(compareBy({ it.date }, { it.startMin }))
    }
    val shiftCount = monthShifts.count { !it.planned }

    val locative = stringArrayResource(R.array.month_locative)[month.monthValue - 1]
    val nominative = stringArrayResource(R.array.month_nominative)[month.monthValue - 1]
    val monthTitle = stringResource(R.string.month_title, nominative.replaceFirstChar { it.titlecase() }, month.year)

    val openAdd: (Shift?, LocalDate, Route) -> Unit = { editing, date, from ->
        editId = editing?.id
        addDate = date.toString()
        returnTo = from
        route = Route.Add
    }

    PaperBackground {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
                when (route) {
                    Route.Home -> HomeScreen(
                        result = result,
                        monthLabel = locative,
                        nextShift = nextShift,
                        shiftCount = shiftCount,
                        shifts = shifts,
                        onAddShift = { date -> openAdd(null, date, Route.Home) },
                        onOpenMonth = { route = Route.Month },
                    )

                    Route.Month -> MonthScreen(
                        monthLabel = monthTitle,
                        result = result,
                        shifts = monthShifts.filter { !it.planned },
                        onBack = { route = Route.Home },
                        onEditShift = { openAdd(it, it.date, Route.Month) },
                        onOpenPayslip = {
                            payslipState = PayslipUiState.Idle
                            route = Route.Payslip
                        },
                    )

                    Route.Add -> AddShiftScreen(
                        initial = shifts.firstOrNull { it.id == editId },
                        defaultDate = LocalDate.parse(addDate),
                        settings = settings,
                        onSave = {
                            onAddShift(it)
                            route = returnTo
                        },
                        onDelete = {
                            onDeleteShift(it)
                            route = returnTo
                        },
                        onBack = { route = returnTo },
                    )

                    Route.Calendar -> CalendarScreen(
                        month = YearMonth.parse(calMonthStr),
                        shifts = shifts,
                        onMonthChange = { calMonthStr = it.toString() },
                        onDayClick = { date -> openAdd(null, date, Route.Calendar) },
                        onBack = { route = Route.Home },
                    )

                    Route.Settings -> SettingsScreen(settings, onSaveSettings)

                    Route.Payslip -> PayslipScreen(
                        appResult = result,
                        state = payslipState,
                        onPickPhoto = {
                            pickPhoto.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onManualEdit = { payslipState = PayslipUiState.Editing(it) },
                        onConfirm = { route = Route.Month },
                        onBack = { route = Route.Month },
                    )
                }
            }
            BottomTabs(route) { route = it }
        }
    }
}

@Composable
private fun BottomTabs(route: Route, onRoute: (Route) -> Unit) {
    val tabs = listOf(
        Route.Home to R.string.nav_today,
        Route.Month to R.string.nav_month,
        Route.Calendar to R.string.nav_calendar,
        Route.Settings to R.string.nav_settings,
    )
    Column {
        Box(Modifier.fillMaxWidth().height(7.dp).background(sand))
        Row(
            Modifier
                .fillMaxWidth()
                .background(cream)
                .drawBehind {
                    drawLine(ink, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 2.dp.toPx())
                }
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.forEach { (tabRoute, labelRes) ->
                Tab(stringResource(labelRes), route == tabRoute, Modifier.weight(1f)) { onRoute(tabRoute) }
            }
        }
    }
}

@Composable
private fun Tab(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.offset(y = if (active) (-3).dp else 0.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .offset(y = if (active) 6.dp else 3.dp)
                .background(ink, CellShape),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(if (active) sageDark else paperBg, CellShape)
                .border(2.dp, ink, CellShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (active) paperBg else ink,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
