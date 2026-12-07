package ru.mpei.assistant.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mpei.assistant.data.network.OsepMailClient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.security.auth.x500.X500Principal

class MpeiCertificatesTest {

    companion object {
        private const val MITM_SELF_SIGNED_MPEI_CERT_PEM = """-----BEGIN CERTIFICATE-----
MIIDIzCCAgugAwIBAgIIPxnOTkT8ELcwDQYJKoZIhvcNAQEMBQAwQDELMAkGA1UE
BhMCUlUxGjAYBgNVBAoTEUF0dGFja2VyIE1JVE0gT3JnMRUwEwYDVQQDEwxtYWls
Lm1wZWkucnUwHhcNMjYxMTE2MjMxNzE1WhcNMjcxMTE2MjMxNzE1WjBAMQswCQYD
VQQGEwJSVTEaMBgGA1UEChMRQXR0YWNrZXIgTUlUTSBPcmcxFTATBgNVBAMTDG1h
aWwubXBlaS5ydTCCASIwDQYJKoZIhvcNAQEBBQADggEPADCCAQoCggEBAMVo8D+c
7x9nhRJ52SXwHWK6gUZZuJwVlai8DRLxTX9t77lPCXltK2AEUPv0OCw41X6Ji5sc
qI8m5CIdbqKNTKG7l69C2p8zaphiAR0ZrE6X/aGKULfqLA7oiAM2Q9C8wi/BRZ1r
scroeXjtdIgln3cY/WcZPSPIqfzOwMlwsBQU+0X2zik0WoMJGlfOCb+S3zrGFp6D
1HqnjVvZTmtj9MWuHSHMHKCKLix2GwV6Vc2hQI5i6+fn6PGfejhFiD3hjU+8lyqM
oNTxKLWQYca1c64bcS0lNEnPFCUnXj94j1S70pTuYl6ny3Pa+deLEI5y+tt0kY+y
a4c1StGf5t/TI9MCAwEAAaMhMB8wHQYDVR0OBBYEFAyleB+ujcrdfASpJr8p6Lp7
8A1OMA0GCSqGSIb3DQEBDAUAA4IBAQBEQq/ZWUWqBvPCYCCVFQ3+6ePOnbZe/Mdj
gL0HpEcvvRFNJt0h4rBErJhYIX+lOyRSDCoajD/ziSffIYZHNN1uE+0tnMJa9xO2
QCszsKKW1gFKVXYCvq+TgOVracUnwuOZYyPjQo9CruZYROea6sdfBWWCYzfFQwIC
ZLYxHz+nxzqIsXjqTT8WES/2vB0HbfJIO4WXGrAjza4Sn+3T88OHUj7Q2HEkPS56
H3mh7RRvHskSyb5/x2qM47YYqZY1YTtc3MxDF9vV3NJyl2GTaNEauWTqoIichjlx
QuIJxWcKJwNOL4KG/1pYEt+pA0FLoKwpes+IDuD++qj3TPBfff77
-----END CERTIFICATE-----"""

        private const val UNTRUSTED_WRONG_HOST_CERT_PEM = """-----BEGIN CERTIFICATE-----
MIIDKDCCAhCgAwIBAgIJAPCHpVvNaDMHMA0GCSqGSIb3DQEBDAUAMEIxCzAJBgNV
BAYTAlJVMRcwFQYDVQQKEw5NYWxpY2lvdXMgSG9zdDEaMBgGA1UEAxMRZXZpbC5h
dHRhY2tlci5jb20wHhcNMjYxMTE2MjMxNzIzWhcNMjcxMTE2MjMxNzIzWjBCMQsw
CQYDVQQGEwJSVTEXMBUGA1UEChMOTWFsaWNpb3VzIEhvc3QxGjAYBgNVBAMTEWV2
aWwuYXR0YWNrZXIuY29tMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA
2Sc04vXevZRn9icTVFFnyxh4zIPYW0XPm76odx1or7gUMYpbZuBSJb4nzEEefm9M
WX6PGTlsm+0/nDYQFwHycivhsR4wjd4hquyDXYrU1Jfjhtl5lI8rtNvJFszqmHK1
2BaElVAxUgnpQBXPBOh705U4kufICXPfOtoOetG8xasFtuGZO0OtfDdXp/fGyB+t
0StLH5wL4HPyJcCTilFjirmBU999kFWzUg0bVUljH9ISUEPnKe+9CrAzmxI7eeeB
C0z0mE+BiL59l4YdQu85GdI/aLPjg5MscSjIEyuq+62KdRwRfxb+ZNRZvdHtBMMg
3/JmJ4pKYP4uNJul3w5YgQIDAQABoyEwHzAdBgNVHQ4EFgQUY6xiBIPKybeO1ezx
ElPiwg0ulFQwDQYJKoZIhvcNAQEMBQADggEBAJq1g3J2+jXqoN8baweBXOI98DzF
3BNjEcDryyYw2TcrSoDjZGbLEiMHv72QCO2vXbV/77UtCJiYlalQGbdjfbZtbtqW
RxXb014T0GoyhXPG5THzwD1bjI1XjKBuRfZpir537St+An9i1bQzI4jxpi9xi7n/
Fx5Ijr+u4m15V3Z9FGM3mR85HVNTws8rbPUNOfRj5xTv0A9uOipwQg1z+hOiZhUS
v6NWB2Yf1MMedZhgn0/YiAg/ciVawyYLsmCVOGRjcUZhNe4FAWHXMJ2OQz1reGDN
YLa/czklbyuyEwDIBfz01hQDOYlowkk7aUvQ/gIP2u61y/twkmo+4DN7A5I=
-----END CERTIFICATE-----"""

        private fun parsePem(pem: String): X509Certificate {
            val cf = CertificateFactory.getInstance("X.509")
            return cf.generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8))) as X509Certificate
        }

        // Pure-JDK ASN.1 DER X.509 v3 generator for unit tests (no internal JDK APIs)
        private fun derTag(tag: Int, content: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(tag)
            val len = content.size
            when {
                len < 128 -> out.write(len)
                len < 256 -> {
                    out.write(0x81)
                    out.write(len)
                }
                else -> {
                    out.write(0x82)
                    out.write((len shr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
            }
            out.write(content)
            return out.toByteArray()
        }

        private fun derSeq(vararg items: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            items.forEach { out.write(it) }
            return derTag(0x30, out.toByteArray())
        }

        private fun derSet(vararg items: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            items.forEach { out.write(it) }
            return derTag(0x31, out.toByteArray())
        }

        private fun derInt(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

        private fun derBitString(bytes: ByteArray, unusedBits: Int = 0): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(unusedBits)
            out.write(bytes)
            return derTag(0x03, out.toByteArray())
        }

        private fun derOctetString(bytes: ByteArray): ByteArray = derTag(0x04, bytes)

        private fun derOid(vararg oidBytes: Int): ByteArray =
            derTag(0x06, oidBytes.map { it.toByte() }.toByteArray())

        private fun derUtcTime(date: Date): ByteArray {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return derTag(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
        }

        private fun derAlgSha256WithRsa(): ByteArray = derSeq(
            derOid(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B), // 1.2.840.113549.1.1.11
            derTag(0x05, ByteArray(0))
        )

        private fun derExtension(oid: ByteArray, critical: Boolean, value: ByteArray): ByteArray {
            return if (critical) {
                derSeq(oid, derTag(0x01, byteArrayOf(0xFF.toByte())), derOctetString(value))
            } else {
                derSeq(oid, derOctetString(value))
            }
        }

        private fun buildTestCert(
            subjectCn: String,
            issuerPrincipal: X500Principal,
            subjectKey: PublicKey,
            issuerKey: PrivateKey,
            serial: Long,
            notBefore: Date = Date(System.currentTimeMillis() - 86_400_000L),
            notAfter: Date = Date(System.currentTimeMillis() + 30L * 86_400_000L),
            isCa: Boolean? = null,
            keyUsageByte: Int? = null,
            sanDnsNames: List<String> = emptyList(),
            sanRfc822Names: List<String> = emptyList()
        ): X509Certificate {
            val subjectPrincipal = X500Principal("CN=$subjectCn")
            val exts = mutableListOf<ByteArray>()

            if (isCa != null) {
                // OID 2.5.29.19 basicConstraints
                val bcSeq = if (isCa) derSeq(derTag(0x01, byteArrayOf(0xFF.toByte()))) else derSeq()
                exts.add(derExtension(derOid(0x55, 0x1D, 0x13), critical = true, bcSeq))
            }
            if (keyUsageByte != null) {
                // OID 2.5.29.15 keyUsage
                exts.add(derExtension(derOid(0x55, 0x1D, 0x0F), critical = true, derBitString(byteArrayOf(keyUsageByte.toByte()), 0)))
            }
            if (sanDnsNames.isNotEmpty() || sanRfc822Names.isNotEmpty()) {
                // OID 2.5.29.17 subjectAltName
                val sanEntries = mutableListOf<ByteArray>()
                sanRfc822Names.forEach { sanEntries.add(derTag(0x81, it.toByteArray(Charsets.UTF_8))) } // [1] rfc822Name
                sanDnsNames.forEach { sanEntries.add(derTag(0x82, it.toByteArray(Charsets.UTF_8))) }   // [2] dNSName
                exts.add(derExtension(derOid(0x55, 0x1D, 0x11), critical = false, derSeq(*sanEntries.toTypedArray())))
            }

            val versionField = derTag(0xA0, derInt(BigInteger.valueOf(2))) // v3
            val validity = derSeq(derUtcTime(notBefore), derUtcTime(notAfter))
            val spki = subjectKey.encoded
            val tbsFields = mutableListOf(
                versionField,
                derInt(BigInteger.valueOf(serial)),
                derAlgSha256WithRsa(),
                issuerPrincipal.encoded,
                validity,
                subjectPrincipal.encoded,
                spki
            )
            if (exts.isNotEmpty()) {
                tbsFields.add(derTag(0xA3, derSeq(*exts.toTypedArray())))
            }
            val tbsCert = derSeq(*tbsFields.toTypedArray())

            val sig = Signature.getInstance("SHA256withRSA").apply {
                initSign(issuerKey)
                update(tbsCert)
            }.sign()

            val fullCert = derSeq(tbsCert, derAlgSha256WithRsa(), derBitString(sig))
            val cf = CertificateFactory.getInstance("X.509")
            return cf.generateCertificate(ByteArrayInputStream(fullCert)) as X509Certificate
        }

        private fun generateRsaKeyPair(): KeyPair {
            return KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        }
    }

    @Test
    fun testCertificatesParsedSuccessfully() {
        val certs = MpeiCertificates.getMpeiCertificates()
        assertEquals(2, certs.size)

        val root = certs[0]
        val intermediate = certs[1]

        assertTrue(root.subjectX500Principal.name.contains("MPEI (TU)"))
        assertTrue(intermediate.subjectX500Principal.name.contains("public-PUBLICCA-CA"))
    }

    @Test
    fun testTrustManagerCreation() {
        val tm = MpeiCertificates.createMpeiTrustManager("mail.mpei.ru")
        assertNotNull(tm)
        assertTrue(tm.acceptedIssuers.isNotEmpty())
    }

    @Test
    fun testSslContextCreation() {
        val sslContext = MpeiCertificates.createMpeiSslContext("mail.mpei.ru")
        assertNotNull(sslContext)
        assertNotNull(sslContext.socketFactory)
    }

    @Test
    fun testRejectionOfUntrustedSelfSignedCertificateEvenWithMatchingHostname() {
        val tm = MpeiCertificates.createMpeiTrustManager("mail.mpei.ru")
        val mitmCert = parsePem(MITM_SELF_SIGNED_MPEI_CERT_PEM)

        // Сертификат выпущен для mail.mpei.ru, но самоподписан злоумышленником
        // Валидатор обязан отклонить его с CertificateException (отсутствие доверенного CA)
        assertThrows(CertificateException::class.java) {
            tm.checkServerTrusted(arrayOf(mitmCert), "RSA")
        }
    }

    @Test
    fun testRejectionOfUntrustedCertificateWithWrongHostname() {
        val tm = MpeiCertificates.createMpeiTrustManager("mail.mpei.ru")
        val wrongHostCert = parsePem(UNTRUSTED_WRONG_HOST_CERT_PEM)

        assertThrows(CertificateException::class.java) {
            tm.checkServerTrusted(arrayOf(wrongHostCert), "RSA")
        }
    }

    @Test
    fun testRejectionOfEmptyOrNullCertificateChain() {
        val tm = MpeiCertificates.createMpeiTrustManager("mail.mpei.ru")

        assertThrows(CertificateException::class.java) {
            tm.checkServerTrusted(emptyArray(), "RSA")
        }

        assertThrows(CertificateException::class.java) {
            tm.checkServerTrusted(null, "RSA")
        }
    }

    @Test
    fun testOsepMailClientSessionPropertiesAreStrictAndDoNotTrustHostBlindly() {
        val client = OsepMailClient()
        val session = client.createSession()
        val props = session.properties

        // КРИТИЧЕСКАЯ ПРОВЕРКА БЕЗОПАСНОСТИ:
        // 1. mail.imaps.ssl.trust ОБЯЗАН отсутствовать, чтобы JavaMail не отключал проверку цепочки CA!
        assertNull(
            "mail.imaps.ssl.trust must NEVER be set because it bypasses CA chain validation!",
            props.getProperty("mail.imaps.ssl.trust")
        )

        // 2. Включена строгая проверка соответствия имени хоста
        assertEquals("true", props.getProperty("mail.imaps.ssl.checkserveridentity"))

        // 3. Установлена защищённая сокет-фабрика на основе цепочки сертификатов МЭИ
        assertNotNull(props.get("mail.imaps.ssl.socketFactory"))

        // 4. Запрещён автоматический откат на незащищённый стандартный сокет
        assertEquals("false", props.getProperty("mail.imaps.ssl.socketFactory.fallback"))
    }

    @Test
    fun testVerifyMpeiCorporateChainRejectsForgedCertificates() {
        val mitmCert = parsePem(MITM_SELF_SIGNED_MPEI_CERT_PEM)
        assertThrows(CertificateException::class.java) {
            MpeiCertificates.verifyMpeiCorporateChain(arrayOf(mitmCert))
        }
    }

    @Test
    fun testRejectsChainWhereServerIntermediateIsNotCa() {
        val rootKp = generateRsaKeyPair()
        val nonCaKp = generateRsaKeyPair()
        val leafKp = generateRsaKeyPair()

        val rootCert = buildTestCert(
            subjectCn = "Test MPEI Root CA",
            issuerPrincipal = X500Principal("CN=Test MPEI Root CA"),
            subjectKey = rootKp.public,
            issuerKey = rootKp.private,
            serial = 1L,
            isCa = true,
            keyUsageByte = 0x04 // keyCertSign (bit 5 in MSB-first: 0x80>>5 = 0x04)
        )
        val expiredEmbeddedSubCa = buildTestCert(
            subjectCn = "Expired SubCA",
            issuerPrincipal = rootCert.subjectX500Principal,
            subjectKey = generateRsaKeyPair().public,
            issuerKey = rootKp.private,
            serial = 2L,
            notBefore = Date(System.currentTimeMillis() - 10L * 86_400_000L),
            notAfter = Date(System.currentTimeMillis() - 1L * 86_400_000L),
            isCa = true,
            keyUsageByte = 0x04
        )
        // chain[1] подписан rootCa, но НЕ является CA (basicConstraints = -1, т.е. extension отсутствует или CA=false)
        val nonCaIntermediate = buildTestCert(
            subjectCn = "End Entity Pretending To Be Intermediate",
            issuerPrincipal = rootCert.subjectX500Principal,
            subjectKey = nonCaKp.public,
            issuerKey = rootKp.private,
            serial = 3L,
            isCa = false
        )
        val leafSignedByNonCa = buildTestCert(
            subjectCn = "mail.mpei.ru",
            issuerPrincipal = nonCaIntermediate.subjectX500Principal,
            subjectKey = leafKp.public,
            issuerKey = nonCaKp.private,
            serial = 4L,
            sanDnsNames = listOf("mail.mpei.ru")
        )

        assertThrows(CertificateException::class.java) {
            MpeiCertificates.verifyMpeiCorporateChain(
                chain = arrayOf(leafSignedByNonCa, nonCaIntermediate),
                mpeiCerts = listOf(rootCert, expiredEmbeddedSubCa)
            )
        }
    }

    @Test
    fun testRejectsCertificateWhenSanHasForeignDomainEvenIfCnMatches() {
        val rootKp = generateRsaKeyPair()
        val leafKp = generateRsaKeyPair()

        val rootCert = buildTestCert(
            subjectCn = "Test MPEI Root CA",
            issuerPrincipal = X500Principal("CN=Test MPEI Root CA"),
            subjectKey = rootKp.public,
            issuerKey = rootKp.private,
            serial = 10L,
            isCa = true,
            keyUsageByte = 0x04
        )
        // CN = mail.mpei.ru, но SAN dNSName = evil.com -> по RFC 6125 откат на CN запрещён!
        val leafWithWrongSan = buildTestCert(
            subjectCn = "mail.mpei.ru",
            issuerPrincipal = rootCert.subjectX500Principal,
            subjectKey = leafKp.public,
            issuerKey = rootKp.private,
            serial = 11L,
            sanDnsNames = listOf("evil.com")
        )

        val tm = MpeiCertificates.createMpeiTrustManager("mail.mpei.ru", listOf(rootCert))
        assertThrows(CertificateException::class.java) {
            tm.checkServerTrusted(arrayOf(leafWithWrongSan), "RSA")
        }

        // SAN содержит только rfc822Name (не dNSName), а CN = evil.com -> тоже должен быть отклонён!
        val leafWithRfc822Only = buildTestCert(
            subjectCn = "evil.com",
            issuerPrincipal = rootCert.subjectX500Principal,
            subjectKey = leafKp.public,
            issuerKey = rootKp.private,
            serial = 12L,
            sanRfc822Names = listOf("mail.mpei.ru")
        )
        assertThrows(CertificateException::class.java) {
            tm.checkServerTrusted(arrayOf(leafWithRfc822Only), "RSA")
        }
    }

    @Test
    fun testAcceptsValidChainWithNewServerIntermediateEvenWhenEmbeddedSubCaExpired() {
        val rootKp = generateRsaKeyPair()
        val newSubCaKp = generateRsaKeyPair()
        val leafKp = generateRsaKeyPair()

        val rootCert = buildTestCert(
            subjectCn = "Test MPEI Root CA",
            issuerPrincipal = X500Principal("CN=Test MPEI Root CA"),
            subjectKey = rootKp.public,
            issuerKey = rootKp.private,
            serial = 20L,
            isCa = true,
            keyUsageByte = 0x04 // keyCertSign
        )
        val expiredEmbeddedSubCa = buildTestCert(
            subjectCn = "Old SubCA",
            issuerPrincipal = rootCert.subjectX500Principal,
            subjectKey = generateRsaKeyPair().public,
            issuerKey = rootKp.private,
            serial = 21L,
            notBefore = Date(System.currentTimeMillis() - 10L * 86_400_000L),
            notAfter = Date(System.currentTimeMillis() - 1L * 86_400_000L),
            isCa = true,
            keyUsageByte = 0x04
        )
        val newServerSubCa = buildTestCert(
            subjectCn = "Rotated MPEI SubCA",
            issuerPrincipal = rootCert.subjectX500Principal,
            subjectKey = newSubCaKp.public,
            issuerKey = rootKp.private,
            serial = 22L,
            isCa = true,
            keyUsageByte = 0x04 // keyCertSign
        )
        val leafCert = buildTestCert(
            subjectCn = "mail.mpei.ru",
            issuerPrincipal = newServerSubCa.subjectX500Principal,
            subjectKey = leafKp.public,
            issuerKey = newSubCaKp.private,
            serial = 23L,
            sanDnsNames = listOf("mail.mpei.ru")
        )

        val tm = MpeiCertificates.createMpeiTrustManager(
            imapHost = "mail.mpei.ru",
            customCertificates = listOf(rootCert, expiredEmbeddedSubCa)
        )
        // Должно успешно пройти без исключений
        tm.checkServerTrusted(arrayOf(leafCert, newServerSubCa), "RSA")
    }

    @Test
    fun testExtractCommonNameHandlesEscapedCommas() {
        val principal = X500Principal("""CN=mail.mpei.ru,OU=Dept\, One,O="MPEI, Inc.",C=RU""")
        assertEquals("mail.mpei.ru", MpeiCertificates.extractCommonName(principal))
    }
}
