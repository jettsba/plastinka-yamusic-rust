package ru.plastinka.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Цвета обложки `0xRRGGBB`. `null` внутри — посчитано, но цвета нет (серая или прозрачная). */
private data class CoverRgb(val average: Int?, val dominant: Int?)

/**
 * Цвета обложки: средний (для PiP) и преобладающий (VibeColorizer, как `dominant_rgb` на
 * десктопе). Обложку грузит уже подключённый Coil (обычный кэш обложек), оба цвета считаются
 * по одной уменьшенной копии и хранятся в памяти вместе; на диск ничего не пишется.
 */
object CoverColors {
    /** Сторона уменьшенной копии, по которой считаем цвета. */
    private const val SAMPLE = 32
    private const val CACHE_SIZE = 256

    private val cache = LruCache<String, CoverRgb>(CACHE_SIZE)

    /** Уже посчитанный средний цвет или `null`. */
    fun cached(url: String): Int? = cache.get(url)?.average

    /** Уже посчитанный преобладающий цвет или `null`. */
    fun cachedDominant(url: String): Int? = cache.get(url)?.dominant

    /** Средний цвет обложки; `null`, если обложка не загрузилась. */
    suspend fun average(context: Context, url: String): Int? = load(context, url)?.average

    /** Преобладающий цвет обложки; `null` — обложка серая или не загрузилась. */
    suspend fun dominant(context: Context, url: String): Int? = load(context, url)?.dominant

    /** `null` — обложка не загрузилась: такой результат не запоминаем, чтобы спросить снова. */
    private suspend fun load(context: Context, url: String): CoverRgb? {
        cache.get(url)?.let { return it }
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(SAMPLE)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
        val source = (result.drawable as? BitmapDrawable)?.bitmap ?: return null
        val colors = withContext(Dispatchers.Default) { colorsOf(source) }
        cache.put(url, colors)
        return colors
    }

    private fun colorsOf(source: Bitmap): CoverRgb {
        val small = Bitmap.createScaledBitmap(source, SAMPLE, SAMPLE, true)
        val pixels = IntArray(SAMPLE * SAMPLE)
        small.getPixels(pixels, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE)
        if (small !== source) small.recycle()
        return CoverRgb(Vibe.averageRgb(pixels), Vibe.dominantRgb(pixels))
    }
}

/** Средний цвет обложки по ссылке; `null` — ссылки нет, ещё считается или не вышло. */
@Composable
fun rememberCoverColor(url: String?): State<Int?> {
    val context = LocalContext.current
    // Состояние живёт между перерисовками; при смене ссылки цвет считается заново.
    val state = remember { mutableStateOf(url?.let(CoverColors::cached)) }
    LaunchedEffect(url) {
        state.value = if (url == null) null else CoverColors.average(context, url)
    }
    return state
}

/** Преобладающий цвет обложки по ссылке; `null` — ссылки нет, ещё считается, серая или не вышло. */
@Composable
fun rememberCoverDominant(url: String?): State<Int?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(url?.let(CoverColors::cachedDominant)) }
    LaunchedEffect(url) {
        state.value = if (url == null) null else CoverColors.dominant(context, url)
    }
    return state
}
