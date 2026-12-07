package ru.mpei.assistant.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.isActive
import ru.mpei.assistant.ui.theme.isAppInDarkTheme
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private class Snowflake(
    var xFraction: Float,
    var yFraction: Float,
    val speedYPerSec: Float,
    val radiusDp: Float,
    val alpha: Float,
    val swayAmplitudeDp: Float,
    val swaySpeedRad: Float,
    var phase: Float
)

private class CanvasSizeHolder {
    var widthPx: Float = 0f
    var heightPx: Float = 0f
}

private class CachedSnowBrush {
    var topPx: Float = Float.NaN
    var heightPx: Float = Float.NaN
    var isDark: Boolean = false
    var brush: Brush? = null

    fun getOrCreate(startY: Float, endY: Float, dark: Boolean): Brush {
        val current = brush
        val span = (endY - startY).coerceAtLeast(1f)
        if (current != null && topPx == startY && heightPx == span && isDark == dark) {
            return current
        }
        val colors = if (dark) {
            listOf(Color(0xFFF4F9FF), Color(0xFFDCE9FA))
        } else {
            listOf(Color(0xFFFFFFFF), Color(0xFFD8E7F8))
        }
        return Brush.verticalGradient(
            colors = colors,
            startY = startY,
            endY = startY + span
        ).also {
            topPx = startY
            heightPx = span
            isDark = dark
            brush = it
        }
    }
}

@Stable
class SnowOverlayController {
    internal val driftState = SnowDriftState()
    internal var dockBounds: SnowDockBounds? = null
    internal var densityPx: Float = 1f

    fun updateDockBounds(bounds: SnowDockBounds?, density: Float) {
        dockBounds = bounds
        if (density > 0f) {
            densityPx = density
        }
        if (bounds == null) {
            driftState.clear()
        }
    }

    fun triggerDockBurst(tapX: Float? = null) {
        val bounds = dockBounds ?: return
        driftState.triggerBurst(
            tapXPx = tapX,
            bounds = bounds,
            densityPx = densityPx
        )
    }

    fun reset() {
        dockBounds = null
        driftState.clear()
    }
}

private val LightThemeSnowColor = Color(0xFF7CC4FA)
private val DarkThemeSnowColor = Color.White
private val LightThemeBurstColor = Color(0xFF8ECDFB)
private val DarkThemeBurstColor = Color(0xFFF4F9FF)
private val LightThemeCapBorderColor = Color(0x597CB2E8)
private val DarkThemeCapGlowColor = Color(0x40E3F0FF)

/**
 * Лёгкий оверлей падающего снега поверх интерфейса с накоплением сугроба
 * на верхнем крае плавающей капсулы нижнего меню и разлётом частиц по нажатию.
 * Работает в одном цикле withFrameNanos без лишних рекомпозиций и без перехвата касаний.
 */
@Composable
fun SeasonalSnowOverlay(
    controller: SnowOverlayController = remember { SnowOverlayController() },
    modifier: Modifier = Modifier,
    flakeCount: Int = 38
) {
    val isDark = isAppInDarkTheme()
    val density = LocalDensity.current.density
    val baseColor = if (isDark) DarkThemeSnowColor else LightThemeSnowColor
    val burstColor = if (isDark) DarkThemeBurstColor else LightThemeBurstColor

    val flakes = remember(flakeCount) {
        val rng = Random(20261115)
        Array(flakeCount) {
            Snowflake(
                xFraction = rng.nextFloat(),
                yFraction = rng.nextFloat(),
                speedYPerSec = 0.045f + rng.nextFloat() * 0.065f,
                radiusDp = 1.6f + rng.nextFloat() * 2.4f,
                alpha = 0.30f + rng.nextFloat() * 0.40f,
                swayAmplitudeDp = 6f + rng.nextFloat() * 14f,
                swaySpeedRad = 1.2f + rng.nextFloat() * 1.6f,
                phase = rng.nextFloat() * (2f * PI.toFloat())
            )
        }
    }

    val canvasSize = remember { CanvasSizeHolder() }
    val frameTick = remember { mutableLongStateOf(0L) }

    val segmentCount = controller.driftState.segmentCount
    val snowCapPath = remember { Path() }
    val xs = remember(segmentCount) { FloatArray(segmentCount) }
    val topYs = remember(segmentCount) { FloatArray(segmentCount) }
    val botYs = remember(segmentCount) { FloatArray(segmentCount) }
    val capBrushCache = remember { CachedSnowBrush() }
    val borderStroke = remember(density) { Stroke(width = 1f * density) }
    val glowStroke = remember(density) { Stroke(width = 1.6f * density) }

    DisposableEffect(controller) {
        onDispose {
            controller.driftState.clear()
        }
    }

    LaunchedEffect(flakes, controller, density) {
        controller.densityPx = density
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val w = canvasSize.widthPx
                    val h = canvasSize.heightPx
                    val bounds = controller.dockBounds
                    val drift = controller.driftState

                    for (flake in flakes) {
                        val prevY = flake.yFraction * h
                        flake.yFraction += flake.speedYPerSec * dt
                        flake.phase += flake.swaySpeedRad * dt
                        val nextY = flake.yFraction * h

                        var deposited = false
                        if (bounds != null && bounds.isValid && w > 0f && h > 0f) {
                            val swayPx = sin(flake.phase) * flake.swayAmplitudeDp * density
                            val currX = (flake.xFraction * w + swayPx).coerceIn(0f, w)
                            deposited = drift.tryDepositFlake(
                                flakeX = currX,
                                flakePrevY = prevY,
                                flakeNextY = nextY,
                                bounds = bounds,
                                densityPx = density
                            )
                        }

                        if (deposited || flake.yFraction > 1.03f) {
                            flake.yFraction = -0.03f
                            flake.xFraction = (flake.xFraction + 0.37f) % 1.0f
                        }
                    }

                    drift.stepEffects(dt, density)
                    frameTick.longValue++
                }
                lastNanos = frameNanos
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                canvasSize.widthPx = sz.width.toFloat()
                canvasSize.heightPx = sz.height.toFloat()
            }
    ) {
        // Читаем state только внутри фазы рисования, чтобы исключить рекомпозицию
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick.longValue
        val w = size.width
        val h = size.height
        val densityPx = this.density

        // 1. Падающие снежинки
        for (flake in flakes) {
            val swayPx = sin(flake.phase) * flake.swayAmplitudeDp * densityPx
            val cx = (flake.xFraction * w + swayPx).coerceIn(0f, w)
            val cy = flake.yFraction * h
            val r = flake.radiusDp * densityPx
            drawCircle(
                color = baseColor.copy(alpha = flake.alpha),
                radius = r,
                center = Offset(cx, cy)
            )
        }

        // 2. Сугроб на верхнем крае капсулы нижнего меню
        val bounds = controller.dockBounds
        val drift = controller.driftState
        if (bounds != null && bounds.isValid) {
            var maxRenderedDp = 0f
            for (i in 0 until segmentCount) {
                val rh = drift.renderedHeightDpAt(i)
                if (rh > maxRenderedDp) maxRenderedDp = rh
            }

            if (maxRenderedDp > 0.03f) {
                val edgeInset = (bounds.cornerRadiusPx * 0.16f).coerceAtMost(bounds.width * 0.1f)
                val activeLeft = bounds.left + edgeInset
                val activeRight = bounds.right - edgeInset
                val activeSpan = (activeRight - activeLeft).coerceAtLeast(1f)

                var minTopY = bounds.top
                var maxBotY = bounds.top

                for (i in 0 until segmentCount) {
                    val t = i.toFloat() / (segmentCount - 1).toFloat()
                    val x = activeLeft + t * activeSpan
                    val baseY = bounds.top + drift.capsuleTopOffsetY(x, bounds)
                    val snowH = drift.renderedHeightDpAt(i) * densityPx
                    xs[i] = x
                    topYs[i] = baseY - snowH
                    botYs[i] = baseY + 1.2f * densityPx
                    if (topYs[i] < minTopY) minTopY = topYs[i]
                    if (botYs[i] > maxBotY) maxBotY = botYs[i]
                }

                snowCapPath.reset()
                snowCapPath.moveTo(xs[0], botYs[0])
                snowCapPath.lineTo(xs[0], topYs[0])

                for (i in 0 until segmentCount - 1) {
                    val midX = (xs[i] + xs[i + 1]) * 0.5f
                    val midY = (topYs[i] + topYs[i + 1]) * 0.5f
                    snowCapPath.quadraticTo(xs[i], topYs[i], midX, midY)
                }
                snowCapPath.lineTo(xs[segmentCount - 1], topYs[segmentCount - 1])
                snowCapPath.lineTo(xs[segmentCount - 1], botYs[segmentCount - 1])

                for (i in (segmentCount - 1) downTo 1) {
                    val midX = (xs[i] + xs[i - 1]) * 0.5f
                    val midY = (botYs[i] + botYs[i - 1]) * 0.5f
                    snowCapPath.quadraticTo(xs[i], botYs[i], midX, midY)
                }
                snowCapPath.close()

                val capBrush = capBrushCache.getOrCreate(minTopY, maxBotY, isDark)
                if (isDark) {
                    drawPath(
                        path = snowCapPath,
                        color = DarkThemeCapGlowColor,
                        style = glowStroke
                    )
                }
                drawPath(
                    path = snowCapPath,
                    brush = capBrush
                )
                if (!isDark) {
                    drawPath(
                        path = snowCapPath,
                        color = LightThemeCapBorderColor,
                        style = borderStroke
                    )
                }
            }

            // 3. Частицы разлёта при нажатии на нижнее меню
            val particles = drift.burstParticles
            for (i in 0 until particles.size) {
                val p = particles[i]
                drawCircle(
                    color = burstColor.copy(alpha = p.alpha),
                    radius = p.radiusDp * densityPx,
                    center = Offset(p.xPx, p.yPx)
                )
            }
        }
    }
}
