package hu.edzes.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import hu.edzes.model.Heat
import hu.edzes.model.fitMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** OpenStreetMap térképcsempék, a szabályzatuk szerint: saját User-Agent, helyi gyorsítótár, csak az éppen látható rész. */
object Tiles {
    private var client: OkHttpClient? = null

    /** Egy csempe képfájlja; null, ha nincs internet. (A tesztek lecserélik.) */
    var load: suspend (Context, Int, Int, Int) -> ByteArray? = ::download

    private suspend fun download(ctx: Context, zoom: Int, x: Int, y: Int): ByteArray? = withContext(Dispatchers.IO) {
        val http = client ?: OkHttpClient.Builder().cache(Cache(File(ctx.cacheDir, "terkep"), 50L shl 20)).build().also { client = it }
        val request = Request.Builder().url("https://tile.openstreetmap.org/$zoom/$x/$y.png").header("User-Agent", "hu.edzes Android app")
            // A már letöltött csempe egy hónapig jó, ne kelljen a hálózatra várni miatta.
            .cacheControl(CacheControl.Builder().maxStale(30, TimeUnit.DAYS).build()).build()
        try {
            http.newCall(request).execute().use { if (it.isSuccessful) it.body.bytes() else null }
        } catch (e: IOException) {
            null
        }
    }
}

/** Sötét módban a világos térkép fényerejét megfordítjuk, a színárnyalatok maradnak. */
private val DARK_MAP = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    0.49f, -1.22f, -0.12f, 0f, 217f,
    -0.36f, -0.37f, -0.12f, 0f, 217f,
    -0.36f, -1.22f, 0.73f, 0f, 217f,
    0f, 0f, 0f, 1f, 0f,
)))

/** A hőtérkép képe: a halvány narancstól a sötétvörösig, ahol keveset voltál, ott átlátszó. */
private fun Heat.image(): ImageBitmap {
    val colors = IntArray(values.size) { i ->
        val v = values[i]
        if (v < 0.03f) 0 else lerp(Color(0xFFFF9A3C), Color(0xFFA30019), v).copy(alpha = 0.25f + 0.6f * v).toArgb()
    }
    return Bitmap.createBitmap(colors, cols, rows, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/**
 * Az útvonal térképen, zöld rajt- és piros célponttal, vagy (ha van heat) hőtérkép. Internet nélkül a térkép marad csak ki.
 * marker: hol tartunk most; ends: látsszon-e a rajt és a cél (egy útvonal-részletnél nem).
 */
@Composable
fun RouteMap(
    points: List<Pair<Double, Double>>, line: Color, heat: Heat? = null, marker: Pair<Double, Double>? = null, ends: Boolean = true,
    modifier: Modifier = Modifier.height(300.dp),
) {
    if (points.size < 2) return
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    BoxWithConstraints(modifier.padding(vertical = 4.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)) {
        val w = constraints.maxWidth.toDouble()
        val h = constraints.maxHeight.toDouble()
        val density = LocalDensity.current.density
        val fit = remember(points, w, h) { fitMap(points, w, h, 28.0 * density, 160.0 * density, if (heat != null) 19 else 18) }
        val heatImage = remember(heat) { heat?.image() }
        val tiles = remember(fit) { mutableStateMapOf<Pair<Int, Int>, ImageBitmap>() }
        LaunchedEffect(fit) {
            fit.tiles(w, h).forEach { (x, y) ->
                launch {
                    val bytes = Tiles.load(ctx.applicationContext, fit.zoom, x, y) ?: return@launch
                    withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }?.let { tiles[x to y] = it.asImageBitmap() }
                }
            }
        }
        val casing = if (dark) Color.Black else Color.White
        Canvas(Modifier.fillMaxSize()) {
            tiles.forEach { (t, image) ->
                val (x, y) = t
                val from = IntOffset(fit.tileX(x).roundToInt(), fit.tileY(y).roundToInt())
                val to = IntOffset(fit.tileX(x + 1).roundToInt(), fit.tileY(y + 1).roundToInt())
                drawImage(image, dstOffset = from, dstSize = IntSize(to.x - from.x, to.y - from.y), colorFilter = if (dark) DARK_MAP else null)
            }
            fun at(p: Pair<Double, Double>) = Offset(fit.x(p.second).toFloat(), fit.y(p.first).toFloat())
            if (heat != null && heatImage != null) {
                val from = at(heat.north to heat.west)
                val to = at(heat.south to heat.east)
                drawImage(
                    heatImage, dstOffset = IntOffset(from.x.roundToInt(), from.y.roundToInt()),
                    dstSize = IntSize((to.x - from.x).roundToInt(), (to.y - from.y).roundToInt()), filterQuality = FilterQuality.Low,
                )
                return@Canvas
            }
            val path = Path()
            points.forEachIndexed { i, p -> at(p).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
            for ((color, width) in listOf(casing to 7.dp, line to 4.dp))
                drawPath(path, color, style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (ends) for ((p, color) in listOf(points.first() to Color(0xFF2E9E44), points.last() to Color(0xFFD32F2F))) {
                drawCircle(casing, 8.dp.toPx(), at(p))
                drawCircle(color, 6.dp.toPx(), at(p))
            }
            marker?.let {
                drawCircle(casing, 12.dp.toPx(), at(it))
                drawCircle(Color(0xFF1765C0), 9.dp.toPx(), at(it))
            }
        }
        Text(
            "© OpenStreetMap", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.align(Alignment.BottomEnd).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
                .clickable { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))) }
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
