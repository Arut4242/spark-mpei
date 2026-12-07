package ru.mpei.assistant.data.parser

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import ru.mpei.assistant.data.model.bars.BarsSubject
import ru.mpei.assistant.data.model.bars.ControlMeasure
import ru.mpei.assistant.data.model.bars.KmRetakeEntry
import java.util.UUID

object BarsHtmlParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parseSubjects(html: String, semesterName: String = "Текущий семестр"): List<BarsSubject> {
        val doc: Document = Jsoup.parse(html)
        val subjectsList = mutableListOf<BarsSubject>()

        // Official BARS MPEI layout:
        // Headers have [data-bs-target="#s_ss_N"] and link directly to div#s_ss_N
        val headerElements = doc.select("[data-bs-target^=#s_ss_]")

        if (headerElements.isNotEmpty()) {
            for ((index, headerEl) in headerElements.withIndex()) {
                val targetId = headerEl.attr("data-bs-target").removePrefix("#")
                val rawText = headerEl.text().replace(Regex("\\s+"), " ").trim()
                val parsedHeader = parseHeaderDetails(rawText, index + 1)

                val collapseDiv = doc.getElementById(targetId)
                val table = collapseDiv?.selectFirst("table")

                val kmResult = if (table != null) {
                    parseKmTable(table)
                } else {
                    KmTableResult(emptyList(), null, null, null, null, null, null, emptyList(), emptyList())
                }

                val stableSem = semesterName.trim()
                val controlSuffix = if (parsedHeader.controlType.isNotBlank()) "_${parsedHeader.controlType.trim()}" else ""
                val subjectId = "${parsedHeader.name.trim()}${controlSuffix}_$stableSem"

                val subject = BarsSubject(
                    id = subjectId,
                    name = parsedHeader.name,
                    teacher = parsedHeader.teacher,
                    controlType = parsedHeader.controlType,
                    credits = parsedHeader.credits,
                    deadline = parsedHeader.deadline,
                    controlMeasuresJson = json.encodeToString(kmResult.measures),
                    currentControlScore = kmResult.currentScore,
                    controlWeek1 = kmResult.week1,
                    controlWeek2 = kmResult.week2,
                    controlWeek3 = kmResult.week3,
                    finalGrade = kmResult.finalGrade,
                    semester = semesterName,
                    intermediateGrade = kmResult.intermediateGrade,
                    intermediatePpaJson = json.encodeToString(kmResult.intermediatePpa),
                    finalPpaJson = json.encodeToString(kmResult.finalPpa)
                )
                subjectsList.add(subject)
            }
        } else {
            // Fallback for different BARS layouts
            val tables = doc.select("table")
            var idx = 0
            for (table in tables) {
                val tableText = table.text()
                if (!tableText.contains("контрольного мероприятия", ignoreCase = true) &&
                    !tableText.contains("Текущий контроль", ignoreCase = true)
                ) {
                    continue
                }
                idx++
                val kmResult = parseKmTable(table)
                val subject = BarsSubject(
                    id = "disc_${idx}_$semesterName",
                    name = "Дисциплина $idx",
                    teacher = "",
                    controlType = "",
                    credits = "",
                    deadline = "",
                    controlMeasuresJson = json.encodeToString(kmResult.measures),
                    currentControlScore = kmResult.currentScore,
                    controlWeek1 = kmResult.week1,
                    controlWeek2 = kmResult.week2,
                    controlWeek3 = kmResult.week3,
                    finalGrade = kmResult.finalGrade,
                    semester = semesterName,
                    intermediateGrade = kmResult.intermediateGrade,
                    intermediatePpaJson = json.encodeToString(kmResult.intermediatePpa),
                    finalPpaJson = json.encodeToString(kmResult.finalPpa)
                )
                subjectsList.add(subject)
            }
        }

        return subjectsList
    }

    private data class ParsedHeader(
        val name: String = "",
        val teacher: String = "",
        val controlType: String = "",
        val credits: String = "",
        val deadline: String = ""
    )

    private fun parseHeaderDetails(rawText: String, fallbackIndex: Int): ParsedHeader {
        if (rawText.isBlank()) {
            return ParsedHeader(name = "Дисциплина $fallbackIndex")
        }

        // Clean out button labels
        val text = rawText
            .replace("Развернуть всё", "")
            .replace("Развернуть", "")
            .replace("Скрыть", "")
            .replace("получить оценку ПА", "")
            .replace("график приёма КМ", "")
            .replace("график приема КМ", "")
            .replace(Regex("\\s+"), " ")
            .trim()

        val parts = text.split(",").map { it.trim() }

        val isPartContinuation = parts.getOrNull(1)?.matches(
            Regex("""^(?:часть|ч\.?|модуль|раздел|семестр)\s*\d+.*""", RegexOption.IGNORE_CASE)
        ) == true

        val name = if (isPartContinuation && parts.size >= 2) {
            "${parts[0]}, ${parts[1]}"
        } else {
            parts.getOrNull(0) ?: text
        }
        val teacherIndex = if (isPartContinuation) 2 else 1
        val teacher = parts.getOrNull(teacherIndex) ?: ""

        val controlType = parts.firstOrNull {
            it.contains("экзамен", ignoreCase = true) ||
            it.contains("зачёт", ignoreCase = true) ||
            it.contains("зачет", ignoreCase = true) ||
            it.contains("защита", ignoreCase = true)
        } ?: parts.getOrNull(teacherIndex + 1) ?: ""

        // Extract credits (e.g. "4 ЗЕ" or "4ЗЕ")
        val zeMatch = Regex("""(\d+\s*ЗЕ)""", RegexOption.IGNORE_CASE).find(text)
        val credits = zeMatch?.groupValues?.get(1)?.trim() ?: ""

        // Extract deadline (e.g. "сдать до 23.12.2026")
        val deadlineMatch = Regex("""(сдать до\s*\d{2}\.\d{2}\.\d{4})""", RegexOption.IGNORE_CASE).find(text)
        val deadline = deadlineMatch?.groupValues?.get(1)?.trim() ?: ""

        return ParsedHeader(
            name = name.removeSuffix(".").trim(),
            teacher = if (teacher == controlType || teacher.contains("ЗЕ")) "" else teacher,
            controlType = controlType,
            credits = credits,
            deadline = deadline
        )
    }

    private data class KmTableResult(
        val measures: List<ControlMeasure>,
        val currentScore: String?,
        val week1: String?,
        val week2: String?,
        val week3: String?,
        val finalGrade: String?,
        val intermediateGrade: String? = null,
        val intermediatePpa: List<String> = emptyList(),
        val finalPpa: List<String> = emptyList()
    )

    private fun extractPrimaryCellText(cell: Element?): String {
        if (cell == null) return ""
        val cloned = cell.clone()
        cloned.select("span.km-retaken, span.km-not-taken, span.sem-ppa").remove()
        return cloned.text().replace(Regex("\\s+"), " ").trim()
    }

    private fun parseAttemptEntry(rawSpanText: String): KmRetakeEntry? {
        val cleanRaw = rawSpanText.replace(Regex("\\s+"), " ").trim()
        if (cleanRaw.isBlank()) return null

        val valuePart = cleanRaw.substringAfter(':', cleanRaw).trim()
        val match = Regex("""^(\d+(?:[.,]\d+)?)\s*(?:\(([^)]+)\))?""").find(valuePart)
            ?: Regex("""(\d+(?:[.,]\d+)?)\s*(?:\(([^)]+)\))?""").find(valuePart)
            ?: return null

        val grade = match.groupValues.getOrNull(1)?.replace(',', '.')?.trim().orEmpty()
        if (grade.isBlank()) return null
        val date = match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }

        return KmRetakeEntry(
            grade = grade,
            dateReceived = date,
            rawText = cleanRaw
        )
    }

    private fun parseKmTable(table: Element): KmTableResult {
        val measures = mutableListOf<ControlMeasure>()
        var currentScore: String? = null
        var week1: String? = null
        var week2: String? = null
        var week3: String? = null
        var intermediateGrade: String? = null
        val intermediatePpa = mutableListOf<String>()
        var finalGrade: String? = null
        val finalPpa = mutableListOf<String>()

        val rows = table.select("tr")
        for (row in rows) {
            val cols = row.select("td, th")
            if (cols.isEmpty()) continue

            val firstColText = cols[0].text().trim()

            when {
                firstColText.contains("Балл текущего контроля", ignoreCase = true) -> {
                    currentScore = cols.lastOrNull()?.text()?.trim()?.replace(',', '.')?.takeIf { it.isNotBlank() }
                }
                firstColText.contains("Контрольная неделя №1", ignoreCase = true) -> {
                    week1 = cols.lastOrNull()?.text()?.trim()?.replace(',', '.')?.takeIf { it.isNotBlank() }
                }
                firstColText.contains("Контрольная неделя №2", ignoreCase = true) -> {
                    week2 = cols.lastOrNull()?.text()?.trim()?.replace(',', '.')?.takeIf { it.isNotBlank() }
                }
                firstColText.contains("Контрольная неделя №3", ignoreCase = true) -> {
                    week3 = cols.lastOrNull()?.text()?.trim()?.replace(',', '.')?.takeIf { it.isNotBlank() }
                }
                firstColText.contains("Промежуточная аттестация", ignoreCase = true) -> {
                    val attCol = cols.lastOrNull()
                    intermediateGrade = extractPrimaryCellText(attCol).ifBlank { null }
                    attCol?.select("span.sem-ppa")?.forEach { span ->
                        val text = span.text().replace(Regex("\\s+"), " ").trim()
                        if (text.isNotBlank()) intermediatePpa.add(text)
                    }
                }
                firstColText.contains("Итоговая оценка", ignoreCase = true) -> {
                    val finalCol = cols.lastOrNull()
                    finalGrade = extractPrimaryCellText(finalCol).ifBlank { null }
                    finalCol?.select("span.sem-ppa")?.forEach { span ->
                        val text = span.text().replace(Regex("\\s+"), " ").trim()
                        if (text.isNotBlank()) finalPpa.add(text)
                    }
                }
                // Check if row is a Control Measure (e.g., "1. Контрольное задание 1")
                firstColText.matches(Regex("""^\d+\..*""")) -> {
                    val name = firstColText.replace("(критерии)", "").trim()
                    val weightStr = cols.getOrNull(1)?.text()?.replace("%", "")?.trim() ?: "0"
                    val weight = weightStr.toIntOrNull() ?: 0
                    val period = cols.getOrNull(2)?.text()?.trim() ?: ""

                    val gradeCol = cols.getOrNull(3)
                    val gradeText = extractPrimaryCellText(gradeCol)

                    var gradeVal: String? = null
                    var dateVal: String? = null

                    if (gradeText.isNotBlank()) {
                        val match = Regex("""^(\d+(?:[.,]\d+)?)\s*(?:\((.*?)\))?""").find(gradeText)
                        if (match != null) {
                            gradeVal = match.groupValues.getOrNull(1)?.replace(',', '.')
                            dateVal = match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }
                        } else {
                            gradeVal = gradeText
                        }
                    }

                    val retakenAttempts = gradeCol?.select("span.km-retaken")
                        ?.mapNotNull { parseAttemptEntry(it.text()) }
                        .orEmpty()

                    val notTakenAttempts = gradeCol?.select("span.km-not-taken")
                        ?.mapNotNull { parseAttemptEntry(it.text()) }
                        .orEmpty()

                    val isDebt = gradeVal == "2" ||
                            gradeVal == "0" ||
                            row.attr("class").contains("danger", ignoreCase = true) ||
                            gradeCol?.attr("style")?.contains("red", ignoreCase = true) == true ||
                            row.attr("style").contains("#f", ignoreCase = true)

                    measures.add(
                        ControlMeasure(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            weightPercent = weight,
                            period = period,
                            grade = gradeVal,
                            dateReceived = dateVal,
                            isDebt = isDebt,
                            retakenAttempts = retakenAttempts,
                            notTakenAttempts = notTakenAttempts
                        )
                    )
                }
            }
        }

        return KmTableResult(
            measures = measures,
            currentScore = currentScore,
            week1 = week1,
            week2 = week2,
            week3 = week3,
            finalGrade = finalGrade,
            intermediateGrade = intermediateGrade,
            intermediatePpa = intermediatePpa,
            finalPpa = finalPpa
        )
    }
}
