package hu.edzes.data

import android.content.Context
import androidx.core.content.edit
import hu.edzes.model.Best
import hu.edzes.model.Race
import hu.edzes.prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId

/** Teendő határidővel (pl. nevezés). */
@Serializable data class Todo(val date: String, val title: String) { val day: LocalDate get() = LocalDate.parse(date); val key get() = "$date|$title" }

/** Régi legjobb eredmény, amihez a telefonon már nincs edzés. amount: másodperc vagy méter, mint a Best-ben. */
@Serializable data class KnownBest(val group: String, val label: String, val value: String, val amount: Double, val date: String, val note: String? = null)

/** Személyes beállítófájl: csak a telefonon tárolódik, a nyilvános kódban és az APK-ban nincs benne. */
@Serializable
data class Profile(
    val edzesProfil: Int, val name: String? = null, val maxHr: Int? = null, val roller: Boolean? = null,
    val race: Race? = null, val todos: List<Todo> = emptyList(), val bests: List<KnownBest> = emptyList(),
)

object Profiles {
    val changed = MutableStateFlow(0)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(ctx: Context): Profile? = ctx.prefs.getString("profile", null)?.let { runCatching { json.decodeFromString<Profile>(it) }.getOrNull() }

    /** Hibás fájlnál kivételt dob, és semmit nem változtat. A táblázatból jövő versenyt nem írja felül. */
    fun import(ctx: Context, text: String): Profile {
        val p = json.decodeFromString<Profile>(text)
        p.todos.forEach { it.day }; p.bests.forEach { LocalDate.parse(it.date); require(it.group == "Futás" || it.group == "Táv") }; p.race?.let { it.day; require(it.legsKm.size == 3) }
        ctx.prefs.edit {
            putString("profile", text)
            p.name?.let { putString("sheet_name", it) }
            p.maxHr?.takeIf { it in 100..230 }?.let { putInt("max_hr", it) }
            p.roller?.let { putBoolean("roller", it) }
        }
        if (p.race != null && Races.load(ctx)?.sheet != true) Races.save(ctx, p.race)
        changed.value++
        return p
    }

    fun todos(ctx: Context): List<Todo> = ctx.prefs.getStringSet("todos_done", emptySet())!!.let { done -> load(ctx)?.todos.orEmpty().filter { it.key !in done }.sortedBy { it.date } }

    fun finish(ctx: Context, todo: Todo) {
        ctx.prefs.edit { putStringSet("todos_done", ctx.prefs.getStringSet("todos_done", emptySet())!! + todo.key) }
        changed.value++
    }

    fun bests(ctx: Context): List<Best> = load(ctx)?.bests.orEmpty().map {
        Best(it.group, it.label, it.value, KNOWN, LocalDate.parse(it.date).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), it.note, it.amount)
    }
    const val KNOWN = -1L
}
