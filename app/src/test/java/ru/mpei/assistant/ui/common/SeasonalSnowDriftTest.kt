package ru.mpei.assistant.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SeasonalSnowDriftTest {

    private val density = 3f // xxhdpi (3 px = 1 dp)
    private val sampleBounds = SnowDockBounds(
        left = 42f,
        top = 1800f,
        right = 1038f,
        bottom = 1992f,
        cornerRadiusPx = 96f
    )

    @Test
    fun `tryDepositFlake deposits when crossing dock top and ignores flakes outside dock`() {
        val state = SnowDriftState(random = Random(42))

        // Вне левой границы дока — игнорируется
        val hitOutsideLeft = state.tryDepositFlake(
            flakeX = 10f,
            flakePrevY = 1795f,
            flakeNextY = 1805f,
            bounds = sampleBounds,
            densityPx = density
        )
        assertFalse(hitOutsideLeft)
        assertEquals(0f, state.averageHeightDp(), 0.0001f)

        // В пределах ширины дока, но ещё высоко над ним — игнорируется
        val hitAbove = state.tryDepositFlake(
            flakeX = 500f,
            flakePrevY = 1500f,
            flakeNextY = 1510f,
            bounds = sampleBounds,
            densityPx = density
        )
        assertFalse(hitAbove)
        assertEquals(0f, state.averageHeightDp(), 0.0001f)

        // Пересекает верхнюю грань дока — оседает и прибавляет снег в центре и соседях
        val hitDock = state.tryDepositFlake(
            flakeX = 540f,
            flakePrevY = 1796f,
            flakeNextY = 1804f,
            bounds = sampleBounds,
            densityPx = density
        )
        assertTrue(hitDock)
        assertTrue(state.averageHeightDp() > 0f)
        val centerIdx = state.segmentCount / 2
        assertTrue(state.heightsDp[centerIdx] > 0f)
        assertTrue(state.heightsDp[centerIdx - 1] > 0f)
        assertTrue(state.heightsDp[centerIdx + 1] > 0f)
    }

    @Test
    fun `depositAtNormalizedX smooths neighbors and caps at maxHeightDp with edge taper`() {
        val state = SnowDriftState(segmentCount = 32, maxHeightDp = 7.5f, random = Random(7))

        repeat(200) { i ->
            val normX = (i % 32) / 31f
            state.depositAtNormalizedX(normX, amountScale = 2.0f)
        }

        for (i in 0 until state.segmentCount) {
            assertTrue(
                "Column $i exceeded maxHeightDp (${state.heightsDp[i]})",
                state.heightsDp[i] <= state.maxHeightDp + 0.0001f
            )
            assertTrue(state.heightsDp[i] >= 0f)
        }
        // Края должны быть плавно тоньше середины за счёт скруглений капсулы
        assertTrue(state.heightsDp[0] < state.heightsDp[16])
        assertTrue(state.heightsDp[state.segmentCount - 1] < state.heightsDp[16])
    }

    @Test
    fun `triggerBurst skips when drift below threshold, spawns 24-42 particles when snow exists, and caps pool at 80`() {
        val state = SnowDriftState(
            segmentCount = 32,
            maxHeightDp = 7.5f,
            minBurstAvgHeightDp = 0.8f,
            maxBurstParticles = 80,
            random = Random(123)
        )

        // На пустом сугробе взрыв не запускается
        assertEquals(0, state.triggerBurst(540f, sampleBounds, density))
        assertTrue(state.burstParticles.isEmpty())

        // Накопим снег выше порога 0.8 dp
        for (i in 0 until state.segmentCount) {
            state.heightsDp[i] = 4.0f
        }
        val firstSpawned = state.triggerBurst(540f, sampleBounds, density)
        assertTrue("Expected 24..42 particles, got $firstSpawned", firstSpawned in 24..42)
        assertEquals(0f, state.averageHeightDp(), 0.0001f)
        assertEquals(firstSpawned, state.burstParticles.size)

        // Повторный вызов сразу после сброса — сугроб пуст, новых частиц нет
        assertEquals(0, state.triggerBurst(540f, sampleBounds, density))

        // Серия быстрых накоплений и взрывов не должна превысить пул 80 частиц
        repeat(5) {
            for (i in 0 until state.segmentCount) {
                state.heightsDp[i] = 7.0f
            }
            state.triggerBurst(300f, sampleBounds, density)
        }
        assertTrue(
            "Particle pool exceeded limit 80: ${state.burstParticles.size}",
            state.burstParticles.size <= 80
        )
    }

    @Test
    fun `stepEffects fades snow cap and expires burst particles after lifetime`() {
        val state = SnowDriftState(random = Random(99))
        for (i in 0 until state.segmentCount) {
            state.heightsDp[i] = 5.0f
        }

        val spawned = state.triggerBurst(500f, sampleBounds, density)
        assertTrue(spawned in 24..42)
        assertTrue(state.renderedHeightDpAt(16) > 0f)

        // Через 200 мс визуальное оседание сугроба завершено, а частицы ещё живы и движутся
        repeat(10) {
            state.stepEffects(0.02f, density)
        }
        assertEquals(0f, state.renderedHeightDpAt(16), 0.0001f)
        assertTrue(state.burstParticles.isNotEmpty())
        assertTrue(state.burstParticles.all { it.alpha in 0f..1f })

        // Через 1.0 секунду все частицы (lifetime 0.55..0.85с) должны полностью исчезнуть
        repeat(50) {
            state.stepEffects(0.02f, density)
        }
        assertTrue(state.burstParticles.isEmpty())
    }
}
