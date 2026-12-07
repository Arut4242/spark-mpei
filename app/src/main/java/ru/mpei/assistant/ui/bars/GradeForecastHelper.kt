package ru.mpei.assistant.ui.bars

import androidx.compose.runtime.Immutable
import ru.mpei.assistant.data.model.bars.ControlMeasure
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

@Immutable
enum class ForecastStatus {
    GUARANTEED,
    ACHIEVABLE,
    IMPOSSIBLE
}

@Immutable
enum class ControlKind(val tableTitle: String) {
    CREDIT("Таблица 6.3 • Зачёт"),
    DIFF_CREDIT("Таблица 6.3 • Зачёт с оценкой"),
    COURSE_PROJECT_DEFENSE("Таблица 6.4 • Защита КП/КР"),
    EXAM("Таблица 6.5 • Экзамен")
}

@Immutable
enum class ScoreModifierKind(val title: String) {
    PENALTY("Понижающий балл"),
    NEUTRAL("Без изменений"),
    BONUS("Повышающий балл")
}

@Immutable
data class AttestationOutcomeMapping(
    val attestationGrade: Int,
    val finalGrade: Int,
    val displayOutcome: String,
    val isChanged: Boolean,
    val isUpgraded: Boolean,
    val isDowngraded: Boolean,
    val isCappedByCourseWork: Boolean = false
)

@Immutable
data class ScoreModifierForecast(
    val controlKind: ControlKind,
    val modifierKind: ScoreModifierKind,
    val rangeLabel: String,
    val summary: String,
    val mappings: List<AttestationOutcomeMapping>,
    val isCappedByCourseWorkThree: Boolean
)

@Immutable
data class TargetGradeForecast(
    val targetGrade: Int,
    val targetTitle: String,
    val status: ForecastStatus,
    val requiredAverage: Float?,
    val guidance: String
)

@Immutable
data class SubjectGradeForecast(
    val rawScore: Float,
    val flooredScore: Float,
    val gradedCount: Int,
    val totalCount: Int,
    val remainingCount: Int,
    val closedWeightPercent: Int,
    val totalWeightPercent: Int,
    val hasWeights: Boolean,
    val isFullyGraded: Boolean,
    val isAutomatAchieved: Boolean,
    val hasRetakes: Boolean,
    val hasCourseWorkGradeThree: Boolean,
    val courseWorkWarning: String?,
    val scoreModifier: ScoreModifierForecast,
    val targets: List<TargetGradeForecast>
)

object GradeForecastHelper {

    // Порог автомата в НИУ «МЭИ»: балл 4.2 и выше, десятые округляются в меньшую сторону
    const val THRESHOLD_AUTOMAT_5 = 4.20f

    const val DIPLOMA_RULE_HINT =
        "В приложение к диплому выставляется последняя полученная оценка по дисциплине (если предмет изучается несколько семестров)."

    const val RULE_TWO_NEVER_UPGRADES_HINT =
        "Оценка «2» на зачёте, защите или экзамене не повышается никогда (итог всегда «2» / «не зачтено»)."

    private val COURSEWORK_SHORT_REGEX = Regex(
        """(?:^|[^А-Яа-яA-Za-z0-9])(кп|кр)(?:$|[^А-Яа-яA-Za-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Округление десятых в меньшую сторону (floor to 1 decimal place).
     * Например: 4.29 -> 4.2; 4.19 -> 4.1; 4.20 -> 4.2
     */
    fun floorToTenths(value: Float): Float {
        if (value.isNaN() || value.isInfinite()) return 0f
        return floor(value * 10f + 0.0001f) / 10f
    }

    fun classifyControlKind(controlType: String): ControlKind {
        val norm = controlType.trim().lowercase(Locale.getDefault())
        return when {
            norm.contains("зачёт с оценкой") ||
                norm.contains("зачет с оценкой") ||
                norm.contains("диф") -> ControlKind.DIFF_CREDIT

            norm.contains("зачёт") || norm.contains("зачет") -> ControlKind.CREDIT

            norm.contains("защит") ||
                norm.contains("курсов") ||
                COURSEWORK_SHORT_REGEX.containsMatchIn(norm) -> ControlKind.COURSE_PROJECT_DEFENSE

            else -> ControlKind.EXAM
        }
    }

    fun isCourseWorkMeasure(measureName: String): Boolean {
        val norm = measureName.trim().lowercase(Locale.getDefault())
        if (norm.isBlank()) return false
        return norm.contains("курсов") || COURSEWORK_SHORT_REGEX.containsMatchIn(norm)
    }

    fun hasCourseWorkWithGradeThree(measures: List<ControlMeasure>): Boolean {
        return measures.any { m ->
            if (!isCourseWorkMeasure(m.name)) return@any false
            val raw = m.grade?.trim()
            if (raw == "3") return@any true
            val parsed = parseGradeValue(raw)
            parsed != null && parsed >= 2.5f && parsed < 3.5f
        }
    }

    fun parseGradeValue(gradeStr: String?): Float? {
        if (gradeStr.isNullOrBlank() || gradeStr == "—") return null
        val clean = gradeStr.trim().lowercase(Locale.getDefault())

        // Пересдача вида "2/4" или "2->5"
        if (clean.contains("/") || clean.contains("->") || clean.contains("→")) {
            val tokens = clean.split(Regex("""[/→\->,]""")).mapNotNull { it.trim().toFloatOrNull() }
            if (tokens.size >= 2) {
                val first = tokens[0]
                val second = tokens[1]
                if (first == 2.0f && second > 2.0f) {
                    return (2.0f + second) / 2.0f
                }
            }
        }

        clean.toFloatOrNull()?.let { return it }

        return when {
            clean.contains("незач") -> 2.0f
            clean.contains("зач") -> 5.0f
            clean == "отл" -> 5.0f
            clean == "хор" -> 4.0f
            clean == "уд" || clean == "удовл" -> 3.0f
            clean == "неуд" -> 2.0f
            else -> null
        }
    }

    /**
     * Правило МЭИ: при пересдаче после 2 балл считается как:
     * (2.0 + оценка_пересдачи) / 2.0 * вес КМ
     * Например: пересдача на 5 даёт (2 + 5)/2 = 3.5
     */
    fun computeEffectiveGrade(gradeStr: String?, isRetakeFromTwo: Boolean): Float? {
        val g = parseGradeValue(gradeStr) ?: return null
        return if (isRetakeFromTwo && g > 2.0f) {
            (2.0f + g) / 2.0f
        } else {
            g
        }
    }

    /**
     * Эффективный балл КМ с учётом реальных пересдач БАРС (`km-retaken`):
     * `(currentScore + retakenScores.sum()) / (1.0 + retakenScores.size)`.
     * Попытки из `km-not-taken` в расчёте не участвуют.
     */
    fun computeEffectiveMeasureScore(
        measure: ControlMeasure,
        isSimulatorRetake: Boolean = false
    ): Float? {
        val current = parseGradeValue(measure.grade) ?: return null
        val retakenScores = measure.retakenAttempts.mapNotNull { parseGradeValue(it.grade) }
        if (retakenScores.isNotEmpty()) {
            return (current + retakenScores.sum()) / (1.0f + retakenScores.size)
        }
        return if (isSimulatorRetake && current > 2.0f) {
            (2.0f + current) / 2.0f
        } else {
            current
        }
    }

    /**
     * Расчёт понижающего / повышающего балла по таблицам Положения МЭИ (6.3, 6.4, 6.5).
     */
    fun evaluateScoreModifier(
        semesterScore: Float,
        controlType: String,
        hasCourseWorkGradeThree: Boolean = false
    ): ScoreModifierForecast {
        val controlKind = classifyControlKind(controlType)
        val tenths = (floorToTenths(semesterScore) * 10f).roundToInt().coerceIn(0, 50)

        val modifierKind: ScoreModifierKind
        val rangeLabel: String
        val baseSummary: String
        val rawMap: Map<Int, Int>

        when (controlKind) {
            ControlKind.CREDIT, ControlKind.DIFF_CREDIT -> {
                // Таблица 6.3
                when {
                    tenths < 32 -> {
                        modifierKind = ScoreModifierKind.PENALTY
                        rangeLabel = "< 3.20"
                        baseSummary = "Понижающий: с 5 на 4, с 4 на 3"
                        rawMap = mapOf(5 to 4, 4 to 3, 3 to 3, 2 to 2)
                    }
                    tenths <= 38 -> {
                        modifierKind = ScoreModifierKind.NEUTRAL
                        rangeLabel = "3.20 – 3.89"
                        baseSummary = "Без изменений"
                        rawMap = mapOf(5 to 5, 4 to 4, 3 to 3, 2 to 2)
                    }
                    tenths <= 48 -> {
                        modifierKind = ScoreModifierKind.BONUS
                        rangeLabel = "3.90 – 4.89"
                        baseSummary = "Повышающий: с 3 на 4"
                        rawMap = mapOf(5 to 5, 4 to 4, 3 to 4, 2 to 2)
                    }
                    else -> {
                        modifierKind = ScoreModifierKind.BONUS
                        rangeLabel = "4.90 – 5.00"
                        baseSummary = "Повышающий: с 3 на 4, с 4 на 5"
                        rawMap = mapOf(5 to 5, 4 to 5, 3 to 4, 2 to 2)
                    }
                }
            }

            ControlKind.EXAM, ControlKind.COURSE_PROJECT_DEFENSE -> {
                // Таблицы 6.4 (защита КП/КР) и 6.5 (экзамен)
                when {
                    tenths < 30 -> {
                        modifierKind = ScoreModifierKind.PENALTY
                        rangeLabel = "< 3.00"
                        baseSummary = "Понижающий: с 5 на 4, с 4 на 3"
                        rawMap = mapOf(5 to 4, 4 to 3, 3 to 3, 2 to 2)
                    }
                    tenths <= 37 -> {
                        modifierKind = ScoreModifierKind.PENALTY
                        rangeLabel = "3.00 – 3.79"
                        baseSummary = "Понижающий: с 5 на 4"
                        rawMap = mapOf(5 to 4, 4 to 4, 3 to 3, 2 to 2)
                    }
                    tenths <= 42 -> {
                        modifierKind = ScoreModifierKind.NEUTRAL
                        rangeLabel = "3.80 – 4.29"
                        baseSummary = "Без изменений"
                        rawMap = mapOf(5 to 5, 4 to 4, 3 to 3, 2 to 2)
                    }
                    tenths <= 48 -> {
                        modifierKind = ScoreModifierKind.BONUS
                        rangeLabel = "4.30 – 4.89"
                        baseSummary = "Повышающий: с 3 на 4"
                        rawMap = mapOf(5 to 5, 4 to 4, 3 to 4, 2 to 2)
                    }
                    else -> {
                        modifierKind = ScoreModifierKind.BONUS
                        rangeLabel = "4.90 – 5.00"
                        baseSummary = "Повышающий: с 3 на 4, с 4 на 5"
                        rawMap = mapOf(5 to 5, 4 to 5, 3 to 4, 2 to 2)
                    }
                }
            }
        }

        val isExamCapped = hasCourseWorkGradeThree && controlKind == ControlKind.EXAM
        val mappings = listOf(5, 4, 3, 2).map { attestation ->
            val unCapped = if (attestation == 2) 2 else (rawMap[attestation] ?: attestation)
            val isCapped = isExamCapped && unCapped == 5
            val finalGrade = if (isCapped) 4 else unCapped
            val displayOutcome = if (controlKind == ControlKind.CREDIT) {
                if (finalGrade >= 3) "Зачтено" else "Не зачтено"
            } else {
                finalGrade.toString()
            }
            AttestationOutcomeMapping(
                attestationGrade = attestation,
                finalGrade = finalGrade,
                displayOutcome = displayOutcome,
                isChanged = finalGrade != attestation,
                isUpgraded = finalGrade > attestation,
                isDowngraded = finalGrade < attestation,
                isCappedByCourseWork = isCapped
            )
        }

        val effectiveSummary = when {
            controlKind == ControlKind.CREDIT ->
                "$baseSummary • Для зачёта: 3/4/5 → зачтено, 2 → не зачтено"
            isExamCapped ->
                "$baseSummary • Максимум «4» из-за «3» за КР/КП"
            else -> baseSummary
        }

        return ScoreModifierForecast(
            controlKind = controlKind,
            modifierKind = modifierKind,
            rangeLabel = rangeLabel,
            summary = effectiveSummary,
            mappings = mappings,
            isCappedByCourseWorkThree = isExamCapped
        )
    }

    fun calculateForecast(
        measures: List<ControlMeasure>,
        controlType: String,
        retakeKmIds: Set<String> = emptySet()
    ): SubjectGradeForecast? {
        if (measures.isEmpty()) return null

        val totalCount = measures.size
        var gradedCount = 0
        var remainingCount = 0

        var sumWeights = 0
        var closedWeight = 0

        for (m in measures) {
            val w = if (m.weightPercent > 0) m.weightPercent else 0
            sumWeights += w
            val g = parseGradeValue(m.grade)
            if (g != null) {
                gradedCount++
                closedWeight += w
            } else {
                remainingCount++
            }
        }

        val hasWeights = sumWeights > 0
        val effectiveTotalWeight = if (hasWeights) sumWeights.toFloat() else totalCount.toFloat()
        val effectiveClosedWeight = if (hasWeights) closedWeight else ((gradedCount.toFloat() / totalCount.toFloat()) * 100).toInt()

        var rawWeightedScore = 0f
        var maxPossibleScore = 0f
        var minPassPossibleScore = 0f
        var hasRetakes = false

        for (m in measures) {
            val hasBarsRetake = m.retakenAttempts.isNotEmpty()
            val isManualRetake = !hasBarsRetake && (
                retakeKmIds.contains(m.id) ||
                    (m.isDebt && m.grade != null && m.grade != "2" && m.grade != "0") ||
                    (m.grade?.contains("/") == true)
                )
            if (hasBarsRetake || isManualRetake) hasRetakes = true
            val effectiveGrade = computeEffectiveMeasureScore(m, isSimulatorRetake = isManualRetake)
            val w = if (hasWeights) m.weightPercent.toFloat() else 1f

            if (effectiveGrade != null) {
                rawWeightedScore += (effectiveGrade * w) / effectiveTotalWeight
                maxPossibleScore += (effectiveGrade * w) / effectiveTotalWeight
                minPassPossibleScore += (effectiveGrade * w) / effectiveTotalWeight
            } else {
                val isFutureDebtRetake = m.isDebt || retakeKmIds.contains(m.id)
                val maxGrade = if (isFutureDebtRetake) 3.5f else 5.0f
                val minPassGrade = if (isFutureDebtRetake) 2.5f else 3.0f
                maxPossibleScore += (maxGrade * w) / effectiveTotalWeight
                minPassPossibleScore += (minPassGrade * w) / effectiveTotalWeight
            }
        }

        val flooredScore = floorToTenths(rawWeightedScore)
        val isFullyGraded = remainingCount == 0

        val remainingWeight = if (hasWeights) {
            (sumWeights - closedWeight).toFloat().coerceAtLeast(0f)
        } else {
            remainingCount.toFloat()
        }

        val flooredMax = floorToTenths(maxPossibleScore)
        val flooredMinPass = floorToTenths(minPassPossibleScore)

        val hasCourseWorkGradeThree = hasCourseWorkWithGradeThree(measures)
        val courseWorkWarning = if (hasCourseWorkGradeThree) {
            "За КР/КП получена оценка «3»: автомат и итоговая оценка «5» на экзамене невозможны (максимум «4»)."
        } else null

        val scoreModifier = evaluateScoreModifier(
            semesterScore = rawWeightedScore,
            controlType = controlType,
            hasCourseWorkGradeThree = hasCourseWorkGradeThree
        )

        val automatTitle = "Автомат (≥ 4.2)"
        val automatTarget = when {
            hasCourseWorkGradeThree -> TargetGradeForecast(
                targetGrade = 5,
                targetTitle = automatTitle,
                status = ForecastStatus.IMPOSSIBLE,
                requiredAverage = null,
                guidance = "Недоступно: за КР/КП получена оценка «3»"
            )

            isFullyGraded -> {
                if (flooredScore >= THRESHOLD_AUTOMAT_5) {
                    TargetGradeForecast(
                        targetGrade = 5,
                        targetTitle = automatTitle,
                        status = ForecastStatus.GUARANTEED,
                        requiredAverage = null,
                        guidance = "Автомат получен! Итоговый балл: ${String.format(Locale.US, "%.1f", flooredScore)}"
                    )
                } else {
                    TargetGradeForecast(
                        targetGrade = 5,
                        targetTitle = automatTitle,
                        status = ForecastStatus.IMPOSSIBLE,
                        requiredAverage = null,
                        guidance = "Не достигнуто (итоговый балл: ${String.format(Locale.US, "%.1f", flooredScore)})"
                    )
                }
            }

            flooredMinPass >= THRESHOLD_AUTOMAT_5 && gradedCount > 0 -> TargetGradeForecast(
                targetGrade = 5,
                targetTitle = automatTitle,
                status = ForecastStatus.GUARANTEED,
                requiredAverage = null,
                guidance = "Уже гарантировано! 🎉 Даже при тройках за оставшиеся КМ."
            )

            flooredMax < THRESHOLD_AUTOMAT_5 -> TargetGradeForecast(
                targetGrade = 5,
                targetTitle = automatTitle,
                status = ForecastStatus.IMPOSSIBLE,
                requiredAverage = null,
                guidance = "Недостижимо (максимум: ${String.format(Locale.US, "%.1f", flooredMax)})"
            )

            else -> {
                val neededScore = THRESHOLD_AUTOMAT_5 - rawWeightedScore
                val reqAvg = if (hasWeights) {
                    if (remainingWeight > 0f) {
                        (neededScore * effectiveTotalWeight) / remainingWeight
                    } else 5.0f
                } else {
                    if (remainingCount > 0) {
                        (THRESHOLD_AUTOMAT_5 * totalCount - (rawWeightedScore * totalCount)) / remainingCount.toFloat()
                    } else 5.0f
                }

                val clampedReq = reqAvg.coerceIn(2.0f, 5.0f)
                val guidance = when {
                    clampedReq >= 4.75f -> "Нужны только «5» за оставшиеся $remainingCount КМ"
                    clampedReq >= 4.15f -> "Нужны «5» и «4» (ср. балл ≥ ${String.format(Locale.US, "%.1f", clampedReq)})"
                    clampedReq >= 3.40f -> "Достаточно четвёрок (ср. балл ≥ ${String.format(Locale.US, "%.1f", clampedReq)})"
                    else -> "Достаточно сдать без двоек (ср. балл ≥ ${String.format(Locale.US, "%.1f", clampedReq)})"
                }

                TargetGradeForecast(
                    targetGrade = 5,
                    targetTitle = automatTitle,
                    status = ForecastStatus.ACHIEVABLE,
                    requiredAverage = clampedReq,
                    guidance = guidance
                )
            }
        }

        return SubjectGradeForecast(
            rawScore = rawWeightedScore,
            flooredScore = flooredScore,
            gradedCount = gradedCount,
            totalCount = totalCount,
            remainingCount = remainingCount,
            closedWeightPercent = effectiveClosedWeight,
            totalWeightPercent = if (hasWeights) sumWeights else 100,
            hasWeights = hasWeights,
            isFullyGraded = isFullyGraded,
            isAutomatAchieved = !hasCourseWorkGradeThree && flooredScore >= THRESHOLD_AUTOMAT_5 && isFullyGraded,
            hasRetakes = hasRetakes,
            hasCourseWorkGradeThree = hasCourseWorkGradeThree,
            courseWorkWarning = courseWorkWarning,
            scoreModifier = scoreModifier,
            targets = listOf(automatTarget)
        )
    }
}
