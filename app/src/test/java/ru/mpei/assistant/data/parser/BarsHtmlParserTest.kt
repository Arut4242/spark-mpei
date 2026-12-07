package ru.mpei.assistant.data.parser

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mpei.assistant.data.model.bars.ControlMeasure
import ru.mpei.assistant.ui.bars.GradeForecastHelper

class BarsHtmlParserTest {

    private val json = Json { ignoreUnknownKeys = true }

    private val realBarsRetakeFixtureHtml = """
        <div class="accordion-item">
            <button data-bs-target="#s_ss_1">Программирование, Иванов И.И., экзамен, 4 ЗЕ</button>
            <div id="s_ss_1">
                <table class="table table-sm table-bordered table-hover mb-0">
                    <thead>
                        <tr>
                            <th>Наименование контрольного мероприятия</th>
                            <th>Вес, %</th>
                            <th>Срок проведения, № недели (дата)</th>
                            <th>Оценка, дата получения</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr>
                            <td colspan="4"><em>Текущий контроль:</em></td>
                        </tr>
                        <tr class="tr-odd">
                            <td>15. КМ2-1 Закрепление (Лаб.1-2, Паскаль)</td>
                            <td>12</td>
                            <td>4 (04.03.24-10.03.24)</td>
                            <td>5  (10.03.24)</td>
                        </tr>
                        <tr>
                            <td>16. КМ2-2 Связный линейный список (Лаб..3 , Паскаль)</td>
                            <td>10</td>
                            <td>8 (01.04.24-07.04.24)</td>
                            <td>4  (10.04.24)</td>
                        </tr>
                        <tr class="tr-odd">
                            <td>17. КМ2-3 Знакомство с C|C++ (Лаб.4-8, язык Си)</td>
                            <td>35</td>
                            <td>11 (22.04.24-28.04.24)</td>
                            <td>
                                3  (15.05.24)
                                <br>
                                <span class="km-retaken"> Пересдана: 0 (06.05.24) </span>
                            </td>
                        </tr>
                        <tr>
                            <td>18. КМ2-4 Рекурсия (Лаб.9-10, С|C++)</td>
                            <td>18</td>
                            <td>14 (13.05.24-19.05.24)</td>
                            <td>
                                4  (29.05.24)
                                <br>
                                <span class="km-retaken"> Пересдана: 0 (22.05.24) </span>
                            </td>
                        </tr>
                        <tr class="tr-odd">
                            <td>19. КМ2-5 Итоговое индивидуальное задание (2 семестр)</td>
                            <td>25</td>
                            <td>16 (27.05.24-02.06.24)</td>
                            <td>
                                0  (02.06.24)
                                <br>
                                <span class="km-not-taken"> Не учитывается: 3 (07.06.24) </span>
                            </td>
                        </tr>
                        <tr>
                            <td colspan="3">Балл текущего контроля: </td>
                            <td>1,90</td>
                        </tr>
                        <tr class="tr-odd">
                            <td colspan="2">Контрольная неделя №1</td>
                            <td>4</td>
                            <td>5,00</td>
                        </tr>
                        <tr>
                            <td colspan="2">Контрольная неделя №2</td>
                            <td>8</td>
                            <td>4,50</td>
                        </tr>
                        <tr class="tr-odd">
                            <td colspan="2">Контрольная неделя №3</td>
                            <td>12</td>
                            <td>1,80</td>
                        </tr>
                        <tr>
                            <td colspan="3"><em>Промежуточная аттестация (экзамен):</em></td>
                            <td>
                                2 (24.06.24)
                                <br>
                                <span class="sem-ppa">ППА1 - 3 (26.09.24)</span>
                            </td>
                        </tr>
                        <tr class="tr-odd">
                            <td colspan="3"><strong>Итоговая оценка:</strong></td>
                            <td style="font-weight: bold">
                                2
                                <br>
                                <span class="sem-ppa">ППА1 - 3 (не уч.)</span>
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>
    """.trimIndent()

    @Test
    fun `parseSubjects parses km-retaken, km-not-taken, sem-ppa and comma current score`() {
        val subjects = BarsHtmlParser.parseSubjects(realBarsRetakeFixtureHtml, "2023/2024, весенний")
        assertEquals(1, subjects.size)

        val subject = subjects.single()
        assertEquals("Программирование", subject.name)
        assertEquals("1.90", subject.currentControlScore)
        assertEquals("5.00", subject.controlWeek1)
        assertEquals("4.50", subject.controlWeek2)
        assertEquals("1.80", subject.controlWeek3)

        assertEquals("2 (24.06.24)", subject.intermediateGrade)
        assertEquals(listOf("ППА1 - 3 (26.09.24)"), subject.intermediatePpaList)

        assertEquals("2", subject.finalGrade)
        assertEquals(listOf("ППА1 - 3 (не уч.)"), subject.finalPpaList)

        val measures = json.decodeFromString<List<ControlMeasure>>(subject.controlMeasuresJson)
        assertEquals(5, measures.size)

        // KM 17: primary 3 (15.05.24) + km-retaken 0 (06.05.24)
        val km17 = measures[2]
        assertEquals("3", km17.grade)
        assertEquals("15.05.24", km17.dateReceived)
        assertEquals(1, km17.retakenAttempts.size)
        assertEquals("0", km17.retakenAttempts[0].grade)
        assertEquals("06.05.24", km17.retakenAttempts[0].dateReceived)
        assertTrue(km17.notTakenAttempts.isEmpty())

        // KM 18: primary 4 (29.05.24) + km-retaken 0 (22.05.24)
        val km18 = measures[3]
        assertEquals("4", km18.grade)
        assertEquals("29.05.24", km18.dateReceived)
        assertEquals(1, km18.retakenAttempts.size)
        assertEquals("0", km18.retakenAttempts[0].grade)
        assertEquals("22.05.24", km18.retakenAttempts[0].dateReceived)

        // KM 19: primary 0 (02.06.24) + km-not-taken 3 (07.06.24)
        val km19 = measures[4]
        assertEquals("0", km19.grade)
        assertEquals("02.06.24", km19.dateReceived)
        assertTrue(km19.isDebt)
        assertTrue(km19.retakenAttempts.isEmpty())
        assertEquals(1, km19.notTakenAttempts.size)
        assertEquals("3", km19.notTakenAttempts[0].grade)
        assertEquals("07.06.24", km19.notTakenAttempts[0].dateReceived)
        assertEquals("Не учитывается: 3 (07.06.24)", km19.notTakenAttempts[0].rawText)

        // Проверка расчёта средней семестровой составляющей:
        // 5*0.12 + 4*0.10 + ((3+0)/2)*0.35 + ((4+0)/2)*0.18 + 0*0.25 = 1.885
        val forecast = GradeForecastHelper.calculateForecast(measures, subject.controlType)
        assertNotNull(forecast)
        assertTrue(forecast!!.hasRetakes)
        assertEquals(1.885f, forecast.rawScore, 0.001f)
        // Округление до десятых (standard) = 1.9, совпадает с "Балл текущего контроля: 1,90"
        assertEquals(1.9, kotlin.math.round(forecast.rawScore * 10.0) / 10.0, 0.001)
    }

    @Test
    fun `parseSubjects handles multiple km-retaken and multiple sem-ppa spans`() {
        val html = """
            <table>
                <thead>
                    <tr>
                        <th>Наименование контрольного мероприятия</th>
                        <th>Вес, %</th>
                        <th>Срок проведения</th>
                        <th>Оценка, дата получения</th>
                    </tr>
                </thead>
                <tr>
                    <td>1. КМ1 Тест</td>
                    <td>100</td>
                    <td>5 нед</td>
                    <td>
                        5 (20.04.24)
                        <br>
                        <span class="km-retaken"> Пересдана: 2 (10.04.24) </span>
                        <span class="km-retaken"> Пересдана: 0 (01.04.24) </span>
                    </td>
                </tr>
                <tr>
                    <td colspan="3"><em>Промежуточная аттестация (экзамен):</em></td>
                    <td>
                        2 (15.06.24)
                        <span class="sem-ppa">ППА1 - 2 (10.09.24)</span>
                        <span class="sem-ppa">ППА2 - 4 (25.09.24)</span>
                    </td>
                </tr>
            </table>
        """.trimIndent()

        val subject = BarsHtmlParser.parseSubjects(html).single()
        assertEquals("2 (15.06.24)", subject.intermediateGrade)
        assertEquals(listOf("ППА1 - 2 (10.09.24)", "ППА2 - 4 (25.09.24)"), subject.intermediatePpaList)

        val measures = json.decodeFromString<List<ControlMeasure>>(subject.controlMeasuresJson)
        val km = measures.single()
        assertEquals("5", km.grade)
        assertEquals(2, km.retakenAttempts.size)

        // (5 + 2 + 0) / 3 = 2.3333...
        val effective = GradeForecastHelper.computeEffectiveMeasureScore(km)!!
        assertEquals(7f / 3f, effective, 0.001f)
    }

    @Test
    fun `legacy ControlMeasure json without retake fields deserializes safely`() {
        val legacyJson = """
            [{"id":"abc","name":"1. Лабораторная работа","weightPercent":50,"period":"4 нед","grade":"5","dateReceived":"01.03.24","isDebt":false}]
        """.trimIndent()
        val decoded = json.decodeFromString<List<ControlMeasure>>(legacyJson)
        assertEquals(1, decoded.size)
        assertTrue(decoded[0].retakenAttempts.isEmpty())
        assertTrue(decoded[0].notTakenAttempts.isEmpty())
        assertFalse(decoded[0].isDebt)
    }
}
