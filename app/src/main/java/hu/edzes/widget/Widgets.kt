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
import hu.edzes.data.Races
import hu.edzes.model.Health
import hu.edzes.model.Race
import hu.edzes.model.Vital
import hu.edzes.model.countdown
import hu.edzes.model.monthLanes
import hu.edzes.prefs
import hu.edzes.roller
import hu.edzes.ui.fmtHours
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt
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

/** Mennyi van a versenyig, és a havi cél három sávja. */
class RaceWidget : BaseWidget()
/** Csak a visszaszámlálás, kicsiben. */
class CountdownWidget : BaseWidget()
/** A mai alvás és életjelek. */
class HealthWidget : BaseWidget()

/** Az óránkénti frissítés (napváltás) és a kihelyezés is ide fut be. */
abstract class BaseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        context.app.scope.launch { try { Widgets.update(context) } finally { pending.finish() } }
    }
}

/** A mai értékek a widgethez. Az app és a háttérszinkron menti el, a widget maga nem olvas a Health Connectből. */
@Serializable
data class HealthDay(val day: String, val sleepS: Int? = null, val score: Int? = null, val hr: Int? = null, val hrv: Int? = null) {
    companion object {
        fun of(h: Health, today: LocalDate): HealthDay {
            fun vital(v: Vital) = h.vitals[v]?.lastOrNull { it.day == today }?.value?.roundToInt()
            val night = h.nights.lastOrNull { it.day == today }
            return HealthDay(today.toString(), night?.asleepS, night?.score, vital(Vital.RESTING_HR), vital(Vital.HRV))
        }

        fun save(ctx: Context, h: Health) {
            ctx.prefs.edit { putString("health_day", Json.encodeToString(of(h, LocalDate.now()))) }
            ctx.app.scope.launch { Widgets.update(ctx) }
        }

        fun load(ctx: Context) = ctx.prefs.getString("health_day", null)?.let { runCatching { Json.decodeFromString<HealthDay>(it) }.getOrNull() }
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
        val race = Races.load(ctx)?.race
        manager.updateAppWidget(ids(CountdownWidget::class.java), countdown(ctx, race, today))
        manager.updateAppWidget(ids(HealthWidget::class.java), health(ctx, HealthDay.load(ctx), today))
        if (ids(RaceWidget::class.java).isNotEmpty())
            manager.updateAppWidget(ids(RaceWidget::class.java), race(ctx, race, ctx.dao.activitiesSince(today.withDayOfMonth(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()), today))
    }

    fun race(ctx: Context, race: Race?, activities: List<Activity>, today: LocalDate): RemoteViews {
        val left = race?.let { countdown(it.day, today) } ?: return countdown(ctx, null, today)
        val v = RemoteViews(ctx.packageName, R.layout.widget_race)
        v.setOnClickPendingIntent(R.id.root, open(ctx))
        v.setTextViewText(R.id.number, left.first)
        v.setTextViewText(R.id.unit, left.second)
        v.setTextViewText(R.id.title, race.name)
        val rows = listOf(Triple(R.id.swim, R.id.swim_goal, R.id.swim_bar), Triple(R.id.bike, R.id.bike_goal, R.id.bike_bar), Triple(R.id.run, R.id.run_goal, R.id.run_bar))
        monthLanes(race, activities, today).zip(rows) { lane, (text, goal, bar) ->
            v.setTextViewText(text, lane.amount(lane.done))
            v.setTextViewText(goal, if (lane.goal > 0) "/ ${lane.amount(lane.goal)}${lane.unit()}" else lane.unit().trim())
            v.setProgressBar(bar, 100, (lane.share * 100).roundToInt(), false)
            v.setContentDescription(bar, "${lane.name} ${lane.text}")
        }
        return v
    }

    fun countdown(ctx: Context, race: Race?, today: LocalDate): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_countdown)
        v.setOnClickPendingIntent(R.id.root, open(ctx))
        val left = race?.let { countdown(it.day, today) }
        v.setViewVisibility(R.id.numbers, if (left == null) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.number, left?.first)
        v.setTextViewText(R.id.unit, left?.second)
        v.setTextViewText(R.id.title, if (left == null) "Add meg a versenyt" else race.name)
        return v
    }

    fun health(ctx: Context, day: HealthDay?, today: LocalDate): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_health)
        v.setOnClickPendingIntent(R.id.root, open(ctx))
        val now = day?.takeIf { it.day == today.toString() && (it.sleepS ?: it.hr ?: it.hrv) != null }
        v.setViewVisibility(R.id.days, if (now == null) View.GONE else View.VISIBLE)
        v.setViewVisibility(R.id.empty, if (now == null) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.sleep, now?.sleepS?.let(::fmtHours) ?: "–")
        v.setTextViewText(R.id.sleep_label, "alvás" + (now?.score?.let { ", $it pont" } ?: ""))
        v.setTextViewText(R.id.hr, now?.hr?.toString() ?: "–")
        v.setTextViewText(R.id.hrv, now?.hrv?.toString() ?: "–")
        return v
    }

    fun today(ctx: Context, planned: List<Planned>, activities: List<Activity>, today: LocalDate): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_today)
        // A kezdőképernyő a meglévő nézetet frissíti, ezért a teli szín után vissza is kell állni.
        fun colors(background: Int, text: Int, muted: Int) {
            tint(ctx, v, R.id.background, background)
            textColor(ctx, v, R.id.title, text)
            for (id in listOf(R.id.label, R.id.sub)) textColor(ctx, v, id, muted)
        }
        colors(R.color.widget_bg, R.color.widget_text, R.color.widget_muted)
        v.setOnClickPendingIntent(R.id.root, open(ctx))
        val todays = planned.filter { it.date == today.toEpochDay() }
        val p = todays.firstOrNull { it.status == PLANNED }
            ?: todays.firstOrNull { it.status == DONE }
            ?: planned.filter { it.date > today.toEpochDay() && it.status == PLANNED }.minByOrNull { it.date }
        if (p == null) {
            badge(ctx, v, "other", false)
            text(v, "Edzés", "Nincs beírt edzés", "")
            v.setViewVisibility(R.id.start, View.GONE)
            return v
        }
        val done = p.status == DONE
        val date = LocalDate.ofEpochDay(p.date)
        val startable = !done && date == today
        badge(ctx, v, p.sport, done)
        val result = activities.firstOrNull { it.id == p.activityId }
        text(
            v,
            when { done -> "Mára kész"; date == today -> "Mai edzés"; date == today.plusDays(1) -> "Holnap"; else -> fmtDay(date) },
            p.title,
            if (done && result != null) listOfNotNull(result.distanceM?.let(::fmtKm), fmtClock(result.durationS.toLong())).joinToString(" · ")
            else p.workout().summary().joinToString(" · "),
        )
        v.setViewVisibility(R.id.start, if (startable) View.VISIBLE else View.GONE)
        // A mai, még hátralévő edzés teli sportszínű, mint az appban.
        if (startable) {
            colors(sportColorRes(p.sport), R.color.on_sport, R.color.on_sport)
            tint(ctx, v, R.id.icon_bg, R.color.on_sport)
            v.setInt(R.id.icon_bg, "setImageAlpha", 255)
            tint(ctx, v, R.id.icon, sportColorRes(p.sport))
            tint(ctx, v, R.id.start_bg, R.color.on_sport)
            tint(ctx, v, R.id.start_icon, sportColorRes(p.sport))
            v.setOnClickPendingIntent(R.id.start, start(ctx, "planned:${p.id}"))
        }
        return v
    }

    fun week(ctx: Context, planned: List<Planned>, activities: List<Activity>, today: LocalDate): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_week)
        val week = weekSummary(planned, activities, today)
        v.setOnClickPendingIntent(R.id.root, open(ctx))
        v.setTextViewText(R.id.progress, week.progress)
        v.setTextViewText(R.id.totals, week.time)
        v.removeAllViews(R.id.days)
        week.days.forEachIndexed { i, d ->
            val cell = RemoteViews(ctx.packageName, R.layout.widget_cell)
            cell.setTextViewText(R.id.label, DAY_LETTERS[i])
            if (i == today.dayOfWeek.value - 1) textColor(ctx, cell, R.id.label, R.color.widget_primary)
            if (d.sport != null) badge(ctx, cell, d.sport, d.done)
            else { cell.setViewVisibility(R.id.icon, View.INVISIBLE); tint(ctx, cell, R.id.icon_bg, R.color.widget_muted); cell.setInt(R.id.icon_bg, "setImageAlpha", 30) }
            v.addView(R.id.days, cell)
        }
        return v
    }

    fun quick(ctx: Context): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_quick)
        v.removeAllViews(R.id.days)
        for ((sport, label) in listOf("run" to "Futás", "bike" to "Bringa", "swim" to "Úszás", "strength" to "Súlyzós", if (ctx.roller) "indoor" to "Görgő" else "football" to "Foci")) {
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
        tint(ctx, v, R.id.icon, if (filled) R.color.on_sport else sportColorRes(sport))
    }

    /** Android 12-től a kezdőképernyő maga oldja fel a színt, így sötét módra váltáskor is jó marad. */
    private fun tint(ctx: Context, v: RemoteViews, id: Int, color: Int) =
        if (Build.VERSION.SDK_INT >= 31) v.setColor(id, "setColorFilter", color) else v.setInt(id, "setColorFilter", ctx.getColor(color))

    private fun textColor(ctx: Context, v: RemoteViews, id: Int, color: Int) =
        if (Build.VERSION.SDK_INT >= 31) v.setColor(id, "setTextColor", color) else v.setTextColor(id, ctx.getColor(color))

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
