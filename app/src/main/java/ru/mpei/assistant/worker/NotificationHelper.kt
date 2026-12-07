package ru.mpei.assistant.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import ru.mpei.assistant.MainActivity
import ru.mpei.assistant.data.model.absence.SubjectAbsence

data class AbsenceNotificationData(
    val title: String,
    val text: String,
    val isWarning: Boolean
)

/**
 * Чистая функция для формирования текста уведомления о новых пропусках и статусе автомата (6,25%).
 */
fun buildAbsenceNotification(
    subjectName: String,
    diffUnexcused: Int,
    diffExcused: Int,
    newAbsence: SubjectAbsence
): AbsenceNotificationData? {
    if (diffUnexcused <= 0 && diffExcused <= 0) return null

    if (diffUnexcused > 0) {
        val title = "Новый пропуск: $subjectName"
        val remaining = newAbsence.remainingAllowedPairs
        val maxAllowed = newAbsence.maxAllowedUnexcusedPairs
        val totalUnexcused = newAbsence.unexcusedPairs

        val text = when {
            !newAbsence.isAutomatAllowedByAbsences ->
                "Зафиксирован пропуск без ув. причины (+$diffUnexcused). Лимит 6,25% превышен ($totalUnexcused из макс. $maxAllowed пар). Автомат утерян!"
            remaining == 0 ->
                "Зафиксирован пропуск (+$diffUnexcused). Вы на грани лимита 6,25% ($totalUnexcused из макс. $maxAllowed пар)! Больше пропускать нельзя."
            else ->
                "Зафиксирован пропуск (+$diffUnexcused). Всего пропусков: $totalUnexcused. До потери автомата осталось: $remaining пар(ы)."
        }

        return AbsenceNotificationData(
            title = title,
            text = text,
            isWarning = !newAbsence.isAutomatAllowedByAbsences || remaining == 0
        )
    } else {
        val title = "Уважительный пропуск: $subjectName"
        val text = "В БАРС внесён пропуск по справке/уваж. причине (+$diffExcused). Всего: ${newAbsence.excusedPairs}. На автомат не влияет."
        return AbsenceNotificationData(
            title = title,
            text = text,
            isWarning = false
        )
    }
}

data class NotificationDeepLink(
    val eventId: Long = System.nanoTime(),
    val route: String,
    val barsTab: String? = null,
    val subjectName: String? = null,
    val measureName: String? = null,
    val emailId: Long? = null
)

object NotificationHelper {

    const val CHANNEL_GRADES = "channel_bars_grades"
    const val CHANNEL_ABSENCES = "channel_bars_absences"
    const val CHANNEL_EMAILS = "channel_mpei_emails"
    const val CHANNEL_LESSON_REMINDERS = "channel_lesson_reminders"

    const val EXTRA_NAVIGATE_TO = "navigate_to"
    const val EXTRA_BARS_TAB = "bars_tab"
    const val EXTRA_SUBJECT_NAME = "subject_name"
    const val EXTRA_MEASURE_NAME = "measure_name"
    const val EXTRA_EMAIL_ID = "email_id"

    const val BARS_TAB_GRADES = "grades"
    const val BARS_TAB_ABSENCES = "absences"
    const val MAX_EXTRA_TEXT_LENGTH = 200

    private val ALLOWED_ROUTES = setOf("schedule", "bars", "email", "settings", "headman")
    private val ALLOWED_BARS_TABS = setOf(BARS_TAB_GRADES, BARS_TAB_ABSENCES)

    private fun sanitizeExtraText(raw: String?): String? {
        if (raw == null) return null
        val cleaned = buildString(raw.length) {
            for (ch in raw) {
                if (ch >= ' ' && ch != '\u007F') {
                    append(ch)
                }
            }
        }.trim().take(MAX_EXTRA_TEXT_LENGTH)
        return cleaned.ifEmpty { null }
    }

    private fun buildPrivatePublicFallback(
        context: Context,
        channelId: String,
        iconRes: Int
    ) = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(iconRes)
        .setContentTitle("Spark MPEI")
        .setContentText("Новое уведомление в Spark MPEI")
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        .build()

    fun parseDeepLink(intent: Intent?): NotificationDeepLink? {
        val rawRoute = intent?.getStringExtra(EXTRA_NAVIGATE_TO)
        val rawBarsTab = intent?.getStringExtra(EXTRA_BARS_TAB)
        val subjectName = intent?.getStringExtra(EXTRA_SUBJECT_NAME)
        val measureName = intent?.getStringExtra(EXTRA_MEASURE_NAME)
        val emailId = if (intent?.hasExtra(EXTRA_EMAIL_ID) == true) {
            intent.getLongExtra(EXTRA_EMAIL_ID, -1L).takeIf { it >= 0L }
        } else null
        return parseDeepLinkFields(
            rawRoute = rawRoute,
            rawBarsTab = rawBarsTab,
            subjectName = subjectName,
            measureName = measureName,
            emailId = emailId
        )
    }

    internal fun parseDeepLinkFields(
        rawRoute: String?,
        rawBarsTab: String?,
        subjectName: String?,
        measureName: String?,
        emailId: Long?
    ): NotificationDeepLink? {
        val cleanRoute = sanitizeExtraText(rawRoute)?.lowercase() ?: return null
        val normalizedRoute = if (cleanRoute == "absences") "bars" else cleanRoute
        if (normalizedRoute !in ALLOWED_ROUTES) return null

        val barsTab = when {
            cleanRoute == "absences" -> BARS_TAB_ABSENCES
            normalizedRoute == "bars" -> {
                val candidate = sanitizeExtraText(rawBarsTab)?.lowercase()
                if (candidate != null && candidate in ALLOWED_BARS_TABS) candidate else BARS_TAB_GRADES
            }
            else -> null
        }
        return NotificationDeepLink(
            route = normalizedRoute,
            barsTab = barsTab,
            subjectName = sanitizeExtraText(subjectName),
            measureName = sanitizeExtraText(measureName),
            emailId = emailId?.takeIf { it > 0L }
        )
    }

    fun clearDeepLinkExtras(intent: Intent?) {
        intent?.removeExtra(EXTRA_NAVIGATE_TO)
        intent?.removeExtra(EXTRA_BARS_TAB)
        intent?.removeExtra(EXTRA_SUBJECT_NAME)
        intent?.removeExtra(EXTRA_MEASURE_NAME)
        intent?.removeExtra(EXTRA_EMAIL_ID)
    }

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val gradesChannel = NotificationChannel(
                CHANNEL_GRADES,
                "Оценки и БАРС",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления о выставлении новых оценок и баллов за КМ"
            }

            val absencesChannel = NotificationChannel(
                CHANNEL_ABSENCES,
                "Пропуски и автомат",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления о новых пропусках в БАРС и риске потери автомата (6,25%)"
            }

            val emailsChannel = NotificationChannel(
                CHANNEL_EMAILS,
                "Почта ОСЭП МЭИ",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления о новых письмах из деканата и от преподавателей"
            }

            val remindersChannel = NotificationChannel(
                CHANNEL_LESSON_REMINDERS,
                "Напоминания о занятиях",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Напоминания к парам и заметкам в расписании"
                enableVibration(true)
            }

            manager.createNotificationChannel(gradesChannel)
            manager.createNotificationChannel(absencesChannel)
            manager.createNotificationChannel(emailsChannel)
            manager.createNotificationChannel(remindersChannel)
        }
    }

    fun showGradeNotification(
        context: Context,
        id: Int,
        title: String,
        text: String,
        subjectName: String? = null,
        measureName: String? = null
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAVIGATE_TO, "bars")
            putExtra(EXTRA_BARS_TAB, BARS_TAB_GRADES)
            if (!subjectName.isNullOrBlank()) putExtra(EXTRA_SUBJECT_NAME, subjectName)
            if (!measureName.isNullOrBlank()) putExtra(EXTRA_MEASURE_NAME, measureName)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id xor 0x10000000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_GRADES)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                buildPrivatePublicFallback(context, CHANNEL_GRADES, android.R.drawable.ic_dialog_info)
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        manager.notify(id, notification)
    }

    fun showAbsenceNotification(
        context: Context,
        id: Int,
        title: String,
        text: String,
        isWarning: Boolean = false,
        subjectName: String? = null
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAVIGATE_TO, "bars")
            putExtra(EXTRA_BARS_TAB, BARS_TAB_ABSENCES)
            if (!subjectName.isNullOrBlank()) putExtra(EXTRA_SUBJECT_NAME, subjectName)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id xor 0x20000000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val iconRes = if (isWarning) android.R.drawable.ic_dialog_alert else android.R.drawable.ic_dialog_info

        val notification = NotificationCompat.Builder(context, CHANNEL_ABSENCES)
            .setSmallIcon(iconRes)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                buildPrivatePublicFallback(context, CHANNEL_ABSENCES, iconRes)
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        manager.notify(id, notification)
    }

    fun showEmailNotification(
        context: Context,
        id: Int,
        sender: String,
        subject: String,
        snippet: String,
        emailId: Long = id.toLong()
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAVIGATE_TO, "email")
            putExtra(EXTRA_EMAIL_ID, emailId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id xor 0x30000000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "Новое письмо: $sender"
        val body = if (snippet.isNotBlank()) "$subject\n$snippet" else subject

        val notification = NotificationCompat.Builder(context, CHANNEL_EMAILS)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(title)
            .setContentText(subject)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                buildPrivatePublicFallback(context, CHANNEL_EMAILS, android.R.drawable.ic_dialog_email)
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        manager.notify(id, notification)
    }

    fun showLessonReminderNotification(
        context: Context,
        id: Int,
        discipline: String,
        beginTime: String,
        auditorium: String?,
        noteText: String,
        minutesBefore: Int
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "schedule")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            minutesBefore == 0 -> "Пара начинается сейчас: $discipline"
            minutesBefore == 15 -> "Через 15 мин: $discipline"
            minutesBefore == 60 -> "Через 1 час: $discipline"
            minutesBefore == 120 -> "Через 2 часа: $discipline"
            minutesBefore > 0 -> "Через $minutesBefore мин: $discipline"
            else -> "Напоминание к занятию: $discipline"
        }

        val audText = if (!auditorium.isNullOrBlank()) " • ауд. $auditorium" else ""
        val timeAudLine = if (beginTime.isNotBlank()) "Начало в $beginTime$audText" else if (!auditorium.isNullOrBlank()) "Ауд. $auditorium" else ""
        val fullBody = if (noteText.isNotBlank()) {
            if (timeAudLine.isNotBlank()) "Заметка: $noteText\n$timeAudLine" else "Заметка: $noteText"
        } else timeAudLine

        val notification = NotificationCompat.Builder(context, CHANNEL_LESSON_REMINDERS)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(if (noteText.isNotBlank()) "Заметка: $noteText" else timeAudLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(fullBody))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        manager.notify(id, notification)
    }
}
