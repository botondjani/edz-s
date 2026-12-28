package hu.edzes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.Planned
import hu.edzes.model.Workout
import hu.edzes.widget.Widgets
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** A widgetek tartalma és képe, úgy felépítve, ahogy a kezdőképernyő teszi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val today = LocalDate.of(2026, 12, 30)

    private fun plan(id: Long, day: LocalDate, sport: String, title: String, target: String, activityId: Long? = null) = Planned(
        id, null, day.toEpochDay(), title, sport, Json.encodeToString(Workout(title, sport, target = target)), if (activityId != null) DONE else "PLANNED", activityId,
    )
    private val run = Activity(1, "app", "run", "Könnyű futás", today.minusDays(1).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), 3270, 8046.0)
    private val planned = listOf(
        plan(1, today.minusDays(1), "run", "Könnyű futás", "8 km", activityId = 1), plan(2, today, "run", "Résztávos futás", "6 × 400 m · Z4"),
        plan(3, today.plusDays(1), "swim", "Úszás", "1300 m"), plan(4, today.plusDays(3), "bike", "Tekerés", "40 perc · Z2"),
    )

    private fun render(name: String, views: RemoteViews, w: Int, h: Int): View {
        val parent = FrameLayout(ctx)
        val view = views.apply(ctx, parent)
        parent.addView(view)
        val d = ctx.resources.displayMetrics.density
        val (pw, ph) = (w * d).toInt() to (h * d).toInt()
        parent.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, pw, ph)
        val bitmap = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bitmap))
        File("build/outputs/roborazzi").mkdirs()
        File("build/outputs/roborazzi/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return parent
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()

    private fun all(suffix: String) {
        val v = render("widget-mai-$suffix", Widgets.today(ctx, planned, listOf(run), today), 350, 84)
        assertEquals(listOf("Mai edzés", "Résztávos futás", "6 × 400 m · Z4"), listOf(R.id.label, R.id.title, R.id.sub).map { v.text(it) })
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.start).visibility)
        // Tegnapi nézőpontból: kész, az eredménnyel, indítógomb nélkül.
        val done = render("widget-kesz-$suffix", Widgets.today(ctx, planned, listOf(run), today.minusDays(1)), 350, 84)
        assertEquals(listOf("Mára kész", "8,05 km · 54:30"), listOf(R.id.label, R.id.sub).map { done.text(it) })
        assertEquals(View.GONE, done.findViewById<View>(R.id.start).visibility)
        // Pihenőnap: a következő edzés látszik.
        val next = render("widget-kovetkezo-$suffix", Widgets.today(ctx, planned, listOf(run), today.plusDays(2)), 350, 84)
        assertEquals("Holnap" to "Tekerés", next.text(R.id.label) to next.text(R.id.title))
        val week = render("widget-het-$suffix", Widgets.week(ctx, planned, listOf(run), today), 350, 130)
        assertEquals("1/4 kész" to "54 p · futás 8,05 km", week.text(R.id.progress) to week.text(R.id.totals))
        render("widget-gyors-$suffix", Widgets.quick(ctx), 350, 92)
    }

    @Test @Config(sdk = [35], qualifiers = "hu-w411dp-h891dp-420dpi") fun vilagos() = all("vilagos")
    @Test @Config(sdk = [35], qualifiers = "hu-w411dp-h891dp-night-420dpi") fun sotet() = all("sotet")
}
