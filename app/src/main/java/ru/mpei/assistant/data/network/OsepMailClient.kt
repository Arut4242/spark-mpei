package ru.mpei.assistant.data.network

import com.sun.mail.imap.IMAPFolder
import com.sun.mail.imap.IMAPStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import ru.mpei.assistant.data.model.email.EmailAttachment
import ru.mpei.assistant.data.model.email.EmailAttachmentParser
import ru.mpei.assistant.data.model.email.EmailMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Properties
import java.util.concurrent.atomic.AtomicInteger
import javax.mail.AuthenticationFailedException
import javax.mail.FetchProfile
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.UIDFolder
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeUtility
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

data class EmailPageResult(
    val emails: List<EmailMessage>,
    val oldestMessageNumber: Int,
    val hasMore: Boolean,
    val totalMessages: Int
)

data class InboxStatus(
    val totalMessages: Int,
    val unseenCount: Int,
    val newestUid: Long
)

class OsepMailClient {

    private val mimeMultipartAny = "multipart" + "/" + "*"
    private val mimeTextAny = "text" + "/" + "*"

    private val imapHost = "mail.mpei.ru"
    private val imapPort = 993

    internal fun createSession(host: String = imapHost): Session {
        val sslContext = try {
            ru.mpei.assistant.security.MpeiCertificates.createMpeiSslContext(host)
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.e("OSEP_MAIL", "Critical TLS error: Failed to create MPEI SSL Context for $host", e)
            throw SecurityException("Не удалось создать доверенный SSLContext для почтового сервера $host. Соединение отклонено в целях безопасности.", e)
        }

        val props = Properties().apply {
            put("mail.store.protocol", "imaps")
            put("mail.imaps.host", host)
            put("mail.imaps.port", "$imapPort")
            put("mail.imaps.ssl.enable", "true")
            put("mail.imaps.timeout", "30000")
            put("mail.imaps.connectiontimeout", "30000")
            // Внимание: свойство mail.imaps.ssl.trust строго исключено, так как его использование отключает
            // полноценную валидацию цепочки сертификатов удостоверяющего центра в JavaMail.
            put("mail.imaps.ssl.checkserveridentity", "true")
            put("mail.imaps.ssl.socketFactory", sslContext.socketFactory)
            put("mail.imaps.ssl.socketFactory.fallback", "false")
            put("mail.mime.decodefilename", "true")
            put("mail.mime.decodeparameters", "true")
            put("mail.mime.multipart.allowempty", "true")
        }
        return Session.getInstance(props)
    }

    private fun connectStore(session: Session, login: String, pass: String): IMAPStore {
        val store = session.getStore("imaps") as IMAPStore
        val cleanLogin = login.trim()
        ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "Connecting to IMAP $imapHost:$imapPort...")

        try {
            store.connect(imapHost, imapPort, cleanLogin, pass)
            ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "IMAP connection successful")
            return store
        } catch (e: AuthenticationFailedException) {
            ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "Authentication failed, retrying with domain prefix...")
            // Если авторизация по чистому логину не прошла, пробуем с доменным префиксом mpei\логин
            if (!cleanLogin.contains("\\") && !cleanLogin.contains("@")) {
                try {
                    store.connect(imapHost, imapPort, "mpei\\$cleanLogin", pass)
                    ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "IMAP connection successful with domain prefix")
                    return store
                } catch (e2: Exception) {
                    ru.mpei.assistant.util.AppLogger.e("OSEP_MAIL", "Secondary auth failed with domain prefix", e2)
                }
            }
            ru.mpei.assistant.util.AppLogger.e("OSEP_MAIL", "IMAP AuthenticationFailedException", e)
            throw e
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.e("OSEP_MAIL", "IMAP connection exception ($imapHost:$imapPort)", e)
            throw e
        }
    }

    suspend fun testConnection(login: String, pass: String): Result<Boolean> = withContext(Dispatchers.IO) {
        var store: IMAPStore? = null
        var inbox: Folder? = null
        try {
            ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "testConnection started")
            val session = createSession()
            store = connectStore(session, login, pass)
            inbox = store.getFolder("INBOX")
            val exists = inbox.exists()
            ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "testConnection success: INBOX exists=$exists")
            Result.success(exists)
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.e("OSEP_MAIL", "testConnection failed", e)
            Result.failure(e)
        } finally {
            try { inbox?.close(false) } catch (_: Exception) {}
            try { store?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Быстрая и легковесная проверка папки INBOX без скачивания и разбора тел писем.
     * Запрашивает только число сообщений, число непрочитанных и UID самого свежего сообщения.
     */
    suspend fun checkInboxStatus(login: String, pass: String): Result<InboxStatus> = withContext(Dispatchers.IO) {
        var store: IMAPStore? = null
        var inbox: Folder? = null
        try {
            ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "checkInboxStatus started")
            val session = createSession()
            store = connectStore(session, login, pass)
            inbox = store.getFolder("INBOX")
            inbox.open(Folder.READ_ONLY)

            val total = inbox.messageCount
            val unseen = inbox.unreadMessageCount
            val imapFolder = inbox as? IMAPFolder

            val newestUid = if (total > 0 && imapFolder != null) {
                val lastMsg = inbox.getMessage(total)
                imapFolder.getUID(lastMsg)
            } else 0L

            ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "checkInboxStatus result: total=$total, unseen=$unseen, newestUid=$newestUid")
            Result.success(InboxStatus(total, unseen, newestUid))
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "checkInboxStatus failed: ${e.message}")
            Result.failure(e)
        } finally {
            try { inbox?.close(false) } catch (_: Exception) {}
            try { store?.close() } catch (_: Exception) {}
        }
    }

    suspend fun fetchEmailsPage(
        login: String,
        pass: String,
        beforeMessageNumber: Int? = null,
        pageSize: Int = 25,
        cachedEmails: Map<Long, EmailMessage> = emptyMap()
    ): Result<EmailPageResult> = withContext(Dispatchers.IO) {
        var store: IMAPStore? = null
        var inbox: Folder? = null
        try {
            ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "fetchEmailsPage started, beforeMsg=$beforeMessageNumber, pageSize=$pageSize")
            val session = createSession()
            store = connectStore(session, login, pass)
            inbox = store.getFolder("INBOX")
            inbox.open(Folder.READ_ONLY)

            val imapFolder = inbox as? IMAPFolder
            val totalMessages = inbox.messageCount
            ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "INBOX opened, totalMessages=$totalMessages")
            if (totalMessages == 0) {
                return@withContext Result.success(
                    EmailPageResult(
                        emails = emptyList(),
                        oldestMessageNumber = 1,
                        hasMore = false,
                        totalMessages = 0
                    )
                )
            }

            val end = if (beforeMessageNumber == null) {
                totalMessages
            } else {
                (beforeMessageNumber - 1).coerceAtMost(totalMessages)
            }

            if (end < 1) {
                return@withContext Result.success(
                    EmailPageResult(
                        emails = emptyList(),
                        oldestMessageNumber = 1,
                        hasMore = false,
                        totalMessages = totalMessages
                    )
                )
            }

            val start = (end - pageSize + 1).coerceAtLeast(1)
            val messages = inbox.getMessages(start, end)

            // Batch-fetch headers/envelopes and flags in a single IMAP command
            try {
                val fp = FetchProfile().apply {
                    add(FetchProfile.Item.ENVELOPE)
                    add(FetchProfile.Item.FLAGS)
                    add(FetchProfile.Item.CONTENT_INFO)
                    add(UIDFolder.FetchProfileItem.UID)
                }
                inbox.fetch(messages, fp)
                ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "Batch fetched envelope for ${messages.size} messages ($start..$end)")
            } catch (e: Exception) {
                ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "Batch fetch envelope non-critical warning: ${e.message}")
            }

            val emailList = mutableListOf<EmailMessage>()
            // Parse from newest to oldest within this batch
            for (i in messages.indices.reversed()) {
                val msg = messages[i]
                try {
                    val uid = imapFolder?.getUID(msg) ?: msg.messageNumber.toLong()
                    val cached = cachedEmails[uid]
                    if (cached != null) {
                        // Если письмо уже прочитано на устройстве — не сбрасываем в непрочитанные
                        val isUnread = if (!cached.isUnread) {
                            false
                        } else {
                            try { !msg.isSet(Flags.Flag.SEEN) } catch (_: Exception) { cached.isUnread }
                        }
                        emailList.add(cached.copy(isUnread = isUnread))
                    } else {
                        emailList.add(parseMessage(msg, uid, isLightweight = true))
                    }
                } catch (e: Exception) {
                    ru.mpei.assistant.util.AppLogger.e("OSEP_MAIL", "Error parsing message #$i", e)
                }
            }

            val hasMore = start > 1
            ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "fetchEmailsPage complete: ${emailList.size} emails, oldestMsg=$start, hasMore=$hasMore")
            Result.success(
                EmailPageResult(
                    emails = emailList,
                    oldestMessageNumber = start,
                    hasMore = hasMore,
                    totalMessages = totalMessages
                )
            )
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.e("OSEP_MAIL", "fetchEmailsPage failed critically", e)
            Result.failure(e)
        } finally {
            try { inbox?.close(false) } catch (_: Exception) {}
            try { store?.close() } catch (_: Exception) {}
        }
    }

    suspend fun fetchInbox(
        login: String,
        pass: String,
        limit: Int = 25,
        cachedEmails: Map<Long, EmailMessage> = emptyMap()
    ): Result<List<EmailMessage>> {
        return fetchEmailsPage(
            login = login,
            pass = pass,
            beforeMessageNumber = null,
            pageSize = limit,
            cachedEmails = cachedEmails
        ).map { it.emails }
    }

    suspend fun markMessageAsRead(login: String, pass: String, uid: Long): Result<Unit> = withContext(Dispatchers.IO) {
        var store: IMAPStore? = null
        var inbox: Folder? = null
        try {
            val session = createSession()
            store = connectStore(session, login, pass)
            inbox = store.getFolder("INBOX")
            inbox.open(Folder.READ_WRITE)
            val imapFolder = inbox as? IMAPFolder ?: throw IllegalStateException("Папка не поддерживает IMAP")

            val msg = imapFolder.getMessageByUID(uid)
            if (msg != null) {
                msg.setFlag(Flags.Flag.SEEN, true)
                ru.mpei.assistant.util.AppLogger.i("OSEP_MAIL", "Marked message UID=$uid as SEEN on server")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "Failed to mark message UID=$uid as SEEN: ${e.message}")
            Result.failure(e)
        } finally {
            try { inbox?.close(true) } catch (_: Exception) {}
            try { store?.close() } catch (_: Exception) {}
        }
    }

    suspend fun fetchMessageByUid(login: String, pass: String, uid: Long): Result<EmailMessage> = withContext(Dispatchers.IO) {
        var store: IMAPStore? = null
        var inbox: Folder? = null
        try {
            val session = createSession()
            store = connectStore(session, login, pass)
            inbox = store.getFolder("INBOX")
            inbox.open(Folder.READ_ONLY)
            val imapFolder = inbox as? IMAPFolder ?: throw IllegalStateException("Папка не поддерживает IMAP")

            val msg = imapFolder.getMessageByUID(uid)
                ?: throw IllegalArgumentException("Письмо UID=$uid не найдено на сервере")

            val email = parseMessage(msg, uid, isLightweight = false)
            Result.success(email)
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.e("OSEP_MAIL", "fetchMessageByUid failed for UID=$uid", e)
            Result.failure(e)
        } finally {
            try { inbox?.close(false) } catch (_: Exception) {}
            try { store?.close() } catch (_: Exception) {}
        }
    }

    private fun parseMessage(msg: Message, uid: Long, isLightweight: Boolean = false): EmailMessage {
        val rawSubject = try { msg.subject } catch (_: Exception) { null } ?: "(Без темы)"
        val cleanSubject = try {
            MimeUtility.decodeText(rawSubject)
        } catch (_: Exception) {
            rawSubject
        }

        val fromArray = try { msg.from } catch (_: Exception) { null }
        val firstAddr = fromArray?.firstOrNull() as? InternetAddress
        val rawSenderName = try { firstAddr?.personal } catch (_: Exception) { null }
        val cleanSenderName = if (!rawSenderName.isNullOrBlank()) {
            try { MimeUtility.decodeText(rawSenderName) } catch (_: Exception) { rawSenderName }
        } else {
            try { firstAddr?.address } catch (_: Exception) { null } ?: "Неизвестный"
        }
        val senderEmail = try { firstAddr?.address } catch (_: Exception) { null } ?: ""
        val fullSender = if (cleanSenderName != senderEmail) "$cleanSenderName <$senderEmail>" else senderEmail

        // Recipient
        val toRecipients = try {
            msg.getRecipients(Message.RecipientType.TO)
        } catch (_: Exception) { null }
        val cleanRecipient = if (!toRecipients.isNullOrEmpty()) {
            toRecipients.joinToString("; ") { addr ->
                if (addr is InternetAddress) {
                    val name = try { addr.personal } catch (_: Exception) { null }
                    val decodedName = if (!name.isNullOrBlank()) {
                        try { MimeUtility.decodeText(name) } catch (_: Exception) { name }
                    } else ""
                    if (decodedName.isNotBlank()) decodedName else (try { addr.address } catch (_: Exception) { "" } ?: "")
                } else {
                    addr.toString()
                }
            }
        } else ""

        // Urgency
        val importance = try { msg.getHeader("Importance")?.firstOrNull() } catch (_: Exception) { null }
        val priority = try { msg.getHeader("X-Priority")?.firstOrNull() } catch (_: Exception) { null }
        val isUrgent = importance?.contains("high", ignoreCase = true) == true ||
                       priority?.contains("1") == true || priority?.contains("2") == true

        val dateMillis = try {
            (msg.receivedDate ?: msg.sentDate)?.time ?: System.currentTimeMillis()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
        val isUnread = try { !msg.isSet(Flags.Flag.SEEN) } catch (_: Exception) { false }

        if (isLightweight) {
            val snippet = extractSnippet(msg)
            val rawContentType = try { msg.contentType } catch (_: Exception) { "" } ?: ""
            val hasAttachments = rawContentType.contains("multipart/mixed", ignoreCase = true) ||
                    rawContentType.contains("application/", ignoreCase = true)
            return EmailMessage(
                id = uid,
                sender = fullSender,
                senderName = cleanSenderName,
                senderEmail = senderEmail,
                recipient = cleanRecipient,
                subject = cleanSubject,
                snippet = snippet,
                bodyText = "",
                bodyHtml = null,
                dateMillis = dateMillis,
                isUnread = isUnread,
                hasAttachments = hasAttachments,
                attachmentsJson = "[]",
                isUrgent = isUrgent
            )
        }

        val (rawBodyText, bodyHtml) = try {
            extractBody(msg)
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "Failed to extract body for msg UID=$uid: ${e.message}")
            Pair("(Не удалось прочитать содержимое)", null)
        }

        // Если обычный текст пустой, но есть HTML — генерируем понятный текст с таблицами и переносами
        val bodyText = if (rawBodyText.isBlank() && !bodyHtml.isNullOrBlank()) {
            cleanHtmlToPlainText(bodyHtml)
        } else {
            rawBodyText
        }

        val effectiveText = when {
            bodyText.isNotBlank() && (bodyHtml.isNullOrBlank() || bodyText.length >= 30) -> bodyText
            !bodyHtml.isNullOrBlank() -> {
                val fromHtml = cleanHtmlToPlainText(bodyHtml)
                if (fromHtml.isNotBlank()) fromHtml else bodyText
            }
            else -> bodyText
        }
        val snippet = effectiveText
            .trim()
            .replace(Regex("""^[\|\s]+"""), "")
            .replace("\\s+".toRegex(), " ")
            .take(140)

        // Attachments extraction
        val attachments = mutableListOf<EmailAttachment>()
        val indexTracker = AtomicInteger(0)
        try {
            extractAttachments(msg, attachments, indexTracker)
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "Failed to extract attachments for msg UID=$uid: ${e.message}")
        }
        val hasAttachments = attachments.isNotEmpty() || (try { hasAttachments(msg) } catch (_: Exception) { false })
        val attachmentsJson = EmailAttachmentParser.toJson(attachments)

        return EmailMessage(
            id = uid,
            sender = fullSender,
            senderName = cleanSenderName,
            senderEmail = senderEmail,
            recipient = cleanRecipient,
            subject = cleanSubject,
            snippet = snippet,
            bodyText = bodyText,
            bodyHtml = bodyHtml,
            dateMillis = dateMillis,
            isUnread = isUnread,
            hasAttachments = hasAttachments,
            attachmentsJson = attachmentsJson,
            isUrgent = isUrgent
        )
    }

    suspend fun downloadAttachment(
        login: String,
        pass: String,
        messageUid: Long,
        fileName: String,
        partIndex: Int,
        targetFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        var store: IMAPStore? = null
        var inbox: Folder? = null
        try {
            val session = createSession()
            store = connectStore(session, login, pass)
            inbox = store.getFolder("INBOX")
            inbox.open(Folder.READ_ONLY)
            val imapFolder = inbox as? IMAPFolder ?: throw IllegalStateException("Папка не поддерживает IMAP")

            val msg = imapFolder.getMessageByUID(messageUid)
                ?: throw IllegalArgumentException("Письмо UID=$messageUid не найдено на сервере")

            val part = findAttachmentPart(msg, fileName, partIndex)
                ?: throw IllegalArgumentException("Вложение '$fileName' не найдено")

            targetFile.parentFile?.mkdirs()
            val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
            try {
                part.inputStream.use { input ->
                    tempFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var totalRead = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            totalRead += read
                            if (totalRead > MAX_ATTACHMENT_BYTES) {
                                throw IOException("Размер вложения '$fileName' превышает лимит 50 МБ")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                Result.success(targetFile)
            } catch (e: Exception) {
                try {
                    if (tempFile.exists()) tempFile.delete()
                } catch (_: Exception) {}
                throw e
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try { inbox?.close(false) } catch (_: Exception) {}
            try { store?.close() } catch (_: Exception) {}
        }
    }

    private fun findAttachmentPart(
        part: Part,
        targetFileName: String,
        targetIndex: Int,
        currentIndex: AtomicInteger = AtomicInteger(0)
    ): Part? {
        if (part.isMimeType(mimeMultipartAny)) {
            val mp = part.content as? Multipart ?: return null
            for (i in 0 until mp.count) {
                val bp = mp.getBodyPart(i)
                val found = findAttachmentPart(bp, targetFileName, targetIndex, currentIndex)
                if (found != null) return found
            }
        } else {
            val disposition = try { part.disposition } catch (_: Exception) { null }
            val isAttachment = Part.ATTACHMENT.equals(disposition, ignoreCase = true)
            val cleanName = resolveFileName(part)

            if (isAttachment || (!cleanName.isNullOrBlank() && !part.isMimeType("text/plain") && !part.isMimeType("text/html"))) {
                val thisIndex = currentIndex.getAndIncrement()
                if (cleanName.equals(targetFileName, ignoreCase = true) || thisIndex == targetIndex) {
                    return part
                }
            }
        }
        return null
    }

    private fun extractAttachments(
        part: Part,
        result: MutableList<EmailAttachment>,
        indexTracker: AtomicInteger
    ) {
        try {
            if (part.isMimeType(mimeMultipartAny)) {
                val mp = part.content as? Multipart ?: return
                for (i in 0 until mp.count) {
                    val bp = mp.getBodyPart(i)
                    extractAttachments(bp, result, indexTracker)
                }
            } else {
                val disposition = try { part.disposition } catch (_: Exception) { null }
                val isAttachment = Part.ATTACHMENT.equals(disposition, ignoreCase = true)
                val isInline = Part.INLINE.equals(disposition, ignoreCase = true)
                val cleanName = resolveFileName(part)

                val isNonBody = !part.isMimeType("text/plain") && !part.isMimeType("text/html")
                if (isAttachment || (isInline && !cleanName.isNullOrBlank()) || (!cleanName.isNullOrBlank() && isNonBody) || (isAttachment && isNonBody)) {
                    val finalName = cleanName ?: "Вложение_${indexTracker.get() + 1}${guessExtension(part)}"
                    val rawContentType = part.contentType ?: "application/octet-stream"
                    val cleanMime = rawContentType.substringBefore(";").trim().lowercase()
                    val size = part.size.toLong().coerceAtLeast(0L)

                    result.add(
                        EmailAttachment(
                            fileName = finalName,
                            sizeBytes = size,
                            mimeType = cleanMime,
                            partIndex = indexTracker.getAndIncrement()
                        )
                    )
                }
            }
        } catch (_: Exception) {}
    }

    private fun resolveFileName(part: Part): String? {
        var name: String? = null
        try {
            name = part.fileName
        } catch (_: Exception) {}

        if (name.isNullOrBlank()) {
            try {
                val dispositionHeaders = part.getHeader("Content-Disposition")
                if (!dispositionHeaders.isNullOrEmpty()) {
                    for (h in dispositionHeaders) {
                        name = parseFilenameFromHeader(h)
                        if (!name.isNullOrBlank()) break
                    }
                }
            } catch (_: Exception) {}
        }

        if (name.isNullOrBlank()) {
            try {
                val typeHeaders = part.getHeader("Content-Type")
                if (!typeHeaders.isNullOrEmpty()) {
                    for (h in typeHeaders) {
                        name = parseFilenameFromHeader(h)
                        if (!name.isNullOrBlank()) break
                    }
                }
            } catch (_: Exception) {}
        }

        if (name.isNullOrBlank()) return null

        name = try {
            MimeUtility.decodeText(name)
        } catch (_: Exception) {
            name
        }

        if (name.contains("%")) {
            name = try {
                URLDecoder.decode(name, "UTF-8")
            } catch (_: Exception) {
                name
            }
        }

        return name.trim().replace("\"", "").replace("'", "").replace("\r", "").replace("\n", "")
    }

    private fun parseFilenameFromHeader(header: String): String? {
        val patterns = listOf(
            """filename\*=(?:[uU][tT][fF]-8''|[^']*'')?([^;\r\n]+)""".toRegex(),
            """filename\s*=\s*["']?([^;"'\r\n]+)["']?""".toRegex(RegexOption.IGNORE_CASE),
            """name\*=(?:[uU][tT][fF]-8''|[^']*'')?([^;\r\n]+)""".toRegex(),
            """name\s*=\s*["']?([^;"'\r\n]+)["']?""".toRegex(RegexOption.IGNORE_CASE)
        )
        for (pattern in patterns) {
            val match = pattern.find(header)
            if (match != null && match.groupValues.size > 1) {
                val raw = match.groupValues[1].trim()
                if (raw.isNotBlank()) return raw
            }
        }
        return null
    }

    private fun guessExtension(part: Part): String {
        val type = try { part.contentType?.lowercase() ?: "" } catch (_: Exception) { "" }
        return when {
            type.contains("pdf") -> ".pdf"
            type.contains("word") || type.contains("docx") -> ".docx"
            type.contains("msword") -> ".doc"
            type.contains("excel") || type.contains("spreadsheet") || type.contains("xlsx") -> ".xlsx"
            type.contains("powerpoint") || type.contains("presentation") -> ".pptx"
            type.contains("zip") -> ".zip"
            type.contains("jpeg") || type.contains("jpg") -> ".jpg"
            type.contains("png") -> ".png"
            type.contains("text/plain") -> ".txt"
            else -> ""
        }
    }

    private fun hasAttachments(part: Part): Boolean {
        return try {
            if (part.isMimeType(mimeMultipartAny)) {
                val mp = part.content as? Multipart ?: return false
                for (i in 0 until mp.count) {
                    val bp = mp.getBodyPart(i)
                    if (hasAttachments(bp)) return true
                }
                false
            } else {
                val name = resolveFileName(part)
                val isAtt = Part.ATTACHMENT.equals(part.disposition, ignoreCase = true)
                isAtt || (!name.isNullOrBlank() && !part.isMimeType("text/plain") && !part.isMimeType("text/html"))
            }
        } catch (_: Exception) {
            false
        }
    }

    internal fun extractBody(part: Part): Pair<String, String?> {
        // 1. Single-part text/plain
        if (part.isMimeType("text/plain")) {
            val content = readPartString(part)
            return Pair(content, null)
        }

        // 2. Single-part text/html
        if (part.isMimeType("text/html")) {
            val html = readPartString(part)
            val plain = cleanHtmlToPlainText(html)
            return Pair(plain, html)
        }

        // 3. Forwarded / encapsulated email (message/rfc822)
        if (part.isMimeType("message/rfc822")) {
            val nested = try { part.content as? Part } catch (_: Exception) { null }
            if (nested != null) {
                return extractBody(nested)
            }
        }

        // 4. Multipart structures (alternative, related, mixed, etc.)
        if (part.isMimeType(mimeMultipartAny)) {
            val mp = try {
                part.content as? Multipart
            } catch (e: Exception) {
                ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "Failed to parse multipart content: ${e.message}")
                null
            }

            if (mp != null) {
                var plainText = ""
                var htmlText: String? = null

                for (i in 0 until mp.count) {
                    val bp = try { mp.getBodyPart(i) } catch (_: Exception) { null } ?: continue
                    val disposition = try { bp.disposition } catch (_: Exception) { null }
                    val isAttachment = Part.ATTACHMENT.equals(disposition, ignoreCase = true)

                    // Skip parts explicitly marked as attachments unless they are text parts
                    if (isAttachment && !bp.isMimeType("text/plain") && !bp.isMimeType("text/html")) {
                        continue
                    }

                    if (bp.isMimeType("text/plain")) {
                        val text = readPartString(bp)
                        if (text.isNotBlank() && plainText.isBlank()) {
                            plainText = text
                        }
                    } else if (bp.isMimeType("text/html")) {
                        val html = readPartString(bp)
                        if (html.isNotBlank() && htmlText.isNullOrBlank()) {
                            htmlText = html
                        }
                    } else if (bp.isMimeType(mimeMultipartAny) || bp.isMimeType("message/rfc822")) {
                        val sub = extractBody(bp)
                        if (plainText.isBlank() && sub.first.isNotBlank()) {
                            plainText = sub.first
                        }
                        if (htmlText.isNullOrBlank() && !sub.second.isNullOrBlank()) {
                            htmlText = sub.second
                        }
                    }
                }

                // If plain text is blank/whitespace but html is present, extract clean text from HTML
                if (plainText.isBlank() && !htmlText.isNullOrBlank()) {
                    plainText = cleanHtmlToPlainText(htmlText)
                }

                return Pair(plainText, htmlText)
            }
        }

        // 5. Fallback for text MIME types
        if (part.isMimeType(mimeTextAny)) {
            val text = readPartString(part)
            return Pair(text, null)
        }

        return Pair("", null)
    }

    internal fun readPartString(part: Part): String {
        val rawContentType = try { part.contentType } catch (_: Exception) { null }
        val isHtml = try { part.isMimeType("text/html") } catch (_: Exception) { false }

        // 1. Всегда читаем сырые байты (после декодирования Content-Transfer-Encoding),
        // чтобы обойти дефолтный ISO-8859-1 в JavaMail part.content
        try {
            val rawBytes = part.inputStream?.use { readStreamBounded(it, MAX_TEXT_PART_BYTES) }
            if (rawBytes != null) {
                val decoded = decodeEmailPartBytes(rawBytes, rawContentType, isHtml)
                if (decoded.isNotEmpty()) return decoded
            }
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "part.inputStream reading failed: ${e.message}")
        }

        // 2. Fallback на part.content только если inputStream недоступен
        try {
            val content = part.content
            if (content is String) {
                return repairUtf8MojibakeIfNeeded(content)
            }
            if (content is java.io.InputStream) {
                val bytes = content.use { readStreamBounded(it, MAX_TEXT_PART_BYTES) }
                val decoded = decodeEmailPartBytes(bytes, rawContentType, isHtml)
                if (decoded.isNotEmpty()) return decoded
            }
            if (content is ByteArray) {
                val bounded = if (content.size > MAX_TEXT_PART_BYTES) {
                    content.copyOf(MAX_TEXT_PART_BYTES)
                } else content
                val decoded = decodeEmailPartBytes(bounded, rawContentType, isHtml)
                if (decoded.isNotEmpty()) return decoded
            }
        } catch (e: Exception) {
            ru.mpei.assistant.util.AppLogger.w("OSEP_MAIL", "part.content reading failed: ${e.message}")
        }

        return ""
    }

    companion object {
        const val MAX_TEXT_PART_BYTES = 2 * 1024 * 1024      // 2 МБ лимит на текстовую/HTML часть письма
        const val MAX_ATTACHMENT_BYTES = 50L * 1024L * 1024L // 50 МБ лимит на вложение

        internal fun readStreamBounded(input: InputStream, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var remaining = maxBytes
            while (remaining > 0) {
                val toRead = minOf(buffer.size, remaining)
                val read = input.read(buffer, 0, toRead)
                if (read < 0) break
                out.write(buffer, 0, read)
                remaining -= read
            }
            return out.toByteArray()
        }

        private val CP1252_EXTRA_CHARS: Map<Char, Byte> = mapOf(
            '\u20AC' to 0x80.toByte(), // €
            '\u201A' to 0x82.toByte(), // ‚
            '\u0192' to 0x83.toByte(), // ƒ
            '\u201E' to 0x84.toByte(), // „
            '\u2026' to 0x85.toByte(), // …
            '\u2020' to 0x86.toByte(), // †
            '\u2021' to 0x87.toByte(), // ‡
            '\u02C6' to 0x88.toByte(), // ˆ
            '\u2030' to 0x89.toByte(), // ‰
            '\u0160' to 0x8A.toByte(), // Š
            '\u2039' to 0x8B.toByte(), // ‹
            '\u0152' to 0x8C.toByte(), // Œ
            '\u017D' to 0x8E.toByte(), // Ž
            '\u2018' to 0x91.toByte(), // ‘
            '\u2019' to 0x92.toByte(), // ’
            '\u201C' to 0x93.toByte(), // “
            '\u201D' to 0x94.toByte(), // ”
            '\u2022' to 0x95.toByte(), // •
            '\u2013' to 0x96.toByte(), // –
            '\u2014' to 0x97.toByte(), // —
            '\u02DC' to 0x98.toByte(), // ˜
            '\u2122' to 0x99.toByte(), // ™
            '\u0161' to 0x9A.toByte(), // š
            '\u203A' to 0x9B.toByte(), // ›
            '\u0153' to 0x9C.toByte(), // œ
            '\u017E' to 0x9E.toByte(), // ž
            '\u0178' to 0x9F.toByte()  // Ÿ
        )

        internal fun decodeEmailPartBytes(
            bytes: ByteArray,
            contentType: String?,
            isHtml: Boolean = false
        ): String {
            if (bytes.isEmpty()) return ""

            // UTF-8 BOM
            if (bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte()
            ) {
                return repairUtf8MojibakeIfNeeded(String(bytes, 3, bytes.size - 3, Charsets.UTF_8))
            }

            val headerCharsetName = extractCharsetNameFromContentType(contentType)
            val hasHighBytes = bytes.any { (it.toInt() and 0x80) != 0 }
            if (!hasHighBytes) {
                return String(bytes, Charsets.UTF_8)
            }

            val strictUtf8 = tryDecodeStrictUtf8(bytes)
            val metaCharsetName = if (isHtml ||
                contentType?.contains("html", ignoreCase = true) == true ||
                looksLikeHtml(bytes)
            ) {
                extractCharsetNameFromHtmlMeta(bytes)
            } else null

            // Если заголовок отсутствует или указывает на однобайтовую латиницу (ISO-8859-1 / US-ASCII / CP1252),
            // но байты являются валидным UTF-8 с кириллицей (или заголовок отсутствует и байты валидный UTF-8) —
            // приоритетно декодируем как UTF-8.
            val isHeaderMissing = headerCharsetName.isNullOrBlank()
            val isHeaderLatinOrAscii = isLatin1OrAsciiCharset(headerCharsetName)

            if (strictUtf8 != null) {
                if (isHeaderMissing && metaCharsetName.isNullOrBlank()) {
                    return repairUtf8MojibakeIfNeeded(strictUtf8)
                }
                if (isHeaderMissing && isLatin1OrAsciiCharset(metaCharsetName) && containsCyrillic(strictUtf8)) {
                    return repairUtf8MojibakeIfNeeded(strictUtf8)
                }
                if (isHeaderLatinOrAscii && (containsCyrillic(strictUtf8) || isAsciiCharset(headerCharsetName))) {
                    return repairUtf8MojibakeIfNeeded(strictUtf8)
                }
            }

            val targetCharset = when {
                !isHeaderMissing && !isHeaderLatinOrAscii -> resolveCharset(headerCharsetName)
                !metaCharsetName.isNullOrBlank() && !isLatin1OrAsciiCharset(metaCharsetName) -> resolveCharset(metaCharsetName)
                strictUtf8 != null -> Charsets.UTF_8
                !isHeaderMissing -> resolveCharset(headerCharsetName)
                else -> Charset.forName("windows-1251")
            }

            val decoded = String(bytes, targetCharset)
            return repairUtf8MojibakeIfNeeded(decoded)
        }

        internal fun repairUtf8MojibakeIfNeeded(text: String): String {
            if (text.isEmpty() || containsCyrillic(text)) return text
            // Характерные первые байты кириллицы в UTF-8 (0xD0 = 'Ð', 0xD1 = 'Ñ')
            if (!text.contains('Ð') && !text.contains('Ñ')) return text

            val outBytes = ByteArray(text.length)
            for (i in text.indices) {
                val ch = text[i]
                val code = ch.code
                outBytes[i] = when {
                    code <= 0xFF -> code.toByte()
                    else -> CP1252_EXTRA_CHARS[ch] ?: return text
                }
            }

            val repaired = tryDecodeStrictUtf8(outBytes) ?: return text
            return if (containsCyrillic(repaired)) repaired else text
        }

        private fun tryDecodeStrictUtf8(bytes: ByteArray): String? {
            return try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                decoder.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: Exception) {
                null
            }
        }

        private fun containsCyrillic(text: String): Boolean {
            for (ch in text) {
                if (ch in '\u0400'..'\u04FF') return true
            }
            return false
        }

        private fun looksLikeHtml(bytes: ByteArray): Boolean {
            val len = bytes.size.coerceAtMost(512)
            val prefix = String(bytes, 0, len, Charsets.ISO_8859_1).lowercase()
            return prefix.contains("<html") || prefix.contains("<meta") || prefix.contains("<!doctype")
        }

        private fun extractCharsetNameFromContentType(rawContentType: String?): String? {
            if (rawContentType.isNullOrBlank()) return null
            val ct = try { javax.mail.internet.ContentType(rawContentType) } catch (_: Exception) { null }
            val raw = ct?.getParameter("charset")
                ?: Regex("""charset\s*=\s*["']?([^;"'\s]+)""", RegexOption.IGNORE_CASE)
                    .find(rawContentType)?.groupValues?.getOrNull(1)
            return raw?.trim()?.removeSurrounding("\"")?.removeSurrounding("'")?.trimEnd(';', ' ')?.takeIf { it.isNotBlank() }
        }

        private fun extractCharsetNameFromHtmlMeta(bytes: ByteArray): String? {
            val len = bytes.size.coerceAtMost(4096)
            val head = String(bytes, 0, len, Charsets.ISO_8859_1)
            val metaCharset = Regex("""<meta\b[^>]*\bcharset\s*=\s*["']?\s*([a-zA-Z0-9._-]+)""", RegexOption.IGNORE_CASE)
                .find(head)?.groupValues?.getOrNull(1)
            if (!metaCharset.isNullOrBlank()) return metaCharset.trim()

            val httpEquiv = Regex("""<meta\b[^>]*http-equiv\s*=\s*["']?content-type["']?[^>]*content\s*=\s*["'][^"']*charset\s*=\s*([a-zA-Z0-9._-]+)""", RegexOption.IGNORE_CASE)
                .find(head)?.groupValues?.getOrNull(1)
            return httpEquiv?.trim()?.takeIf { it.isNotBlank() }
        }

        private fun isAsciiCharset(name: String?): Boolean {
            val norm = name?.trim()?.lowercase()?.replace("_", "-") ?: return false
            return norm == "us-ascii" || norm == "ascii" || norm == "ansi-x3.4-1968"
        }

        private fun isLatin1OrAsciiCharset(name: String?): Boolean {
            val norm = name?.trim()?.lowercase()?.replace("_", "-") ?: return false
            return norm == "iso-8859-1" ||
                norm == "iso8859-1" ||
                norm == "latin1" ||
                norm == "latin-1" ||
                norm == "8859-1" ||
                norm == "windows-1252" ||
                norm == "cp1252" ||
                isAsciiCharset(norm)
        }

        private fun resolveCharset(name: String?): Charset {
            if (name.isNullOrBlank()) return Charsets.UTF_8
            val clean = name.trim()
            return try {
                Charset.forName(clean)
            } catch (_: Exception) {
                try {
                    Charset.forName(clean.replace("-", ""))
                } catch (_: Exception) {
                    Charsets.UTF_8
                }
            }
        }
    }

    private fun extractSnippet(msg: Message): String {
        return try {
            if (msg.isMimeType("text/plain")) {
                val s = readPartString(msg)
                s.trim().replace("\\s+".toRegex(), " ").take(140)
            } else if (msg.isMimeType("text/html")) {
                val s = readPartString(msg)
                cleanHtmlToPlainText(s).take(140)
            } else if (msg.isMimeType(mimeMultipartAny)) {
                val mp = try { msg.content as? Multipart } catch (_: Exception) { null } ?: return ""
                if (mp.count > 0) {
                    val firstPart = try { mp.getBodyPart(0) } catch (_: Exception) { null }
                    if (firstPart != null) {
                        if (firstPart.isMimeType("text/plain")) {
                            readPartString(firstPart).trim().replace("\\s+".toRegex(), " ").take(140)
                        } else if (firstPart.isMimeType("text/html")) {
                            cleanHtmlToPlainText(readPartString(firstPart)).take(140)
                        } else if (firstPart.isMimeType(mimeMultipartAny)) {
                            val subMp = try { firstPart.content as? Multipart } catch (_: Exception) { null }
                            if (subMp != null && subMp.count > 0) {
                                val subPart = try { subMp.getBodyPart(0) } catch (_: Exception) { null }
                                if (subPart != null) {
                                    if (subPart.isMimeType("text/plain")) {
                                        readPartString(subPart).trim().replace("\\s+".toRegex(), " ").take(140)
                                    } else if (subPart.isMimeType("text/html")) {
                                        cleanHtmlToPlainText(readPartString(subPart)).take(140)
                                    } else ""
                                } else ""
                            } else ""
                        } else ""
                    } else ""
                } else ""
            } else ""
        } catch (_: Exception) {
            ""
        }
    }
}

/**
 * Преобразует HTML-письмо в аккуратный читаемый плоский текст с сохранением строк таблиц,
 * разделителей колонок и списков.
 */
fun cleanHtmlToPlainText(html: String): String {
    if (html.isBlank()) return ""
    return try {
        val doc = Jsoup.parse(html)
        doc.select("br").after("\\n")
        doc.select("p, div, tr, h1, h2, h3, h4, h5, h6").before("\\n")
        doc.select("td, th").forEach { cell ->
            if (cell.text().isNotBlank()) {
                cell.after(" | ")
            }
        }
        doc.select("li").before("\\n• ")
        val raw = doc.text().replace("\\n", "\n")
        raw.lines()
            .map { it.trim().trim('|', ' ') }
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    } catch (_: Exception) {
        try { Jsoup.parse(html).text().trim() } catch (_: Exception) { "" }
    }
}
