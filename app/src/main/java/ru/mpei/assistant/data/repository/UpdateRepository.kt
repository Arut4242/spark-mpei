package ru.mpei.assistant.data.repository

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import ru.mpei.assistant.BuildConfig
import ru.mpei.assistant.data.local.SessionStorage
import ru.mpei.assistant.data.model.update.GitHubRelease
import ru.mpei.assistant.data.model.update.UpdateState
import ru.mpei.assistant.util.AppLogger
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class UpdateRepository(
    private val context: Context,
    private val sessionStorage: SessionStorage,
    private val okHttpClient: OkHttpClient = createSecureHttpClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    companion object {
        const val MAX_APK_SIZE_BYTES = 150L * 1024L * 1024L // 150 МБ
        const val MAX_SHA_SIZE_BYTES = 16L * 1024L          // 16 КБ

        val TRUSTED_GITHUB_HOSTS: Set<String> = setOf(
            "github.com",
            "api.github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com",
            "codeload.github.com"
        )

        private val REPO_SLUG_REGEX = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")

        fun isValidRepoSlug(repo: String): Boolean {
            val trimmed = repo.trim()
            return REPO_SLUG_REGEX.matches(trimmed) && !trimmed.contains("..")
        }

        fun isTrustedUpdateHttpUrl(url: HttpUrl?): Boolean {
            return url != null && url.isHttps && url.host.lowercase() in TRUSTED_GITHUB_HOSTS
        }

        fun validateTrustedUpdateUrl(rawUrl: String): HttpUrl {
            val parsed = rawUrl.trim().toHttpUrlOrNull()
            if (!isTrustedUpdateHttpUrl(parsed)) {
                throw SecurityException("Отклонён недоверенный URL обновления: $rawUrl")
            }
            return parsed!!
        }

        fun createSecureHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .addInterceptor { chain ->
                    val req = chain.request()
                    if (!isTrustedUpdateHttpUrl(req.url)) {
                        throw SecurityException("Заблокирован небезопасный или сторонний URL обновления: ${req.url}")
                    }
                    val response = chain.proceed(req)
                    if (response.isRedirect) {
                        val location = response.header("Location")
                        if (!location.isNullOrBlank()) {
                            val redirectUrl = location.toHttpUrlOrNull() ?: req.url.resolve(location)
                            if (!isTrustedUpdateHttpUrl(redirectUrl)) {
                                response.close()
                                throw SecurityException("Заблокирован небезопасный или сторонний редирект обновления на: $location")
                            }
                        }
                    }
                    response
                }
                .addNetworkInterceptor { chain ->
                    val req = chain.request()
                    if (!isTrustedUpdateHttpUrl(req.url)) {
                        throw SecurityException("Заблокирован небезопасный или сторонний сетевой hop обновления: ${req.url}")
                    }
                    chain.proceed(req)
                }
                .build()
        }
    }

    /**
     * Сравнивает семантические версии (например, "1.0.5" > "1.0.4").
     * Игнорирует префиксы "v", "V" и суффиксы после дефиса.
     */
    fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val cleanRemote = remoteVersion.trim().removePrefix("v").removePrefix("V")
        val cleanCurrent = currentVersion.trim().removePrefix("v").removePrefix("V")

        val remoteBase = cleanRemote.split("-")[0]
        val currentBase = cleanCurrent.split("-")[0]

        val remoteParts = remoteBase.split(".").mapNotNull { it.toIntOrNull() }
        val currentParts = currentBase.split(".").mapNotNull { it.toIntOrNull() }

        val length = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until length) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }

        // Если базовые версии одинаковы (например, 1.0.5), но удаленная содержит hotfix, а текущая нет
        if (cleanRemote.contains("hotfix", ignoreCase = true) && !cleanCurrent.contains("hotfix", ignoreCase = true)) {
            return true
        }

        return false
    }

    /**
     * Проверяет наличие обновлений на GitHub Releases.
     */
    suspend fun checkForUpdates(
        customRepo: String? = null,
        isAutoCheck: Boolean = false
    ): Result<UpdateState> = withContext(Dispatchers.IO) {
        val repo = (customRepo ?: sessionStorage.githubRepo).trim()
        if (!isValidRepoSlug(repo)) {
            val msg = "Укажите репозиторий GitHub в формате 'owner/repo'"
            AppLogger.w("UPDATE_REPO", msg)
            return@withContext Result.success(UpdateState.Error(msg))
        }

        try {
            AppLogger.i("UPDATE_REPO", "Checking updates for repo '$repo' (autoCheck=$isAutoCheck)...")
            val url = validateTrustedUpdateUrl("https://api.github.com/repos/$repo/releases/latest")
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github.v3+json")
                .header("User-Agent", "Spark-MPEI-App")
                .build()

            val body = okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty()
                    val errorMsg = when (response.code) {
                        404 -> "Релиз или репозиторий '$repo' не найден на GitHub."
                        403 -> "Превышен лимит запросов к GitHub API. Попробуйте позже."
                        else -> "Ошибка сервера GitHub: HTTP ${response.code}"
                    }
                    AppLogger.w("UPDATE_REPO", "$errorMsg ($errorBody)")
                    return@withContext Result.success(UpdateState.Error(errorMsg))
                }
                response.body?.string()
                    ?: return@withContext Result.failure(Exception("Пустой ответ от GitHub"))
            }

            val release = json.decodeFromString<GitHubRelease>(body)
            sessionStorage.lastUpdateCheckTime = System.currentTimeMillis()

            val remoteVersion = release.tagName.ifBlank { release.name ?: "" }
            val currentVersion = BuildConfig.VERSION_NAME

            AppLogger.i("UPDATE_REPO", "Latest release tag='$remoteVersion', current='$currentVersion'")

            if (isNewerVersion(remoteVersion, currentVersion)) {
                // Ищем APK файл среди ассетов релиза
                val apkAsset = release.assets.firstOrNull {
                    it.name.endsWith(".apk", ignoreCase = true)
                }

                if (apkAsset == null) {
                    AppLogger.w("UPDATE_REPO", "New release $remoteVersion found, but no .apk asset attached")
                    return@withContext Result.success(
                        UpdateState.Error("Новая версия $remoteVersion опубликована, но в релизе ещё нет файла APK.")
                    )
                }

                // Валидируем URL ассета заранее
                validateTrustedUpdateUrl(apkAsset.downloadUrl)

                val changelog = release.body.orEmpty().trim().ifBlank { "Список изменений не указан разработчиком." }

                // Извлечение ожидаемой контрольной суммы SHA-256 из описания релиза или sha256-ассета
                val shaRegex = Regex("""(?i)\b(?:sha256|sha-256|хэш|хеш)\s*[:=]\s*([a-fA-F0-9]{64})\b""")
                val shaFromBody = shaRegex.find(changelog)?.groupValues?.get(1)
                val shaAsset = release.assets.firstOrNull { it.name.endsWith(".sha256", ignoreCase = true) }
                val expectedSha = shaFromBody ?: shaAsset?.let { fetchRemoteSha(it.downloadUrl) }

                Result.success(
                    UpdateState.UpdateAvailable(
                        newVersion = remoteVersion.removePrefix("v"),
                        currentVersion = currentVersion,
                        changelog = changelog,
                        downloadUrl = apkAsset.downloadUrl,
                        apkSize = apkAsset.size,
                        expectedSha256 = expectedSha
                    )
                )
            } else {
                Result.success(UpdateState.NoUpdateAvailable(currentVersion = currentVersion))
            }
        } catch (e: Exception) {
            AppLogger.e("UPDATE_REPO", "Check for updates failed", e)
            Result.failure(e)
        }
    }

    private fun fetchRemoteSha(shaUrl: String): String? {
        return try {
            val trustedUrl = validateTrustedUpdateUrl(shaUrl)
            val req = Request.Builder().url(trustedUrl).build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body ?: return null
                if (body.contentLength() > MAX_SHA_SIZE_BYTES) {
                    AppLogger.w("UPDATE_REPO", "SHA-256 file exceeds 16 KB limit")
                    return null
                }
                val out = ByteArrayOutputStream()
                val buf = ByteArray(1024)
                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        if (out.size() + read > MAX_SHA_SIZE_BYTES) {
                            AppLogger.w("UPDATE_REPO", "SHA-256 stream exceeds 16 KB limit")
                            return null
                        }
                        out.write(buf, 0, read)
                    }
                }
                val content = out.toString(Charsets.UTF_8.name()).trim()
                Regex("""\b([a-fA-F0-9]{64})\b""").find(content)?.groupValues?.get(1)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Вычисляет SHA-256 хеш файла для проверки целостности.
     */
    fun calculateFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { fis ->
            val buffer = ByteArray(8192)
            var bytesRead: Int
            while (fis.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Сверяет цифровой сертификат подписи, packageName и versionCode скачанного APK
     * с текущим установленным приложением (защита от подмены и downgrade).
     */
    fun verifyApkSignature(apkFile: File): Boolean {
        val pm = context.packageManager
        return try {
            val currentSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                pkgInfo.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
            } else {
                @Suppress("DEPRECATION")
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.map { it.toByteArray() }
            } ?: return false

            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
            } ?: return false

            if (archiveInfo.packageName != context.packageName) {
                AppLogger.e(
                    "UPDATE_REPO",
                    "APK packageName mismatch: expected ${context.packageName}, got ${archiveInfo.packageName}"
                )
                return false
            }

            val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.versionCode.toLong()
            }
            if (archiveVersionCode <= BuildConfig.VERSION_CODE.toLong()) {
                val msg = "APK downgrade/replay blocked: archive versionCode=$archiveVersionCode <= current=${BuildConfig.VERSION_CODE}"
                if (BuildConfig.DEBUG) {
                    AppLogger.w("UPDATE_REPO", "DEBUG mode warning: $msg")
                } else {
                    AppLogger.e("UPDATE_REPO", msg)
                    return false
                }
            }

            val archiveSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.signatures?.map { it.toByteArray() }
            } ?: return false

            if (currentSignatures.isEmpty() || archiveSignatures.isEmpty()) {
                AppLogger.w("UPDATE_REPO", "No signatures found in current app or downloaded archive")
                return false
            }

            // Проверяем наличие хотя бы одного совпадающего сертификата подписи
            val matched = currentSignatures.any { cur ->
                archiveSignatures.any { arch -> cur.contentEquals(arch) }
            }
            if (!matched) {
                AppLogger.e("UPDATE_REPO", "Signature mismatch between installed app and downloaded APK!")
            } else {
                AppLogger.i("UPDATE_REPO", "APK signature verification successful: matches installed app key")
            }
            matched
        } catch (e: Exception) {
            AppLogger.e("UPDATE_REPO", "Error checking APK signatures", e)
            false
        }
    }

    /**
     * Скачивает APK обновления во внутренний кэш приложения с проверкой целостности и подписи.
     */
    suspend fun downloadApk(
        downloadUrl: String,
        expectedSha256: String? = null,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        var apkFile: File? = null
        try {
            val trustedUrl = validateTrustedUpdateUrl(downloadUrl)
            AppLogger.i("UPDATE_REPO", "Starting download APK from: $trustedUrl")
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val targetApk = File(updatesDir, "spark_update.apk")
            apkFile = targetApk
            if (targetApk.exists()) targetApk.delete()

            val request = Request.Builder()
                .url(trustedUrl)
                .header("User-Agent", "Spark-MPEI-App")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Ошибка загрузки файла: HTTP ${response.code}"))
                }

                val body = response.body
                    ?: return@withContext Result.failure(Exception("Пустое тело ответа при скачивании APK"))
                val totalBytes = body.contentLength()
                if (totalBytes > MAX_APK_SIZE_BYTES) {
                    return@withContext Result.failure(
                        SecurityException("Размер файла обновления превышает допустимый лимит 150 МБ")
                    )
                }

                body.byteStream().use { input ->
                    targetApk.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead: Int
                        var totalBytesRead = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            totalBytesRead += bytesRead
                            if (totalBytesRead > MAX_APK_SIZE_BYTES) {
                                throw SecurityException("Размер скачиваемого APK превышает лимит 150 МБ")
                            }
                            output.write(buffer, 0, bytesRead)
                            val progress = if (totalBytes > 0) {
                                (totalBytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            onProgress(progress, totalBytesRead, totalBytes)
                        }
                        output.flush()
                    }
                }
            }

            AppLogger.i("UPDATE_REPO", "APK downloaded successfully. Size: ${targetApk.length()} bytes")

            // 1. Проверка контрольной суммы (если задана)
            if (!expectedSha256.isNullOrBlank()) {
                val actualSha = calculateFileSha256(targetApk)
                if (!actualSha.equals(expectedSha256.trim(), ignoreCase = true)) {
                    targetApk.delete()
                    AppLogger.e("UPDATE_REPO", "SHA-256 mismatch! Expected: $expectedSha256, actual: $actualSha")
                    return@withContext Result.failure(
                        SecurityException("Контрольная сумма скачанного файла не совпадает! Файл повреждён или подменён.")
                    )
                }
                AppLogger.i("UPDATE_REPO", "SHA-256 verification successful")
            }

            // 2. Проверка цифрового сертификата подписи, packageName и versionCode
            val isSignatureValid = verifyApkSignature(targetApk)
            if (!isSignatureValid) {
                if (!BuildConfig.DEBUG) {
                    targetApk.delete()
                    return@withContext Result.failure(
                        SecurityException("Проверка подписи, пакета или версии файла обновления не пройдена. Установка отклонена.")
                    )
                } else {
                    AppLogger.w("UPDATE_REPO", "DEBUG mode: Signature mismatch warning logged, proceeding for testing.")
                }
            }

            Result.success(targetApk)
        } catch (e: Exception) {
            apkFile?.takeIf { it.exists() }?.delete()
            AppLogger.e("UPDATE_REPO", "Download APK failed", e)
            Result.failure(e)
        }
    }

    /**
     * Открывает прямую ссылку на скачивание или страницу релиза в браузере (только доверенный HTTPS GitHub).
     */
    fun openDownloadInBrowser(downloadUrl: String): Result<Unit> {
        return try {
            val trustedUrl = validateTrustedUpdateUrl(downloadUrl)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trustedUrl.toString())).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e("UPDATE_REPO", "Launch browser download failed", e)
            Result.failure(e)
        }
    }

    /**
     * Запускает системный установщик Android для скачанного APK с fallback в браузер.
     */
    fun installApk(apkFile: File, fallbackUrl: String? = null): Result<Unit> {
        return try {
            if (!apkFile.exists() || apkFile.length() == 0L) {
                return Result.failure(Exception("Файл обновления не найден на устройстве"))
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.w("UPDATE_REPO", "Direct APK install failed: ${e.message}")
            if (!fallbackUrl.isNullOrBlank()) {
                openDownloadInBrowser(fallbackUrl)
            } else {
                Result.failure(e)
            }
        }
    }
}
