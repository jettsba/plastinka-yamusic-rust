package ru.plastinka.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.delay
import ru.plastinka.playback.SpectrumHub

/** Кадр фона, мс: движение медленное, 30 кадров в секунду хватает. */
private const val FRAME_MS = 33L

/** Самый длинный шаг времени, с: после сна и подвисания фон продолжает с того же места. */
private const val MAX_STEP = 0.064f

/** Сколько нижних полос спектра дают пульс (басы), как на десктопе. */
private const val PULSE_BANDS = 16

/** Во сколько раз фон считается мельче экрана: он гладкий, разницы не видно, а работы вчетверо меньше. */
private const val DOWNSCALE = 2f

/** Время и пульс фона волны. Копятся только на видимых кадрах: после паузы скачка нет. */
@Stable
internal class WaveClock {
    var time by mutableFloatStateOf(0f)
        private set
    var pulse by mutableFloatStateOf(0f)
        private set

    fun advance(dt: Float, energy: Float) {
        val step = dt.coerceIn(0f, MAX_STEP)
        time += step
        pulse += (energy - pulse) * (1f - exp(-5f * step))
    }
}

/** Одни часы на приложение: вкладку закрыли и открыли — фон течёт с того же места. */
private val waveClock = WaveClock()

/** Громкость басов 0…1: среднее первых [PULSE_BANDS] полос. */
internal fun bassEnergy(levels: FloatArray): Float {
    val count = minOf(PULSE_BANDS, levels.size)
    if (count == 0) return 0f
    var sum = 0f
    for (i in 0 until count) sum += levels[i]
    return sum / count
}

/** Часы фона; идут, пока [moving] и экран на виду. */
@Composable
internal fun rememberWaveClock(moving: Boolean): WaveClock {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(moving, lifecycle) {
        if (!moving) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = System.nanoTime()
            while (true) {
                delay(FRAME_MS)
                val now = System.nanoTime()
                val energy = if (SpectrumHub.enabled) bassEnergy(SpectrumHub.levels) else 0f
                waveClock.advance((now - last) / 1_000_000_000f, energy)
                last = now
            }
        }
    }
    return waveClock
}

/**
 * Живой фон «Моей волны»: цвет течёт в верхней половине острова и уходит в его цвет за названием
 * и кнопками. Формула та же, что у `wave` в `src/ui/visualizer/surface.wgsl`. До Android 13
 * шейдеров нет: там плывут мягкие пятна того же цвета.
 */
@Composable
internal fun WaveBackdrop(color: Color, clock: WaveClock, modifier: Modifier = Modifier) {
    val base = Pl.surface1
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ShaderBackdrop(color, base, clock, modifier)
    } else {
        SpotsBackdrop(color, base, clock, modifier)
    }
}

/**
 * Волна на AGSL. Цвета — обычные sRGB-числа, смешиваются без перевода в линейные, как на десктопе.
 * `span` растягивает волну по ширине: на узком экране иначе выходили бы крутые зубцы. Последняя
 * строка — шум в половину ступени: без него на тёмном видны полосы.
 */
private const val WAVE_SHADER = """
uniform float2 size;
uniform float height;
uniform float span;
uniform float time;
uniform float pulse;
uniform float3 tint;
uniform float3 base;

float ribbon(float d, float width) {
    float s = d / width;
    float side = s > 0.0 ? 0.8 : 5.0;
    return exp2(-abs(s) * 11.0) * 0.22 + exp2(-s * s * side) * 0.78;
}

half4 main(float2 at) {
    float x = at.x / size.x * span;
    float y = at.y / size.y;
    float t = time;
    float drift = sin(4.1 * x - t * 0.54 + 0.65 * sin(3.0 * y + t * 0.39));
    float swell = sin(6.4 * x + t * 0.73 + 0.7 * sin(4.0 * x - t * 0.45));
    float crest = 0.37 + 0.16 * drift + 0.055 * swell;
    float a = ribbon(crest - y, 0.23 + pulse * 0.05);
    float b = ribbon(y - (0.32 - 0.17 * swell + 0.068 * sin(8.0 * x - t)), 0.20);
    float c = ribbon(0.46 + 0.11 * sin(5.0 * x - 0.85 * t) - y, 0.31);
    float field = 0.5 + 0.5 * sin(5.4 * x + 3.8 * y - t * 0.68 + drift);
    float strength = 0.24 + 0.22 * field + 0.46 * a + 0.32 * b + 0.12 * c + pulse * 0.08;
    float compact = 1.0 - smoothstep(360.0, 590.0, height);
    float fade = 1.0 - smoothstep(0.48 - 0.18 * compact, 0.89 - 0.26 * compact, y);
    float weight = min(strength, 1.0) * fade * (base.g > 0.5 ? 0.68 : 1.0);
    float3 delta = (tint.gbr - tint.brg) * (a - b) * 0.16;
    float3 hue = mix(clamp(tint + delta, 0.0, 1.0), float3(1.0), 0.21 * a * b + 0.10 * c);
    float noise = fract(sin(dot(at, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
    return half4(half3(mix(base, hue, weight) + noise / 255.0), 1.0);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun ShaderBackdrop(color: Color, base: Color, clock: WaveClock, modifier: Modifier) {
    val shader = remember { RuntimeShader(WAVE_SHADER) }
    val brush = remember(shader) { ShaderBrush(shader) }
    Canvas(
        modifier.layout { measurable, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val small = measurable.measure(
                Constraints.fixed(ceil(width / DOWNSCALE).toInt(), ceil(height / DOWNSCALE).toInt()),
            )
            layout(width, height) {
                small.placeWithLayer(0, 0) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = DOWNSCALE
                    scaleY = DOWNSCALE
                    compositingStrategy = CompositingStrategy.Offscreen
                }
            }
        },
    ) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("height", size.height * DOWNSCALE / density)
        shader.setFloatUniform("span", waveSpan(size.width, size.height))
        shader.setFloatUniform("time", clock.time)
        shader.setFloatUniform("pulse", clock.pulse)
        shader.setFloatUniform("tint", color.red, color.green, color.blue)
        shader.setFloatUniform("base", base.red, base.green, base.blue)
        drawRect(brush)
    }
}

/** Какая доля волны помещается по ширине: на десктопе (остров шире своей высоты) — вся. */
internal fun waveSpan(width: Float, height: Float): Float =
    if (height > 0f) (width / height / 1.1f).coerceIn(0.55f, 1f) else 1f

/** Фон без шейдера: три пятна плывут по несовпадающим периодам, низ уходит в цвет острова. */
@Composable
private fun SpotsBackdrop(color: Color, base: Color, clock: WaveClock, modifier: Modifier) {
    val weight = if (base.green > 0.5f) 0.68f else 1f
    Canvas(modifier) {
        val t = clock.time
        drawRect(base)
        val spot = { x: Float, y: Float, radius: Float, alpha: Float ->
            drawRect(
                Brush.radialGradient(
                    listOf(color.copy(alpha = alpha * weight), color.copy(alpha = 0f)),
                    center = Offset(x * size.width, y * size.height),
                    radius = radius * size.width,
                ),
            )
        }
        spot(0.30f + 0.12f * sin(t * 0.54f), 0.22f + 0.05f * sin(t * 0.39f), 0.95f, 0.62f + 0.08f * clock.pulse)
        spot(0.85f + 0.10f * sin(t * 0.45f + 1.7f), 0.34f + 0.06f * sin(t * 0.73f), 0.80f, 0.42f)
        spot(0.10f + 0.10f * sin(t * 0.68f + 3f), 0.48f + 0.04f * sin(t * 0.85f), 0.70f, 0.30f)
        drawRect(
            Brush.verticalGradient(
                listOf(base.copy(alpha = 0f), base),
                startY = size.height * 0.42f,
                endY = size.height * 0.86f,
            ),
        )
    }
}
