package ru.mpei.assistant.ui.bars

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mpei.assistant.data.model.bars.ControlMeasure
import ru.mpei.assistant.data.model.bars.KmRetakeEntry

class GradeForecastHelperTest {

    private fun mappingMap(result: ScoreModifierForecast): Map<Int, Int> =
        result.mappings.associate { it.attestationGrade to it.finalGrade }

    private fun displayMap(result: ScoreModifierForecast): Map<Int, String> =
        result.mappings.associate { it.attestationGrade to it.displayOutcome }

    @Test
    fun `table 6_3 diff credit boundary values and grade 2 never upgrades`() {
        // < 3.20 (<= 3.19): 5->4, 4->3, 3->3, 2->2
        val below320 = GradeForecastHelper.evaluateScoreModifier(3.19f, "Зачёт с оценкой")
        assertEquals(ControlKind.DIFF_CREDIT, below320.controlKind)
        assertEquals(ScoreModifierKind.PENALTY, below320.modifierKind)
        assertEquals(mapOf(5 to 4, 4 to 3, 3 to 3, 2 to 2), mappingMap(below320))

        // 3.20 - 3.89: без изменений
        val at320 = GradeForecastHelper.evaluateScoreModifier(3.20f, "Зачёт с оценкой")
        assertEquals(ScoreModifierKind.NEUTRAL, at320.modifierKind)
        assertEquals(mapOf(5 to 5, 4 to 4, 3 to 3, 2 to 2), mappingMap(at320))

        val at389 = GradeForecastHelper.evaluateScoreModifier(3.89f, "Диф. зачет")
        assertEquals(ScoreModifierKind.NEUTRAL, at389.modifierKind)
        assertEquals(mapOf(5 to 5, 4 to 4, 3 to 3, 2 to 2), mappingMap(at389))

        // 3.90 - 4.89: повышающий с 3 на 4 (2 остаётся 2)
        val at390 = GradeForecastHelper.evaluateScoreModifier(3.90f, "Зачёт с оценкой")
        assertEquals(ScoreModifierKind.BONUS, at390.modifierKind)
        assertEquals(mapOf(5 to 5, 4 to 4, 3 to 4, 2 to 2), mappingMap(at390))

        val at489 = GradeForecastHelper.evaluateScoreModifier(4.89f, "Зачёт с оценкой")
        assertEquals(ScoreModifierKind.BONUS, at489.modifierKind)
        assertEquals(mapOf(5 to 5, 4 to 4, 3 to 4, 2 to 2), mappingMap(at489))

        // 4.90 - 5.00: повышающий с 3 на 4, с 4 на 5 (2 остаётся 2!)
        val at490 = GradeForecastHelper.evaluateScoreModifier(4.90f, "Зачёт с оценкой")
        assertEquals(ScoreModifierKind.BONUS, at490.modifierKind)
        assertEquals(mapOf(5 to 5, 4 to 5, 3 to 4, 2 to 2), mappingMap(at490))

        val at500 = GradeForecastHelper.evaluateScoreModifier(5.00f, "Зачёт с оценкой")
        assertEquals(mapOf(5 to 5, 4 to 5, 3 to 4, 2 to 2), mappingMap(at500))
    }

    @Test
    fun `table 6_3 regular credit without grade maps 3-4-5 to passed and 2 to failed`() {
        val lowCredit = GradeForecastHelper.evaluateScoreModifier(2.50f, "Зачёт")
        assertEquals(ControlKind.CREDIT, lowCredit.controlKind)
        assertEquals(
            mapOf(5 to "Зачтено", 4 to "Зачтено", 3 to "Зачтено", 2 to "Не зачтено"),
            displayMap(lowCredit)
        )

        val highCredit = GradeForecastHelper.evaluateScoreModifier(5.00f, "Зачёт")
        assertEquals(
            mapOf(5 to "Зачтено", 4 to "Зачтено", 3 to "Зачтено", 2 to "Не зачтено"),
            displayMap(highCredit)
        )
    }

    @Test
    fun `table 6_5 exam and table 6_4 kp kr defense boundary values`() {
        for (control in listOf("Экзамен", "Защита КП/КР")) {
            val expectedKind = if (control == "Экзамен") ControlKind.EXAM else ControlKind.COURSE_PROJECT_DEFENSE

            // < 3.00 (<= 2.99): 5->4, 4->3, 3->3, 2->2
            val below300 = GradeForecastHelper.evaluateScoreModifier(2.99f, control)
            assertEquals(expectedKind, below300.controlKind)
            assertEquals(ScoreModifierKind.PENALTY, below300.modifierKind)
            assertEquals(mapOf(5 to 4, 4 to 3, 3 to 3, 2 to 2), mappingMap(below300))

            // 3.00 - 3.79: 5->4, 4->4, 3->3, 2->2
            val at300 = GradeForecastHelper.evaluateScoreModifier(3.00f, control)
            assertEquals(ScoreModifierKind.PENALTY, at300.modifierKind)
            assertEquals(mapOf(5 to 4, 4 to 4, 3 to 3, 2 to 2), mappingMap(at300))

            val at379 = GradeForecastHelper.evaluateScoreModifier(3.79f, control)
            assertEquals(ScoreModifierKind.PENALTY, at379.modifierKind)
            assertEquals(mapOf(5 to 4, 4 to 4, 3 to 3, 2 to 2), mappingMap(at379))

            // 3.80 - 4.29: без изменений
            val at380 = GradeForecastHelper.evaluateScoreModifier(3.80f, control)
            assertEquals(ScoreModifierKind.NEUTRAL, at380.modifierKind)
            assertEquals(mapOf(5 to 5, 4 to 4, 3 to 3, 2 to 2), mappingMap(at380))

            val at429 = GradeForecastHelper.evaluateScoreModifier(4.29f, control)
            assertEquals(ScoreModifierKind.NEUTRAL, at429.modifierKind)
            assertEquals(mapOf(5 to 5, 4 to 4, 3 to 3, 2 to 2), mappingMap(at429))

            // 4.30 - 4.89: 5->5, 4->4, 3->4, 2->2
            val at430 = GradeForecastHelper.evaluateScoreModifier(4.30f, control)
            assertEquals(ScoreModifierKind.BONUS, at430.modifierKind)
            assertEquals(mapOf(5 to 5, 4 to 4, 3 to 4, 2 to 2), mappingMap(at430))

            val at489 = GradeForecastHelper.evaluateScoreModifier(4.89f, control)
            assertEquals(ScoreModifierKind.BONUS, at489.modifierKind)
            assertEquals(mapOf(5 to 5, 4 to 4, 3 to 4, 2 to 2), mappingMap(at489))

            // 4.90 - 5.00: 5->5, 4->5, 3->4, 2->2 (2 никогда не повышается!)
            val at490 = GradeForecastHelper.evaluateScoreModifier(4.90f, control)
            assertEquals(ScoreModifierKind.BONUS, at490.modifierKind)
            assertEquals(mapOf(5 to 5, 4 to 5, 3 to 4, 2 to 2), mappingMap(at490))

            val at500 = GradeForecastHelper.evaluateScoreModifier(5.00f, control)
            assertEquals(mapOf(5 to 5, 4 to 5, 3 to 4, 2 to 2), mappingMap(at500))
        }
    }

    @Test
    fun `calculateForecast keeps only automat target and removes 4 and 3 targets`() {
        val measures = listOf(
            ControlMeasure(id = "1", name = "1. КР 1", weightPercent = 50, period = "4 нед", grade = "5"),
            ControlMeasure(id = "2", name = "2. КР 2", weightPercent = 50, period = "12 нед", grade = null)
        )
        val forecast = GradeForecastHelper.calculateForecast(measures, "Экзамен")
        assertNotNull(forecast)
        assertEquals(1, forecast!!.targets.size)
        assertEquals(5, forecast.targets.first().targetGrade)
        assertEquals(ForecastStatus.ACHIEVABLE, forecast.targets.first().status)
    }

    @Test
    fun `coursework grade 3 blocks automat and caps exam final grade at 4`() {
        val measures = listOf(
            ControlMeasure(id = "1", name = "1. ЛР 1", weightPercent = 40, period = "4 нед", grade = "5"),
            ControlMeasure(id = "2", name = "2. ЛР 2", weightPercent = 40, period = "8 нед", grade = "5"),
            ControlMeasure(id = "3", name = "3. Курсовой проект (КП)", weightPercent = 20, period = "15 нед", grade = "3")
        )
        // Weighted score = 0.4*5 + 0.4*5 + 0.2*3 = 4.6 >= 4.2, но за КП тройка!
        val forecast = GradeForecastHelper.calculateForecast(measures, "Экзамен")!!
        assertEquals(4.6f, forecast.flooredScore)
        assertTrue(forecast.hasCourseWorkGradeThree)
        assertNotNull(forecast.courseWorkWarning)
        assertFalse(forecast.isAutomatAchieved)
        assertEquals(ForecastStatus.IMPOSSIBLE, forecast.targets.single().status)

        // При балле 4.6 на экзамене без ограничения 5->5, с ограничением 5->4
        assertEquals(
            mapOf(5 to 4, 4 to 4, 3 to 4, 2 to 2),
            mappingMap(forecast.scoreModifier)
        )

        // При балле 4.95 с КР=3 даже 4->5 не должно повышать итоговую выше 4
        val cappedAt495 = GradeForecastHelper.evaluateScoreModifier(
            semesterScore = 4.95f,
            controlType = "Экзамен",
            hasCourseWorkGradeThree = true
        )
        assertTrue(cappedAt495.isCappedByCourseWorkThree)
        assertEquals(mapOf(5 to 4, 4 to 4, 3 to 4, 2 to 2), mappingMap(cappedAt495))
    }

    @Test
    fun `non coursework measure named KR does not trigger coursework restriction`() {
        val measures = listOf(
            ControlMeasure(id = "1", name = "1. Контрольная работа №1", weightPercent = 50, period = "4 нед", grade = "3"),
            ControlMeasure(id = "2", name = "2. Экзаменационный тест", weightPercent = 50, period = "12 нед", grade = "5")
        )
        assertFalse(GradeForecastHelper.hasCourseWorkWithGradeThree(measures))
        val forecast = GradeForecastHelper.calculateForecast(measures, "Экзамен")!!
        assertFalse(forecast.hasCourseWorkGradeThree)
        assertNull(forecast.courseWorkWarning)
    }

    @Test
    fun `retake formula ignores km-not-taken and averages km-retaken`() {
        val measures = listOf(
            ControlMeasure(
                id = "1",
                name = "1. КМ1",
                weightPercent = 50,
                period = "4 нед",
                grade = "3",
                retakenAttempts = listOf(KmRetakeEntry(grade = "0", dateReceived = "06.05.24"))
            ),
            ControlMeasure(
                id = "2",
                name = "2. КМ2",
                weightPercent = 50,
                period = "8 нед",
                grade = "0",
                isDebt = true,
                notTakenAttempts = listOf(KmRetakeEntry(grade = "3", dateReceived = "07.06.24"))
            )
        )
        // ((3+0)/2)*0.5 + 0*0.5 = 0.75
        val forecast = GradeForecastHelper.calculateForecast(measures, "Экзамен")!!
        assertTrue(forecast.hasRetakes)
        assertEquals(0.75f, forecast.rawScore, 0.001f)
    }
}
