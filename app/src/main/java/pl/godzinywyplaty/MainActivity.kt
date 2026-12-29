package pl.godzinywyplaty

import android.content.res.Configuration
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.data.Repo
import pl.godzinywyplaty.notify.Reminder
import pl.godzinywyplaty.ui.screens.AppNav
import pl.godzinywyplaty.ui.theme.DarkPaper
import pl.godzinywyplaty.ui.theme.LightPaper
import pl.godzinywyplaty.ui.theme.LocalReduceMotion
import pl.godzinywyplaty.ui.theme.Paper
import pl.godzinywyplaty.ui.theme.PaperBackground
import pl.godzinywyplaty.ui.theme.PaperTheme
import java.time.YearMonth

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = Repo.get(applicationContext)
        AppLocale.apply(this, repo.settings.value.appLanguage)
        Reminder.ensureScheduled(this)
        // minSdk 33 + targetSdk 34: POST_NOTIFICATIONS is runtime-only; without this prompt the 19:30 reminder receiver always returns early.
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }

        // Seed the palette before the first frame: a dark cold start must not flash light.
        val coldDark = resolveDark(repo.settings.value.themeMode, nightMode())
        Paper.applyPalette(if (coldDark) DarkPaper else LightPaper)
        applySystemBars(coldDark)

        setContent {
            val shifts by repo.shifts.collectAsState()
            val settings by repo.settings.collectAsState()
            val additionsMap by repo.additions.collectAsState()
            val clock = remember { DayClock() }
            val today by clock.today.collectAsState()
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) clock.refresh()
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            val month = YearMonth.from(today)
            val additions = additionsMap[month.toString()] ?: MonthAdditions()
            val animationsOff = remember {
                Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            }
            val dark = resolveDark(settings.themeMode, isSystemInDarkTheme())
            LaunchedEffect(dark) { applySystemBars(dark) }

            CompositionLocalProvider(LocalReduceMotion provides (settings.reduceMotion || animationsOff)) {
                PaperTheme(darkTheme = dark) {
                    PaperBackground {
                        AppNav(
                            shifts = shifts,
                            settings = settings,
                            month = month,
                            today = today,
                            additions = additions,
                            onAddShift = repo::saveShift,
                            onAddShifts = { repo.saveShifts(it) },
                            onSaveSettings = { s ->
                                repo.saveSettings(s)
                                AppLocale.apply(this@MainActivity, s.appLanguage)
                            },
                            onDeleteShift = repo::deleteShift,
                        )
                    }
                }
            }
        }
    }

    private fun resolveDark(mode: String, systemDark: Boolean): Boolean = when (mode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }

    private fun nightMode(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** Runtime bars, not values-night: they must follow the app's own override, not the system's. */
    private fun applySystemBars(dark: Boolean) {
        val bg = (if (dark) DarkPaper else LightPaper).cream.toArgb()
        window.statusBarColor = bg
        window.navigationBarColor = bg
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
