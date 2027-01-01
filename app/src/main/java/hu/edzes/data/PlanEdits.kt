package hu.edzes.data

import android.content.Context
import androidx.core.content.edit
import hu.edzes.dao
import hu.edzes.model.Moved
import hu.edzes.prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** A terv telefonon jóváhagyott módosításai; az aznapiak a legutóbbitól visszafelé visszavonhatók. */
object PlanEdits {
    @Serializable data class Edit(val text: String, val day: Long, val moves: List<Moved>)
    val changed = MutableStateFlow(0)

    fun load(ctx: Context): List<Edit> = runCatching { Json.decodeFromString<List<Edit>>(ctx.prefs.getString("plan_edits", "[]")!!) }.getOrDefault(emptyList())
        .filter { it.day == LocalDate.now().toEpochDay() }

    private fun save(ctx: Context, edits: List<Edit>) { ctx.prefs.edit { putString("plan_edits", Json.encodeToString(edits)) }; changed.value++ }

    suspend fun apply(ctx: Context, text: String, moves: List<Moved>) {
        moves.forEach { ctx.dao.update(it.after) }
        save(ctx, load(ctx) + Edit(text, LocalDate.now().toEpochDay(), moves))
    }

    /** Ami azóta elkészült vagy megint megváltozott, ahhoz nem nyúl; hamis, ha volt ilyen. */
    suspend fun undo(ctx: Context): Boolean {
        val last = load(ctx).lastOrNull() ?: return true
        val (same, other) = last.moves.partition { ctx.dao.plannedById(it.after.id) == it.after }
        same.forEach { ctx.dao.update(it.before) }
        save(ctx, load(ctx).dropLast(1))
        return other.isEmpty()
    }
}
