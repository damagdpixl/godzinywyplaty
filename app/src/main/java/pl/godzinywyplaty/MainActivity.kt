package pl.godzinywyplaty

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import pl.godzinywyplaty.data.Repo
import pl.godzinywyplaty.notify.Reminder
import pl.godzinywyplaty.ui.screens.AppNav
import pl.godzinywyplaty.ui.theme.LocalReduceMotion
import pl.godzinywyplaty.ui.theme.PaperBackground
import pl.godzinywyplaty.ui.theme.PaperTheme
import java.time.YearMonth

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = Repo(applicationContext)
        AppLocale.apply(this, repo.settings.value.appLanguage)
        Reminder.ensureScheduled(this)

        setContent {
            val shifts by repo.shifts.collectAsState()
            val settings by repo.settings.collectAsState()
            val month = remember { YearMonth.now() }
            val additions = remember(shifts, month) { repo.additionsFor(month) }
            val animationsOff = remember {
                Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            }

            CompositionLocalProvider(LocalReduceMotion provides (settings.reduceMotion || animationsOff)) {
                PaperTheme {
                    PaperBackground {
                        AppNav(
                            shifts = shifts,
                            settings = settings,
                            month = month,
                            additions = additions,
                            onAddShift = repo::saveShift,
                            onSaveAdditions = { repo.saveAdditions(month, it) },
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
}
