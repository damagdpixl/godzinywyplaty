package pl.godzinywyplaty

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import pl.godzinywyplaty.widget.MonthWidget

/** Per-app language (Android 13+). "system" clears the override and follows the phone. */
object AppLocale {

    private val supported = setOf("pl", "en", "uk", "ru")

    fun apply(context: Context, tag: String) {
        val manager = context.getSystemService(LocaleManager::class.java) ?: return
        val locales = if (tag in supported) LocaleList.forLanguageTags(tag) else LocaleList.getEmptyLocaleList()
        if (manager.applicationLocales != locales) {
            manager.applicationLocales = locales
            // The widget paints its own month caption; repaint it in the new language.
            MonthWidget.refresh(context)
        }
    }
}
