package ru.mpei.assistant.security

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

object MpeiCertificates {

    const val MPEI_ROOT_CA_PEM = """-----BEGIN CERTIFICATE-----
MIIEujCCA6KgAwIBAgIQfNNQ6Nka751Pp9NiM3+FNzANBgkqhkiG9w0BAQUFADBB
MRUwEwYKCZImiZPyLGQBGRYFbG9jYWwxFDASBgoJkiaJk/IsZAEZFgRtcGVpMRIw
EAYDVQQDEwlNUEVJIChUVSkwHhcNMDMwOTAxMTIzMzQxWhcNMzEwMTE5MTk0MzIw
WjBBMRUwEwYKCZImiZPyLGQBGRYFbG9jYWwxFDASBgoJkiaJk/IsZAEZFgRtcGVp
MRIwEAYDVQQDEwlNUEVJIChUVSkwggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEK
AoIBAQD8Lwj/TBgYcwEKLjbuHiPQvK2V5Hs0OjPoqmKpWu/+d5tRItOJN6JZGnb3
0sdxV8ybAo3aQeJwIhStjswFUNsFKrOJmHOTmsg2wk8WOMS4tmcZtzb3H3AQIxnH
DQWa6/gP+CpkCfeRKdw8S0UWSGgd6PInE8aLtLD5cFwpTcTTUQUyZOAkXNiiUEkm
k+goqaq3D3oSgDF7JWKPsg2pTtLm5XVAMH47ElgMTOBJCO8NgUUOvl3WeijN+4aU
X1bDqSboN7Wy95xmnuDqlAP8LveeMYjYjOsdKZ8c5yJmB59OQFERxk6iXB3Hqlmp
/Q8j07scVJDSO8v1rUUAuP6qGl6bAgMBAAGjggGsMIIBqDATBgkrBgEEAYI3FAIE
Bh4EAEMAQTALBgNVHQ8EBAMCAUYwDwYDVR0TAQH/BAUwAwEB/zAdBgNVHQ4EFgQU
sf8ns3rMEGPRzW8JRWjNhY18LrIwggEbBgNVHR8EggESMIIBDjCCAQqgggEGoIIB
AoaBvWxkYXA6Ly8vQ049TVBFSSUyMCEwMDI4VFUhMDAyOSxDTj1yb290Y2VydHNy
dixDTj1DRFAsQ049UHVibGljJTIwS2V5JTIwU2VydmljZXMsQ049U2VydmljZXMs
Q049Q29uZmlndXJhdGlvbixEQz1tcGVpLERDPWxvY2FsP2NlcnRpZmljYXRlUmV2
b2NhdGlvbkxpc3Q/YmFzZT9vYmplY3RDbGFzcz1jUkxEaXN0cmlidXRpb25Qb2lu
dIZAaHR0cDovL3Jvb3RjZXJ0c3J2Lm1wZWkubG9jYWwvQ2VydEVucm9sbC9NUEVJ
JTIwITAwMjhUVSEwMDI5LmNybDAQBgkrBgEEAYI3FQEEAwIBAjAjBgkrBgEEAYI3
FQIEFgQUArjEzgtjWYT5E1Jd/6s3vubDKuswDQYJKoZIhvcNAQEFBQADggEBAOqH
iLE6/DlgpeeW9TNM1rIG/ancfbSnAIWy1TxB0RgqBMGrbYl1Y2/bmFORTxqlwttz
R0ZLoqg1Ud5QOAgWAKY8Kb+f4cGIuIlDio7FFOJPPTwQRET5Hp5a59f7J7Muqq5U
0UQB1Kw+/TTGP/eEFh9p2wFifcgsRGQ/xQoQt5AduEZDoA6/DArcaqRclubH2kBl
+Z8PgVTmZEioIat/T8qZuZgo/rG53nOAcz7o1gRykB3aBs8J1I4bJvYOKRCvjqRR
HJ6oGl4fna+unW/k5vUGgw+/Awo2aRXCSkpCSfu6CQ7flza42kGMFowQhosSnwGK
em1R8ipEyraXPkuuxNg=
-----END CERTIFICATE-----"""

    const val MPEI_INTERMEDIATE_CA_PEM = """-----BEGIN CERTIFICATE-----
MIIGLjCCBRagAwIBAgIKUdCQiwACAAJwnDANBgkqhkiG9w0BAQUFADBBMRUwEwYK
CZImiZPyLGQBGRYFbG9jYWwxFDASBgoJkiaJk/IsZAEZFgRtcGVpMRIwEAYDVQQD
EwlNUEVJIChUVSkwHhcNMjUwMTE4MTcyOTI1WhcNMjcwMTE4MTczOTI1WjBiMRUw
EwYKCZImiZPyLGQBGRYFbG9jYWwxFDASBgoJkiaJk/IsZAEZFgRtcGVpMRYwFAYK
CZImiZPyLGQBGRYGcHVibGljMRswGQYDVQQDExJwdWJsaWMtUFVCTElDQ0EtQ0Ew
ggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQCMWN+HjZPyf0a6X4f69QkW
f3ngqrB7zU+j+xzCqTngw337NgSe7BcbxBfo92ImEmtLTm2BxGYZEjx3qtgdtcoj
Kozx5treTqxmHRbj0FYvUUnUpvGBIdL007Ke19KNlfwZkySBFe1KGolq9NuVUxNJ
B3y9zQJX2Bd9bActm4Bs8PqDnMVLWlBmGewyhYjnDUkSEMmTXDNjYt6h54wQcPGf
p0D42dZ/F+pOKiVRyobsnfqdMrvzhA1JAO2DKbTYwWvWQmvUV3KT5DWtR+mRhRN3
FYSho1vUJ+V+sC3WPLkW1qTTOzGJJkVGKNmF+IHaow3jKVbmG1pSN4G5BSxOsppl
AgMBAAGjggMFMIIDATAQBgkrBgEEAYI3FQEEAwIBAjAjBgkrBgEEAYI3FQIEFgQU
oA/5lwSPUaC2rvUE3XOf6r8WVz4wHQYDVR0OBBYEFPAXcZOHRZQeKdaUoFUid00h
ekm6MBkGCSsGAQQBgjcUAgQMHgoAUwB1AGIAQwBBMAsGA1UdDwQEAwIBhjAPBgNV
HRMBAf8EBTADAQH/MB8GA1UdIwQYMBaAFLH/J7N6zBBj0c1vCUVozYWNfC6yMIIB
GwYDVR0fBIIBEjCCAQ4wggEKoIIBBqCCAQKGgb1sZGFwOi8vL0NOPU1QRUklMjAh
MDAyOFRVITAwMjksQ049cm9vdGNlcnRzcnYsQ049Q0RQLENOPVB1YmxpYyUyMEtl
eSUyMFNlcnZpY2VzLENOPVNlcnZpY2VzLENOPUNvbmZpZ3VyYXRpb24sREM9bXBl
aSxEQz1sb2NhbD9jZXJ0aWZpY2F0ZVJldm9jYXRpb25MaXN0P2Jhc2U/b2JqZWN0
Q2xhc3M9Y1JMRGlzdHJpYnV0aW9uUG9pbnSGQGh0dHA6Ly9yb290Y2VydHNydi5t
cGVpLmxvY2FsL0NlcnRFbnJvbGwvTVBFSSUyMCEwMDI4VFUhMDAyOS5jcmwwggEu
BggrBgEFBQcBAQSCASAwggEcMIGxBggrBgEFBQcwAoaBpGxkYXA6Ly8vQ049TVBF
SSUyMCEwMDI4VFUhMDAyOSxDTj1BSUEsQ049UHVibGljJTIwS2V5JTIwU2Vydmlj
ZXMsQ049U2VydmljZXMsQ049Q29uZmlndXJhdGlvbixEQz1tcGVpLERDPWxvY2Fs
P2NBQ2VydGlmaWNhdGU/YmFzZT9vYmplY3RDbGFzcz1jZXJ0aWZpY2F0aW9uQXV0
aG9yaXR5MGYGCCsGAQUFBzAChlpodHRwOi8vcm9vdGNlcnRzcnYubXBlaS5sb2Nh
bC9DZXJ0RW5yb2xsL3Jvb3RjZXJ0c3J2Lm1wZWkubG9jYWxfTVBFSSUyMCEwMDI4
VFUhMDAyOSgyKS5jcnQwDQYJKoZIhvcNAQEFBQADggEBAIbdKgzaGaQZw81qdUDL
ItQtkJm/DBF5qvSU4sO2dTTZJp8zB8LqChySbuxS3KRovM4AhqJhVRnfUso5ashi
YmVjvsIV5XJM3qeF64R0Uy6AW7hd1rV9vterfe/3Xxn1WJuXrvVMnWpXrX0iPbUg
O2vM69lJiOAMn1u3vQ7pW7hB2ZU5KWYguq8naaa/txLHewagstTEyL7AaMmH3SDy
Fx7wTWxKPF4EIhy+GwP47IIo/Ha3jg+fkOvpiWQ5gzSG+EL1n4a50GIbGUxt25MT
NtKxgokscqS+POg/vbtKgld0nvUr6k5OLUUJb7+rzdknkDcvgWm1zsS9oNCYIKOI
a+s=
-----END CERTIFICATE-----"""

    private const val SAN_TYPE_DNS_NAME = 2

    private val cf: CertificateFactory by lazy { CertificateFactory.getInstance("X.509") }

    fun getMpeiCertificates(): List<X509Certificate> {
        val root = cf.generateCertificate(ByteArrayInputStream(MPEI_ROOT_CA_PEM.toByteArray(Charsets.UTF_8))) as X509Certificate
        val intermediate = cf.generateCertificate(ByteArrayInputStream(MPEI_INTERMEDIATE_CA_PEM.toByteArray(Charsets.UTF_8))) as X509Certificate
        return listOf(root, intermediate)
    }

    fun createMpeiTrustManager(imapHost: String = "mail.mpei.ru"): X509TrustManager {
        return createMpeiTrustManager(imapHost, customCertificates = null)
    }

    internal fun createMpeiTrustManager(
        imapHost: String = "mail.mpei.ru",
        customCertificates: List<X509Certificate>?
    ): X509TrustManager {
        val mpeiCerts = customCertificates ?: getMpeiCertificates()
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
        }

        // Подключаем системные доверенные корневые сертификаты Android (только для стандартных публичных ЦА)
        if (customCertificates == null) {
            try {
                val systemTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                    init(null as KeyStore?)
                }
                for (tm in systemTmf.trustManagers) {
                    if (tm is X509TrustManager) {
                        for (cert in tm.acceptedIssuers) {
                            try {
                                keyStore.setCertificateEntry(cert.subjectX500Principal.name, cert)
                            } catch (_: Exception) {}
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // Добавляем официальные доверенные сертификаты НИУ «МЭИ» (Root CA и Intermediate SubCA)
        for ((idx, cert) in mpeiCerts.withIndex()) {
            keyStore.setCertificateEntry("mpei_ca_$idx", cert)
        }

        val customTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        val delegate = customTmf.trustManagers.filterIsInstance<X509TrustManager>().first()

        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                delegate.checkClientTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) {
                    throw CertificateException("Цепочка сертификатов сервера пуста")
                }

                val leaf = chain[0]

                // 1. Строгая проверка соответствия хоста по RFC 6125:
                // - из subjectAlternativeNames берутся только записи типа 2 (dNSName);
                // - при наличии хотя бы одного dNSName проверяется ТОЛЬКО SAN без отката на CN;
                // - CN проверяется только при отсутствии dNSName в SAN и парсится из RFC 2253 DN.
                verifyHostnameRfc6125(leaf, imapHost)

                // 2. Валидация криптографической цепочки сертификатов
                if (customCertificates == null) {
                    try {
                        delegate.checkServerTrusted(chain, authType)
                        return
                    } catch (systemEx: Exception) {
                        ru.mpei.assistant.util.AppLogger.d(
                            "MPEI_TLS",
                            "System TrustManager rejected chain (${systemEx.message}). Verifying against pinned MPEI corporate CA..."
                        )
                    }
                }

                verifyMpeiCorporateChain(chain, mpeiCerts)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> {
                val pinned = mpeiCerts.toTypedArray()
                return delegate.acceptedIssuers + pinned
            }
        }
    }

    internal fun verifyHostnameRfc6125(leaf: X509Certificate, targetHost: String) {
        val dnsNames = try {
            leaf.subjectAlternativeNames
                ?.filter { (it.getOrNull(0) as? Number)?.toInt() == SAN_TYPE_DNS_NAME }
                ?.mapNotNull { it.getOrNull(1)?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val matchesHost = if (dnsNames.isNotEmpty()) {
            dnsNames.any { matchHostPattern(it, targetHost) }
        } else {
            val cn = extractCommonName(leaf.subjectX500Principal)
            matchHostPattern(cn, targetHost)
        }

        if (!matchesHost) {
            throw CertificateException(
                "Сертификат сервера (${leaf.subjectX500Principal.name}) не соответствует имени хоста '$targetHost'"
            )
        }
    }

    private fun matchHostPattern(pattern: String?, target: String): Boolean {
        if (pattern.isNullOrBlank()) return false
        val normPattern = pattern.trim().trimEnd('.')
        val normTarget = target.trim().trimEnd('.')
        if (normPattern.equals(normTarget, ignoreCase = true)) return true
        if (normPattern.startsWith("*.") && !normPattern.substring(2).contains('*')) {
            val suffix = normPattern.removePrefix("*.")
            if (suffix.contains('.')) {
                val targetParts = normTarget.split(".")
                if (targetParts.size >= 2) {
                    val targetSuffix = targetParts.drop(1).joinToString(".")
                    return targetSuffix.equals(suffix, ignoreCase = true)
                }
            }
        }
        return false
    }

    /**
     * Корректный разбор CN из RFC 2253 X.500 DN с учётом экранированных символов и кавычек.
     */
    internal fun extractCommonName(principal: X500Principal): String? {
        val dn = principal.getName(X500Principal.RFC2253)
        val rdns = splitUnescaped(dn, ',')
        for (rdn in rdns) {
            val avas = splitUnescaped(rdn, '+')
            for (ava in avas) {
                val eqIdx = ava.indexOf('=')
                if (eqIdx <= 0) continue
                val attrType = ava.substring(0, eqIdx).trim()
                if (attrType.equals("CN", ignoreCase = true) || attrType == "2.5.4.3") {
                    val rawVal = ava.substring(eqIdx + 1).trim()
                    val decoded = unescapeRfc2253Value(rawVal)
                    if (decoded.isNotEmpty()) return decoded
                }
            }
        }
        return null
    }

    private fun splitUnescaped(input: String, delimiter: Char): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        var inQuotes = false
        for (ch in input) {
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' -> {
                    current.append(ch)
                    escaped = true
                }
                ch == '"' -> {
                    current.append(ch)
                    inQuotes = !inQuotes
                }
                ch == delimiter && !inQuotes -> {
                    parts.add(current.toString())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
        }
        parts.add(current.toString())
        return parts
    }

    private fun unescapeRfc2253Value(raw: String): String {
        val trimmed = raw.trim()
        // DER-encoded hex string (#...)
        if (trimmed.startsWith("#") && trimmed.length >= 5) {
            val hex = trimmed.substring(1)
            if (hex.length % 2 == 0) {
                try {
                    val der = ByteArray(hex.length / 2) { i ->
                        hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                    }
                    // Skip ASN.1 tag + length for simple UTF8String/PrintableString
                    if (der.size >= 2 && (der[1].toInt() and 0x80) == 0) {
                        val len = der[1].toInt() and 0x7F
                        if (2 + len <= der.size) {
                            return String(der, 2, len, Charsets.UTF_8)
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        val unquoted = if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
            trimmed.substring(1, trimmed.length - 1)
        } else trimmed

        val out = StringBuilder()
        var i = 0
        while (i < unquoted.length) {
            val ch = unquoted[i]
            if (ch == '\\' && i + 1 < unquoted.length) {
                val next = unquoted[i + 1]
                // RFC 2253 hex pair \XX
                if (i + 2 < unquoted.length && next.isHexDigit() && unquoted[i + 2].isHexDigit()) {
                    val byteList = mutableListOf<Byte>()
                    var j = i
                    while (j + 2 < unquoted.length && unquoted[j] == '\\' &&
                        unquoted[j + 1].isHexDigit() && unquoted[j + 2].isHexDigit()
                    ) {
                        byteList.add(unquoted.substring(j + 1, j + 3).toInt(16).toByte())
                        j += 3
                    }
                    out.append(String(byteList.toByteArray(), Charsets.UTF_8))
                    i = j
                    continue
                }
                out.append(next)
                i += 2
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /**
     * Прямая криптографическая проверка цепочки сертификатов по закреплённым Root CA и Intermediate SubCA НИУ «МЭИ».
     */
    fun verifyMpeiCorporateChain(chain: Array<out X509Certificate>) {
        verifyMpeiCorporateChain(chain, getMpeiCertificates())
    }

    internal fun verifyMpeiCorporateChain(
        chain: Array<out X509Certificate>,
        mpeiCerts: List<X509Certificate>
    ) {
        if (chain.isEmpty()) {
            throw CertificateException("Цепочка сертификатов сервера пуста")
        }
        require(mpeiCerts.isNotEmpty()) { "Список доверенных сертификатов МЭИ пуст" }

        val leaf = chain[0]
        leaf.checkValidity()

        val rootCa = mpeiCerts[0]
        val intermediateCa = mpeiCerts.getOrNull(1)

        rootCa.checkValidity()

        var verified = false
        var lastError: Exception? = null

        // 1. Проверяем подпись конечного сертификата встроенным промежуточным CA
        //    (checkValidity() и verify(rootCa) выполняются только внутри ветки 1, чтобы ротация SubCA не ломала ветки 2 и 3)
        if (intermediateCa != null) {
            try {
                intermediateCa.checkValidity()
                intermediateCa.verify(rootCa.publicKey)
                leaf.verify(intermediateCa.publicKey)
                verified = true
            } catch (e: Exception) {
                lastError = e
            }
        }

        // 2. Либо напрямую корневым CA
        if (!verified) {
            try {
                leaf.verify(rootCa.publicKey)
                verified = true
            } catch (e: Exception) {
                lastError = e
            }
        }

        // 3. Если сервер прислал промежуточный сертификат в цепочке, проверяем его статус CA, keyCertSign, срок и подпись от rootCa
        if (!verified && chain.size > 1) {
            val serverIntermediate = chain[1]
            try {
                if (serverIntermediate.basicConstraints < 0) {
                    throw CertificateException("Промежуточный сертификат chain[1] не является CA (basicConstraints=${serverIntermediate.basicConstraints})")
                }
                val ku = serverIntermediate.keyUsage
                if (ku != null && (ku.size <= 5 || !ku[5])) {
                    throw CertificateException("Промежуточный сертификат chain[1] не имеет флага keyCertSign")
                }
                serverIntermediate.checkValidity()
                serverIntermediate.verify(rootCa.publicKey)
                leaf.verify(serverIntermediate.publicKey)
                verified = true
            } catch (e: Exception) {
                lastError = e
            }
        }

        if (!verified) {
            throw CertificateException(
                "Сертификат сервера (${leaf.subjectX500Principal.name}) не подписан доверенным удостоверяющим центром НИУ «МЭИ»",
                lastError
            )
        }
    }

    fun createMpeiSslContext(imapHost: String = "mail.mpei.ru"): SSLContext {
        val tm = createMpeiTrustManager(imapHost)
        return SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(tm), SecureRandom())
        }
    }
}
