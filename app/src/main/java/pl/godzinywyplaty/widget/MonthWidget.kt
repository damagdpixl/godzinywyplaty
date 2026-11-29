package pl.godzinywyplaty.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import pl.godzinywyplaty.MainActivity
import pl.godzinywyplaty.R
import pl.godzinywyplaty.core.Calc
import pl.godzinywyplaty.core.Money
import pl.godzinywyplaty.data.Repo
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Home-screen sticker: this month's netto, read straight from the same stores the app writes. */
class MonthWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, buildViews(context))
        scheduleMidnight(context)
    }

    override fun onEnabled(context: Context) = scheduleMidnight(context)

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(midnight(context))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != Intent.ACTION_DATE_CHANGED) return
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, MonthWidget::class.java))
        if (ids.isNotEmpty()) onUpdate(context, manager, ids)
    }

    private fun buildViews(context: Context): RemoteViews {
        val month = YearMonth.now()
        val repo = Repo.get(context)
        val result = runCatching {
            Calc.month(
                month.year,
                month.monthValue,
                repo.shifts.value,
                repo.settings.value,
                repo.additionsFor(month),
            )
        }.getOrNull()
        val name = month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())
        return RemoteViews(context.packageName, R.layout.widget_month).apply {
            setTextViewText(R.id.w_month, context.getString(R.string.w_month, name, month.year))
            setTextViewText(R.id.w_amount, Money.zl(result?.netto ?: "0.00"))
            setOnClickPendingIntent(
                R.id.w_root,
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        }
    }

    private fun scheduleMidnight(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        // shortcut: inexact (no exact-alarm permission) — a late tick only delays the widget
        val midnight = LocalDate.now().plusDays(1)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.set(AlarmManager.RTC, midnight, midnight(context))
    }

    private fun midnight(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        2,
        Intent(context, MonthWidget::class.java).setAction(Intent.ACTION_DATE_CHANGED),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
