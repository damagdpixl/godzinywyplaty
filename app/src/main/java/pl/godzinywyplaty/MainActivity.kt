package pl.godzinywyplaty

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONObject
import pl.godzinywyplaty.core.MonthAdditions
import pl.godzinywyplaty.data.Repo
import pl.godzinywyplaty.data.SETTINGS_PAYLOAD_KEY
import pl.godzinywyplaty.data.SETTINGS_PREFS
import pl.godzinywyplaty.data.SettingsWriter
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
        // values-night follows the system uiMode only; apply the stored override theme before
        // the window exists so an in-app dark/light choice does not flash the opposite background.
        val payload = runCatching {
            getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE).getString(SETTINGS_PAYLOAD_KEY, null)
        }.getOrNull()
        val coldDark = resolveDark(storedThemeMode(payload), nightMode())
        setTheme(if (coldDark) R.style.Theme_App_Dark else R.style.Theme_App_Light)
        super.onCreate(savedInstanceState)
        val repo = Repo.get(applicationContext)
        AppLocale.apply(this, repo.settings.value.appLanguage)
        Reminder.ensureScheduled(this)
        // minSdk 33 + targetSdk 34: POST_NOTIFICATIONS is runtime-only; without this prompt the 19:30 reminder receiver always returns early.
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }

        // Seed the palette before the first frame: a dark cold start must not flash light.
        Paper.applyPalette(if (coldDark) DarkPaper else LightPaper)
        applySystemBars(coldDark)
        val writer = settingsWriter(repo, applicationContext)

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
                            onSaveSettings = writer::submit,
                            onDeleteShift = repo::deleteShift,
                        )
                    }
                }
            }
        }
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

    private companion object {
        @Volatile
        private var writer: SettingsWriter? = null

        /** One process-wide writer, so fsync writes stay ordered across rotations and off Main. */
        fun settingsWriter(repo: Repo, app: Context): SettingsWriter =
            writer ?: synchronized(this) {
                writer ?: SettingsWriter(
                    initial = repo.settings.value,
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                    save = repo::saveSettings,
                    current = { repo.settings.value },
                    onSaved = { s ->
                        // LocaleManager must run on Main, and only after the write reached disk.
                        Handler(Looper.getMainLooper()).post { AppLocale.apply(app, s.appLanguage) }
                    },
                ).also { writer = it }
            }
    }
}

/** Dark mode for a stored themeMode against the system uiMode; "auto"/unknown follow the system. */
internal fun resolveDark(mode: String, systemDark: Boolean): Boolean = when (mode) {
    "dark" -> true
    "light" -> false
    else -> systemDark
}

/** Reads themeMode straight from the stored payload; safe before super.onCreate (no full decode). */
internal fun storedThemeMode(payload: String?): String =
    runCatching { payload?.let { JSONObject(it).optString("themeMode", "auto") } }.getOrNull()
        ?.takeIf { it.isNotEmpty() } ?: "auto"
