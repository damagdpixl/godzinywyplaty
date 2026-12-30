package pl.godzinywyplaty.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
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
import pl.godzinywyplaty.data.SettingsEdit
import pl.godzinywyplaty.payslip.OcrResult
import pl.godzinywyplaty.payslip.ParsedPayslip
import pl.godzinywyplaty.payslip.PayslipOcr
import pl.godzinywyplaty.payslip.PayslipParser
import pl.godzinywyplaty.payslip.PayslipScreen
import pl.godzinywyplaty.payslip.PayslipStateCodec
import pl.godzinywyplaty.payslip.PayslipUiState
import pl.godzinywyplaty.ui.screens.account.AccountScreen
import pl.godzinywyplaty.ui.theme.Paper
import pl.godzinywyplaty.ui.theme.PaperBackground
import java.time.LocalDate
import java.time.YearMonth

internal enum class Route { Home, Month, Add, Calendar, Settings, Account, Payslip }

/** System Back target per route; null lets the platform handle Back (exit on top-level screens). */
internal fun backTarget(route: Route, returnTo: Route): Route? = when (route) {
    Route.Home, Route.Settings -> null
    Route.Account -> Route.Settings
    Route.Month -> Route.Home
    Route.Add -> returnTo
    Route.Calendar -> Route.Home
    Route.Payslip -> Route.Month
}

/** The bottom tab bar belongs to the four tab routes only; sub-screens hide it. */
internal fun showsTabs(route: Route): Boolean =
    route == Route.Home || route == Route.Month || route == Route.Calendar || route == Route.Settings

/**
 * Calendar month memory for [AppNav]: a fresh composition (rotation, process restore) only syncs
 * to [currentMonth] when the user never browsed away, while a real month rollover moves an
 * untouched calendar. Returns `(calMonthStr, lastMonth)` for the next effect run.
 */
internal fun syncCalendarMonth(
    calMonthStr: String,
    lastMonth: String,
    currentMonth: String,
): Pair<String, String> =
    (if (calMonthStr == lastMonth) currentMonth else calMonthStr) to currentMonth

@Composable
fun AppNav(
    shifts: List<Shift>,
    settings: Settings,
    month: YearMonth,
    today: LocalDate,
    additions: MonthAdditions,
    onAddShift: (Shift) -> Unit,
    onAddShifts: (List<Shift>) -> Unit,
    onSaveSettings: (SettingsEdit) -> Unit,
    onDeleteShift: (String) -> Unit,
) {
    var route by rememberSaveable { mutableStateOf(Route.Home) }
    var returnTo by rememberSaveable { mutableStateOf(Route.Home) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var addDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var calMonthStr by rememberSaveable { mutableStateOf(month.toString()) }
    var lastMonth by rememberSaveable { mutableStateOf(month.toString()) }

    // A month rollover (DayClock refresh on resume) reopens the calendar on the new month; a
    // rotation restores the browsed month instead of snapping back to the current one.
    LaunchedEffect(month) {
        val (cal, last) = syncCalendarMonth(calMonthStr, lastMonth, month.toString())
        calMonthStr = cal
        lastMonth = last
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var payslipState by rememberSaveable(
        stateSaver = Saver<PayslipUiState, String>(
            save = { PayslipStateCodec.encode(it) },
            restore = { PayslipStateCodec.decode(it) },
        ),
    ) { mutableStateOf<PayslipUiState>(PayslipUiState.Idle) }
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

    // A native error must not become a silent 0 h / 0,00 zł payslip: keep it and show it.
    val calc = remember(shifts, settings, month, additions) {
        runCatching { Calc.month(month.year, month.monthValue, shifts, settings, additions) }
    }
    val result = calc.getOrDefault(MonthResult())
    val calcError = calc.exceptionOrNull()?.message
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

    val back = backTarget(route, returnTo)
    BackHandler(enabled = back != null) { back?.let { route = it } }

    PaperBackground {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
                when (route) {
                    Route.Home -> HomeScreen(
                        result = result,
                        calcError = calcError,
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
                        calcError = calcError,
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
                        today = today,
                        onMonthChange = { calMonthStr = it.toString() },
                        onDayClick = { date -> openAdd(null, date, Route.Calendar) },
                        onPlan = onAddShifts,
                        onDeleteShift = onDeleteShift,
                        onEditShift = { openAdd(it, it.date, Route.Calendar) },
                        onBack = { route = Route.Home },
                    )

                    Route.Settings -> SettingsScreen(settings, onSaveSettings, onOpenAccount = { route = Route.Account })

                    Route.Account -> AccountScreen(shifts = shifts, onBack = { route = Route.Settings })

                    Route.Payslip -> PayslipScreen(
                        appResult = result,
                        state = payslipState,
                        calcError = calcError,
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
            if (showsTabs(route)) BottomTabs(route) { route = it }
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
    val index = tabs.indexOfFirst { it.first == route }.coerceAtLeast(0)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    // Keep the label optically constant when the system font grows; 14 sp at 1.0, floor 11 sp at 1.3.
    val labelSize = (14f / fontScale).coerceIn(11f, 14f).sp
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .background(cream)
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .drawBehind {
                drawLine(Paper.Border, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 2.dp.toPx())
            },
    ) {
        val cell = maxWidth / tabs.size
        val islandX by animateDpAsState(
            targetValue = cell * index,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "island",
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .background(paperBg, CellShape)
                .border(2.dp, Paper.Border, CellShape),
        )
        Box(
            Modifier
                .offset(x = islandX)
                .width(cell)
                .height(46.dp)
                .background(terraInk, CellShape),
        )
        Row(Modifier.fillMaxWidth().height(46.dp)) {
            tabs.forEachIndexed { i, (tabRoute, labelRes) ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onRoute(tabRoute) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(labelRes),
                        color = if (i == index) Paper.OnAccent else ink,
                        fontSize = labelSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
            }
        }
    }
}
