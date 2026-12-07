package ru.mpei.assistant.data.repository

import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRepositorySecurityTest {

    @Test
    fun `validateTrustedUpdateUrl accepts trusted GitHub HTTPS hosts`() {
        val allowed = listOf(
            "https://api.github.com/repos/Arut4242/spark-mpei/releases/latest",
            "https://github.com/Arut4242/spark-mpei/releases/download/v1.1.1/spark-v1.1.1.apk",
            "https://objects.githubusercontent.com/github-production-release-asset-123/spark.apk",
            "https://release-assets.githubusercontent.com/spark.apk",
            "https://github-releases.githubusercontent.com/spark.apk",
            "https://codeload.github.com/Arut4242/spark-mpei/zip/main"
        )
        for (url in allowed) {
            val parsed = UpdateRepository.validateTrustedUpdateUrl(url)
            assertTrue(parsed.isHttps)
        }
    }

    @Test
    fun `validateTrustedUpdateUrl rejects HTTP and untrusted or phishing hosts`() {
        val rejected = listOf(
            "http://github.com/Arut4242/spark-mpei/releases/latest",
            "http://api.github.com/repos/Arut4242/spark-mpei/releases/latest",
            "https://evil.com/spark.apk",
            "https://github.com.evil.com/spark.apk",
            "https://objects.githubusercontent.com.attacker.ru/spark.apk",
            "file:///sdcard/Download/evil.apk",
            "intent://github.com/#Intent;scheme=https;end",
            "javascript:alert(1)"
        )
        for (url in rejected) {
            assertThrows("Expected SecurityException for $url", SecurityException::class.java) {
                UpdateRepository.validateTrustedUpdateUrl(url)
            }
        }
    }

    @Test
    fun `isValidRepoSlug accepts valid owner-repo and rejects path traversal or URLs`() {
        assertTrue(UpdateRepository.isValidRepoSlug("Arut4242/spark-mpei"))
        assertTrue(UpdateRepository.isValidRepoSlug("org_1/repo.name"))

        assertFalse(UpdateRepository.isValidRepoSlug(""))
        assertFalse(UpdateRepository.isValidRepoSlug("invalid"))
        assertFalse(UpdateRepository.isValidRepoSlug("owner/repo/extra"))
        assertFalse(UpdateRepository.isValidRepoSlug("../evil/repo"))
        assertFalse(UpdateRepository.isValidRepoSlug("owner/repo?foo=bar"))
        assertFalse(UpdateRepository.isValidRepoSlug("https://github.com/a/b"))
    }

    @Test
    fun `secureHttpClient blocks redirect hops to untrusted hosts or cleartext HTTP`() {
        val baseClient = UpdateRepository.createSecureHttpClient()
        // Проверяем, что application interceptor блокирует 302 Location на сторонний домен
        val redirectBlockingClient = baseClient.newBuilder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "https://attacker.example/malware.apk")
                    .body("".toResponseBody())
                    .build()
            })
            .build()

        val request = Request.Builder()
            .url("https://github.com/Arut4242/spark-mpei/releases/download/v1.1.1/spark.apk")
            .build()

        val ex = assertThrows(SecurityException::class.java) {
            redirectBlockingClient.newCall(request).execute().close()
        }
        assertTrue(ex.message?.contains("Заблокирован") == true)

        // И проверяем, что networkInterceptor также присутствует и отклоняет сторонние/HTTP hop'ы
        assertTrue(baseClient.networkInterceptors.isNotEmpty())
        val hopClient = baseClient.newBuilder()
            .addNetworkInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody())
                    .build()
            })
            .build()
        val untrustedHopReq = Request.Builder()
            .url("https://attacker.example/malware.apk")
            .build()
        assertThrows(SecurityException::class.java) {
            hopClient.newCall(untrustedHopReq).execute().close()
        }
    }

    @Test
    fun `secureHttpClient blocks initial request to cleartext HTTP`() {
        val client = UpdateRepository.createSecureHttpClient()
        val request = Request.Builder()
            .url("http://github.com/Arut4242/spark-mpei")
            .build()

        val ex = assertThrows(SecurityException::class.java) {
            client.newCall(request).execute().close()
        }
        assertEquals(true, ex.message?.contains("Заблокирован"))
    }
}
