package ru.mpei.assistant.ui.common

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Возвращает true, если текущая дата попадает в зимний сезон:
 * с 15 ноября по 15 февраля включительно.
 */
fun isWinterSnowSeason(date: LocalDate = LocalDate.now()): Boolean {
    val month = date.monthValue // 1..12
    val day = date.dayOfMonth   // 1..31
    return when (month) {
        11 -> day >= 15
        12, 1 -> true
        2 -> day <= 15
        else -> false
    }
}

data class SnowDockBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerRadiusPx: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val isValid: Boolean get() = width > 1f && height > 1f
}

class SnowBurstParticle(
    var xPx: Float,
    var yPx: Float,
    var vxPxPerSec: Float,
    var vyPxPerSec: Float,
    val radiusDp: Float,
    val lifetimeSec: Float,
    var elapsedSec: Float = 0f,
    var alpha: Float = 1f
) {
    val isAlive: Boolean get() = elapsedSec < lifetimeSec
}

/**
 * Чистая математическая модель снежного сугроба на верхнем крае нижнего меню
 * и пула частиц разлёта при нажатии (без зависимостей от Android UI).
 */
class SnowDriftState(
    val segmentCount: Int = DEFAULT_SEGMENT_COUNT,
    val maxHeightDp: Float = DEFAULT_MAX_HEIGHT_DP,
    val minBurstAvgHeightDp: Float = DEFAULT_MIN_BURST_AVG_HEIGHT_DP,
    val maxBurstParticles: Int = MAX_BURST_PARTICLES,
    private val random: Random = Random(20261207)
) {
    val heightsDp: FloatArray = FloatArray(segmentCount)
    val fadingHeightsDp: FloatArray = FloatArray(segmentCount)

    var fadeRemainingSec: Float = 0f
        private set
    val fadeTotalSec: Float = 0.14f

    val burstParticles: MutableList<SnowBurstParticle> = ArrayList(maxBurstParticles)

    private val scratchSmooth = FloatArray(segmentCount)

    fun clear() {
        heightsDp.fill(0f)
        fadingHeightsDp.fill(0f)
        fadeRemainingSec = 0f
        burstParticles.clear()
    }

    fun averageHeightDp(): Float {
        if (segmentCount <= 0) return 0f
        var sum = 0f
        for (i in 0 until segmentCount) {
            sum += heightsDp[i]
        }
        return sum / segmentCount.toFloat()
    }

    /**
     * Доля заполненности сугроба [0..1] относительно максимальной толщины.
     */
    fun normalizedFillLevel(): Float {
        if (maxHeightDp <= 0f) return 0f
        return (averageHeightDp() / maxHeightDp).coerceIn(0f, 1f)
    }

    /**
     * Множитель формы у краёв капсулы: плавно снижает максимальную высоту у закруглённых углов.
     */
    fun edgeTaperFactor(segmentIndex: Int): Float {
        if (segmentCount <= 2) return 1f
        val t = segmentIndex.toFloat() / (segmentCount - 1).toFloat()
        val distFromEdge = minOf(t, 1f - t)
        val taperSpan = 0.14f
        if (distFromEdge >= taperSpan) return 1f
        val u = (distFromEdge / taperSpan).coerceIn(0f, 1f)
        // Плавная S-кривая от ~0.08 на краю к 1.0 на плато
        return 0.08f + 0.92f * (u * u * (3f - 2f * u))
    }

    /**
     * Вертикальное смещение верхней дуги капсулы вниз у левого и правого скруглений.
     */
    fun capsuleTopOffsetY(xPx: Float, bounds: SnowDockBounds): Float {
        val r = bounds.cornerRadiusPx.coerceAtMost(bounds.width * 0.5f).coerceAtMost(bounds.height * 0.5f)
        if (r <= 0.5f) return 0f
        val dxLeft = xPx - bounds.left
        val dxRight = bounds.right - xPx
        val distFromEdge = minOf(dxLeft, dxRight)
        if (distFromEdge >= r) return 0f
        val clamped = distFromEdge.coerceAtLeast(0f)
        val delta = r - clamped
        val arcY = r - sqrt((r * r - delta * delta).coerceAtLeast(0f))
        return arcY.coerceIn(0f, r * 0.45f)
    }

    /**
     * Проверяет попадание снежинки в область накопления на верхней грани дока.
     * Возвращает true, если снежинка осела (и должна переродиться наверху).
     */
    fun tryDepositFlake(
        flakeX: Float,
        flakePrevY: Float,
        flakeNextY: Float,
        bounds: SnowDockBounds,
        densityPx: Float,
        amountScale: Float = 1f
    ): Boolean {
        if (!bounds.isValid || bounds.width <= 0f) return false
        val edgeInset = (bounds.cornerRadiusPx * 0.18f).coerceAtMost(bounds.width * 0.1f)
        val activeLeft = bounds.left + edgeInset
        val activeRight = bounds.right - edgeInset
        if (flakeX < activeLeft || flakeX > activeRight) return false

        val normX = ((flakeX - bounds.left) / bounds.width).coerceIn(0f, 1f)
        val segIdx = (normX * (segmentCount - 1)).roundToInt().coerceIn(0, segmentCount - 1)
        val currentSnowHeightPx = heightsDp[segIdx] * densityPx
        val surfaceY = bounds.top + capsuleTopOffsetY(flakeX, bounds) - currentSnowHeightPx

        // Снежинка пересекла верхнюю кромку сугроба (или уже внутри верхней зоны)
        val hitZoneBottom = bounds.top + (bounds.height * 0.45f)
        if (flakePrevY <= surfaceY + 4f * densityPx && flakeNextY >= surfaceY && flakeNextY <= hitZoneBottom) {
            depositAtNormalizedX(normX, amountScale)
            return true
        }
        return false
    }

    /**
     * Добавляет снег в указанной нормализованной X-позиции [0..1] с гауссовым распределением
     * по соседним колонкам и мягким сглаживанием.
     */
    fun depositAtNormalizedX(normX: Float, amountScale: Float = 1f) {
        val clampedX = normX.coerceIn(0f, 1f)
        val centerIdx = (clampedX * (segmentCount - 1)).roundToInt().coerceIn(0, segmentCount - 1)
        val baseDeposit = 0.65f * amountScale.coerceAtLeast(0f)

        val weights = floatArrayOf(0.24f, 0.58f, 1.0f, 0.58f, 0.24f)
        for (offset in -2..2) {
            val idx = centerIdx + offset
            if (idx in 0 until segmentCount) {
                val maxLocal = maxHeightDp * edgeTaperFactor(idx)
                val add = baseDeposit * weights[offset + 2]
                heightsDp[idx] = (heightsDp[idx] + add).coerceAtMost(maxLocal)
            }
        }
        smoothHeights()
    }

    fun smoothHeights() {
        if (segmentCount < 3) return
        for (i in 0 until segmentCount) {
            val prev = if (i > 0) heightsDp[i - 1] else heightsDp[i]
            val next = if (i < segmentCount - 1) heightsDp[i + 1] else heightsDp[i]
            val blended = heightsDp[i] * 0.82f + (prev + next) * 0.09f
            val maxLocal = maxHeightDp * edgeTaperFactor(i)
            scratchSmooth[i] = blended.coerceIn(0f, maxLocal)
        }
        scratchSmooth.copyInto(heightsDp)
    }

    /**
     * Эффективная отображаемая высота сугроба в dp (учитывает плавное сдувание после разлёта).
     */
    fun renderedHeightDpAt(index: Int): Float {
        val i = index.coerceIn(0, segmentCount - 1)
        val fadeRatio = if (fadeTotalSec > 0f && fadeRemainingSec > 0f) {
            (fadeRemainingSec / fadeTotalSec).coerceIn(0f, 1f)
        } else 0f
        return maxOf(heightsDp[i], fadingHeightsDp[i] * fadeRatio)
    }

    /**
     * Запускает разлёт накопленного снега при нажатии на нижнее меню.
     * Возвращает количество сгенерированных частиц (0, если снега недостаточно).
     */
    fun triggerBurst(
        tapXPx: Float?,
        bounds: SnowDockBounds,
        densityPx: Float
    ): Int {
        if (!bounds.isValid || densityPx <= 0f) return 0
        val avgHeight = averageHeightDp()
        if (avgHeight < minBurstAvgHeightDp) return 0

        // Сохраняем текущий профиль для 140мс визуального оседания и сбрасываем сугроб в 0
        heightsDp.copyInto(fadingHeightsDp)
        fadeRemainingSec = fadeTotalSec
        heightsDp.fill(0f)

        val fillRatio = (avgHeight / maxHeightDp).coerceIn(0f, 1f)
        val targetCount = (24 + (fillRatio * 18f).roundToInt()).coerceIn(24, 42)

        val tapNorm = if (tapXPx != null && bounds.width > 0f) {
            ((tapXPx - bounds.left) / bounds.width).coerceIn(0f, 1f)
        } else 0.5f

        // Ограничиваем суммарный пул частиц (<= maxBurstParticles), удаляя самые старые при переполнении
        val overflow = (burstParticles.size + targetCount) - maxBurstParticles
        if (overflow > 0) {
            val toDrop = overflow.coerceAtMost(burstParticles.size)
            repeat(toDrop) { burstParticles.removeAt(0) }
        }

        // Выбираем колонки с ненулевым снегом (или равномерно, если все малые)
        var weightSum = 0f
        for (i in 0 until segmentCount) {
            weightSum += fadingHeightsDp[i].coerceAtLeast(0.05f)
        }

        var spawned = 0
        for (n in 0 until targetCount) {
            if (burstParticles.size >= maxBurstParticles) break

            // Взвешенный выбор колонки пропорционально локальной высоте сугроба
            var pick = random.nextFloat() * weightSum
            var chosenIdx = 0
            for (i in 0 until segmentCount) {
                pick -= fadingHeightsDp[i].coerceAtLeast(0.05f)
                if (pick <= 0f) {
                    chosenIdx = i
                    break
                }
            }

            val colNorm = (chosenIdx.toFloat() + (random.nextFloat() - 0.5f) * 0.9f) / (segmentCount - 1).coerceAtLeast(1)
            val clampedNorm = colNorm.coerceIn(0.03f, 0.97f)
            val spawnX = bounds.left + clampedNorm * bounds.width
            val localSnowDp = fadingHeightsDp[chosenIdx].coerceAtLeast(0.5f)
            val spawnY = bounds.top + capsuleTopOffsetY(spawnX, bounds) -
                localSnowDp * densityPx * (0.25f + random.nextFloat() * 0.75f)

            val dxFromTap = clampedNorm - tapNorm
            val fanDirection = if (abs(dxFromTap) < 0.04f) {
                if (random.nextBoolean()) 1f else -1f
            } else {
                dxFromTap
            }

            val vx = (fanDirection * (140f + random.nextFloat() * 140f) +
                (random.nextFloat() - 0.5f) * 160f) * densityPx
            val vy = -(115f + random.nextFloat() * 175f) * densityPx
            val radiusDp = 1.5f + random.nextFloat() * 3.0f
            val lifetimeSec = 0.55f + random.nextFloat() * 0.30f

            burstParticles.add(
                SnowBurstParticle(
                    xPx = spawnX,
                    yPx = spawnY,
                    vxPxPerSec = vx,
                    vyPxPerSec = vy,
                    radiusDp = radiusDp,
                    lifetimeSec = lifetimeSec
                )
            )
            spawned++
        }

        return spawned
    }

    /**
     * Обновляет анимацию затухания сдутого сугроба и физику частиц разлёта (гравитация + сопротивление воздуха).
     */
    fun stepEffects(dtSec: Float, densityPx: Float) {
        if (dtSec <= 0f) return

        if (fadeRemainingSec > 0f) {
            fadeRemainingSec = (fadeRemainingSec - dtSec).coerceAtLeast(0f)
            if (fadeRemainingSec == 0f) {
                fadingHeightsDp.fill(0f)
            }
        }

        if (burstParticles.isEmpty()) return

        val gravityPx = 460f * densityPx
        val drag = exp(-2.2f * dtSec)
        var i = burstParticles.size - 1
        while (i >= 0) {
            val p = burstParticles[i]
            p.elapsedSec += dtSec
            if (!p.isAlive) {
                burstParticles.removeAt(i)
            } else {
                p.vxPxPerSec *= drag
                p.vyPxPerSec = p.vyPxPerSec * drag + gravityPx * dtSec
                p.xPx += p.vxPxPerSec * dtSec
                p.yPx += p.vyPxPerSec * dtSec
                val lifeRemaining = (1f - (p.elapsedSec / p.lifetimeSec)).coerceIn(0f, 1f)
                p.alpha = lifeRemaining.pow(1.4f)
            }
            i--
        }
    }

    companion object {
        const val DEFAULT_SEGMENT_COUNT = 32
        const val DEFAULT_MAX_HEIGHT_DP = 7.5f
        const val DEFAULT_MIN_BURST_AVG_HEIGHT_DP = 0.8f
        const val MAX_BURST_PARTICLES = 80
        const val TWO_PI = (2.0 * PI).toFloat()
    }
}
