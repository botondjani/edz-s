package hu.edzes.data

import android.content.Context
import androidx.core.content.edit
import hu.edzes.model.Race
import hu.edzes.prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json

/** A verseny a telefonon elmentve: kézzel megadva, vagy a táblázatból (sheet), ekkor onnan frissül. */
object Races {
    class Saved(val race: Race, val sheet: Boolean)
    val changed = MutableStateFlow(0)

    fun load(ctx: Context): Saved? = ctx.prefs.getString("race", null)
        ?.let { runCatching { Saved(Json.decodeFromString<Race>(it).also { r -> r.day }, ctx.prefs.getBoolean("race_sheet", false)) }.getOrNull() }

    fun save(ctx: Context, race: Race?, sheet: Boolean = false) {
        ctx.prefs.edit { putString("race", race?.let { Json.encodeToString(it) }); putBoolean("race_sheet", sheet) }
        changed.value++
    }
}
