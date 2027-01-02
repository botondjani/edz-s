package hu.edzes.data

import android.content.Context
import androidx.core.content.edit
import hu.edzes.model.HOME_STRENGTH
import hu.edzes.model.Step
import hu.edzes.model.Tour
import hu.edzes.model.Workout
import hu.edzes.model.buildTour
import hu.edzes.model.parseGpx
import hu.edzes.prefs
import hu.edzes.sync.TrackPoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Elmentett, bármikor indítható edzések (pl. intervall sablonok). */
object Templates {
    fun load(ctx: Context): List<Workout> {
        val saved = runCatching { Json.decodeFromString<List<Workout>>(ctx.prefs.getString("templates", "[]")!!) }.getOrDefault(emptyList())
        if (ctx.prefs.getBoolean("home_strength", false)) return saved
        // Az otthoni erősítő edzések egyszer kerülnek be; utána ugyanúgy törölhetők, mint a többi.
        ctx.prefs.edit { putBoolean("home_strength", true) }
        return (saved + HOME_STRENGTH).also { save(ctx, it) }
    }

    fun save(ctx: Context, list: List<Workout>) = ctx.prefs.edit { putString("templates", Json.encodeToString(list)) }
}

/** Az appban rögzített GPS útvonalak: edzésenként egy CSV (idő, szélesség, hosszúság, magasság, pulzus). */
object Tracks {
    private fun file(ctx: Context, activityId: Long) = File(ctx.filesDir, "tracks/$activityId.csv")

    fun write(ctx: Context, activityId: Long, points: List<TrackPoint>) {
        if (points.isEmpty()) return
        val f = file(ctx, activityId)
        f.parentFile!!.mkdirs()
        f.writeText(points.joinToString("\n", transform = ::line))
    }

    fun read(ctx: Context, activityId: Long): List<TrackPoint> {
        val f = file(ctx, activityId)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull(::parse)
    }

    fun exists(ctx: Context, activityId: Long) = file(ctx, activityId).exists()

    fun line(p: TrackPoint) = "${p.timeMs},${p.lat ?: ""},${p.lon ?: ""},${p.altM ?: ""},${p.hr ?: ""}"

    /** null, ha a sor csonka (írás közben szakadt meg). */
    fun parse(line: String): TrackPoint? {
        val p = line.split(',')
        if (p.size != 5) return null
        return TrackPoint(p[0].toLongOrNull() ?: return null, p[1].toDoubleOrNull(), p[2].toDoubleOrNull(), p[3].toDoubleOrNull(), p[4].toIntOrNull())
    }

    fun delete(ctx: Context, activityId: Long) { file(ctx, activityId).delete() }
}

/** Virtuális túrák a görgőhöz, túránként egy fájlban, a megtett távval együtt: több is futhat párhuzamosan. */
object Tours {
    private fun dir(ctx: Context) = File(ctx.filesDir, "tours").apply { mkdirs() }

    fun all(ctx: Context): List<Tour> = dir(ctx).listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { load(ctx, it.nameWithoutExtension) }.sortedBy { it.name }
    fun load(ctx: Context, id: String): Tour? = runCatching { Json.decodeFromString<Tour>(dir(ctx).resolve("$id.json").readText()) }.getOrNull()
    fun save(ctx: Context, t: Tour) {
        val tmp = dir(ctx).resolve("${t.id}.tmp")
        tmp.writeText(Json.encodeToString(t))
        tmp.renameTo(dir(ctx).resolve("${t.id}.json"))
    }
    fun delete(ctx: Context, id: String) { dir(ctx).resolve("$id.json").delete() }

    /** Pár kész útvonal az első megnyitáskor; utána ugyanúgy törölhetők, mint a többi. */
    fun addSamples(ctx: Context) {
        if (ctx.prefs.getBoolean("sample_tours", false)) return
        for (file in ctx.assets.list("tours").orEmpty()) {
            val (name, points) = ctx.assets.open("tours/$file").use { parseGpx(it) }
            buildTour("minta-" + file.removeSuffix(".gpx"), name ?: file, points)?.let { save(ctx, it) }
        }
        ctx.prefs.edit { putBoolean("sample_tours", true) }
    }

    /** Ennyit haladtunk; a végére érve a túra teljesítve, és legközelebb elölről indul. */
    fun advance(ctx: Context, t: Tour, meters: Double) {
        val done = t.doneM + meters
        save(ctx, if (done >= t.lengthM - 1) t.copy(doneM = 0.0, finished = t.finished + 1) else t.copy(doneM = done))
    }
}

/** A folyamatban lévő edzés állapota, amiből összeomlás vagy lemerülés után folytatható. */
@Serializable
data class Session(
    val workout: Workout, val plannedId: Long?, val startMs: Long, val savedMs: Long,
    val steps: List<Step>, val index: Int, val stepMs: Long, val totalMs: Long, val stepDistM: Double, val stepStartMs: Long,
    val totalDistM: Double, val gps: Boolean, val log: List<SetLog>,
    val splits: List<Int>, val splitsMs: Long, val splitEnds: List<Long>,
    val gearShift: Int = 0,             // görgőn: könnyebb / nehezebb az ajánlottnál
    val estimated: Boolean = false,     // a táv becslés
    val reached: Boolean = false,       // a terv megvolt, már azon túl jár
)

/** Edzés közben 10 mp-enként lemezre írjuk az állapotot; a pontokat és a pulzusmintákat hozzáfűzzük. */
object Sessions {
    private fun file(ctx: Context, name: String) = File(ctx.filesDir, "session").apply { mkdirs() }.resolve(name)

    fun save(ctx: Context, s: Session, points: List<TrackPoint>, hr: List<TrackPoint>) {
        if (points.isNotEmpty()) file(ctx, "track.csv").appendText(points.joinToString("") { Tracks.line(it) + "\n" })
        if (hr.isNotEmpty()) file(ctx, "hr.csv").appendText(hr.joinToString("") { Tracks.line(it) + "\n" })
        // Előbb melléírjuk, aztán cseréljük: félbeszakadt írásnál a régi állapot megmarad.
        val tmp = file(ctx, "state.tmp")
        tmp.writeText(Json.encodeToString(s))
        tmp.renameTo(file(ctx, "state.json"))
    }

    fun load(ctx: Context): Session? = runCatching { Json.decodeFromString<Session>(file(ctx, "state.json").readText()) }.getOrNull()
    fun points(ctx: Context) = read(ctx, "track.csv")
    fun heartRates(ctx: Context) = read(ctx, "hr.csv")
    private fun read(ctx: Context, name: String) = file(ctx, name).takeIf { it.exists() }?.readLines().orEmpty().mapNotNull(Tracks::parse)

    fun clear(ctx: Context) { File(ctx.filesDir, "session").deleteRecursively() }
}
