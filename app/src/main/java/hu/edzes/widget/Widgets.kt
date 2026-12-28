package hu.edzes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import hu.edzes.MainActivity
import hu.edzes.R
import hu.edzes.app
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.model.DAY_LETTERS
import hu.edzes.model.dayOfMs
import hu.edzes.model.monday
import hu.edzes.model.summary
import hu.edzes.model.weekSummary
import hu.edzes.ui.fmtClock
import hu.edzes.ui.fmtDay
import hu.edzes.ui.fmtKm
import hu.edzes.ui.sportIcon
import hu.edzes.ui.workout
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Mai (vagy a következő) edzés, indítógombbal. */
class TodayWidget : BaseWidget()
/** A hét napjai és összesítője. */
class WeekWidget : BaseWidget()
/** Szabad edzés indítása egy koppintással. */
class QuickWidget : BaseWidget()

/** Az óránkénti frissítés (napváltás) és a kihelyezés is ide fut be. */
abstract class BaseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        context.app.scope.launch { try { Widgets.update(context) } finally { pending.finish() } }
    }
}

object Widgets {
    suspend fun update(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx) ?: return
        fun ids(type: Class<*>) = manager.getAppWidgetIds(ComponentName(ctx, type))
        val today = LocalDate.now()
        if (ids(TodayWidget::class.java).isNotEmpty() || ids(WeekWidget::class.java).isNotEmpty()) {
            val planned = ctx.dao.allPlanned()
            val activities = ctx.dao.activitiesSince(today.monday().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
            manager.updateAppWidget(ids(TodayWidget::class.java), today(ctx, planned, activities, today))
            manager.updateAppWidget(ids(WeekWidget::class.java), week(ctx, planned, activities, today))
        }
        manager.updateAppWidget(ids(QuickWidget::class.java), quick(ctx))
    }

    fun today(ctx: Context, planned: List<Planned>, activities: List<Activity>, today: LocalDate): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_today)
        v.setOnClickPendingIntent(R.id.root, open(ctx))
        val todays = planned.filter { it.date == today.toEpochDay() }
        val p = todays.firstOrNull { it.status == PLANNED }
            ?: todays.firstOrNull { it.status == DONE }
            ?: planned.filter { it.date > today.toEpochDay() && it.status == PLANNED }.minByOrNull { it.date }
        if (p == null) {
            badge(ctx, v, "other", false)
            text(v, "Edzés", "Nincs beírt edzés", "Koppints az app megnyitásához")
            v.setViewVisibility(R.id.start, View.GONE)
            return v
        }
        val done = p.status == DONE
        val date = LocalDate.ofEpochDay(p.date)
        badge(ctx, v, p.sport, done)
        val result = activities.firstOrNull { it.id == p.activityId }
        text(
            v,
            when { done -> "Mára kész"; date == today -> "Mai edzés"; date == today.plusDays(1) -> "Holnap"; else -> fmtDay(date) },
            p.title,
            if (done && result != null) listOfNotNull(result.distanceM?.let(::fmtKm), fmtClock(result.durationS.toLong())).joinToString(" · ")
            else p.workout().summary().joinToString(" · "),
        )
        val startable = !done && date == today
        v.setViewVisibility(R.id.start, if (startable) View.VISIBLE else View.GONE)
        if (startable) {
            tint(ctx, v, R.id.start_bg, sportColorRes(p.sport))
            v.setOnClickPendingIntent(R.id.start, start(ctx, "planned:${p.id}"))
        }
        return v
    }

    fun week(ctx: Context, planned: List<Planned>, activities: List<Activity>, today: LocalDate): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_week)
        val week = weekSummary(planned, activities, today)
        v.setOnClickPendingIntent(R.id.root, open(ctx))
        v.setTextViewText(R.id.progress, week.progress)
        v.setTextViewText(R.id.totals, week.totals)
        v.removeAllViews(R.id.days)
        week.days.forEachIndexed { i, d ->
            val cell = RemoteViews(ctx.packageName, R.layout.widget_cell)
            cell.setTextViewText(R.id.label, DAY_LETTERS[i])
            if (i == today.dayOfWeek.value - 1) cell.setTextColor(R.id.label, ctx.getColor(R.color.sport_run))
            if (d.sport != null) badge(ctx, cell, d.sport, d.done)
            else { cell.setViewVisibility(R.id.icon, View.INVISIBLE); tint(ctx, cell, R.id.icon_bg, R.color.widget_muted); cell.setInt(R.id.icon_bg, "setImageAlpha", 30) }
            v.addView(R.id.days, cell)
        }
        return v
    }

    fun quick(ctx: Context): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_quick)
        v.removeAllViews(R.id.days)
        for ((sport, label) in listOf("run" to "Futás", "bike" to "Bringa", "indoor" to "Beltéri", "swim" to "Úszás", "strength" to "Súlyzós")) {
            val cell = RemoteViews(ctx.packageName, R.layout.widget_cell_large)
            cell.setTextViewText(R.id.label, label)
            badge(ctx, cell, sport, true)
            cell.setOnClickPendingIntent(R.id.root, start(ctx, "sport:$sport"))
            v.addView(R.id.days, cell)
        }
        return v
    }

    private fun text(v: RemoteViews, label: String, title: String, sub: String) {
        v.setTextViewText(R.id.label, label)
        v.setTextViewText(R.id.title, title)
        v.setTextViewText(R.id.sub, sub)
        v.setViewVisibility(R.id.sub, if (sub.isEmpty()) View.GONE else View.VISIBLE)
    }

    /** Sportikon körben; filled: teli (elvégzett vagy indítható). */
    private fun badge(ctx: Context, v: RemoteViews, sport: String, filled: Boolean) {
        v.setImageViewResource(R.id.icon, sportIcon(sport))
        tint(ctx, v, R.id.icon_bg, sportColorRes(sport))
        v.setInt(R.id.icon_bg, "setImageAlpha", if (filled) 255 else 45)
        tint(ctx, v, R.id.icon, if (filled) R.color.widget_bg else sportColorRes(sport))
    }

    /** Android 12-től a kezdőképernyő maga oldja fel a színt, így sötét módra váltáskor is jó marad. */
    private fun tint(ctx: Context, v: RemoteViews, id: Int, color: Int) =
        if (Build.VERSION.SDK_INT >= 31) v.setColor(id, "setColorFilter", color) else v.setInt(id, "setColorFilter", ctx.getColor(color))

    private fun sportColorRes(sport: String) = when (sport) {
        "run" -> R.color.sport_run; "bike" -> R.color.sport_bike; "indoor" -> R.color.sport_indoor; "swim" -> R.color.sport_swim; "strength" -> R.color.sport_strength
        "football" -> R.color.sport_football; "walk" -> R.color.sport_walk; "hiit" -> R.color.sport_hiit; else -> R.color.sport_other
    }

    private fun open(ctx: Context) =
        PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun start(ctx: Context, what: String) = PendingIntent.getActivity(
        ctx, what.hashCode(), Intent(ctx, MainActivity::class.java).setAction(MainActivity.START).putExtra(MainActivity.START, what),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
