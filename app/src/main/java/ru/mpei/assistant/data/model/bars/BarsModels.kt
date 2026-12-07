package ru.mpei.assistant.data.model.bars

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val BarsModelsJson = Json { ignoreUnknownKeys = true }

@Immutable
@Serializable
data class KmRetakeEntry(
    val grade: String,
    val dateReceived: String? = null,
    val rawText: String = ""
)

@Immutable
@Serializable
data class ControlMeasure(
    val id: String,
    val name: String,
    val weightPercent: Int,
    val period: String,
    val grade: String? = null,
    val dateReceived: String? = null,
    val isDebt: Boolean = false,
    val retakenAttempts: List<KmRetakeEntry> = emptyList(),
    val notTakenAttempts: List<KmRetakeEntry> = emptyList()
)

@Immutable
@Serializable
@Entity(tableName = "bars_subjects")
data class BarsSubject(
    @PrimaryKey
    val id: String,
    val name: String,
    val teacher: String,
    val controlType: String,
    val credits: String,
    val deadline: String,
    val controlMeasuresJson: String = "[]",
    val currentControlScore: String? = null,
    val controlWeek1: String? = null,
    val controlWeek2: String? = null,
    val controlWeek3: String? = null,
    val finalGrade: String? = null,
    val semester: String = "",
    val intermediateGrade: String? = null,
    val intermediatePpaJson: String = "[]",
    val finalPpaJson: String = "[]"
) {
    @get:Ignore
    val intermediatePpaList: List<String>
        get() = parseStringList(intermediatePpaJson)

    @get:Ignore
    val finalPpaList: List<String>
        get() = parseStringList(finalPpaJson)

    private fun parseStringList(rawJson: String): List<String> {
        if (rawJson.isBlank() || rawJson == "[]") return emptyList()
        return try {
            BarsModelsJson.decodeFromString<List<String>>(rawJson)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
