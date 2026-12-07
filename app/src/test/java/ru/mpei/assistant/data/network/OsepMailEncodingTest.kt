package ru.mpei.assistant.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.util.Properties
import javax.mail.Session
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart

class OsepMailEncodingTest {

    private val sampleRussian = "Уважаемый(ая) студент НИУ «МЭИ»! Просим проверить квитанцию."

    @Test
    fun `decodeEmailPartBytes decodes UTF-8 without charset header`() {
        val bytes = sampleRussian.toByteArray(Charsets.UTF_8)
        val decoded = OsepMailClient.decodeEmailPartBytes(
            bytes = bytes,
            contentType = "text/plain",
            isHtml = false
        )
        assertEquals(sampleRussian, decoded)
    }

    @Test
    fun `decodeEmailPartBytes decodes UTF-8 when header wrongly specifies ISO-8859-1`() {
        val bytes = sampleRussian.toByteArray(Charsets.UTF_8)
        val decoded = OsepMailClient.decodeEmailPartBytes(
            bytes = bytes,
            contentType = "text/plain; charset=ISO-8859-1",
            isHtml = false
        )
        assertEquals(sampleRussian, decoded)
    }

    @Test
    fun `decodeEmailPartBytes decodes UTF-8 when header wrongly specifies US-ASCII`() {
        val bytes = sampleRussian.toByteArray(Charsets.UTF_8)
        val decoded = OsepMailClient.decodeEmailPartBytes(
            bytes = bytes,
            contentType = "text/html; charset=us-ascii",
            isHtml = true
        )
        assertEquals(sampleRussian, decoded)
    }

    @Test
    fun `decodeEmailPartBytes decodes windows-1251`() {
        val cp1251 = Charset.forName("windows-1251")
        val bytes = sampleRussian.toByteArray(cp1251)
        val decoded = OsepMailClient.decodeEmailPartBytes(
            bytes = bytes,
            contentType = "text/plain; charset=windows-1251",
            isHtml = false
        )
        assertEquals(sampleRussian, decoded)
    }

    @Test
    fun `decodeEmailPartBytes decodes KOI8-R`() {
        val koi8r = Charset.forName("KOI8-R")
        val bytes = "Уважаемый студент МЭИ! Расписание обновлено.".toByteArray(koi8r)
        val decoded = OsepMailClient.decodeEmailPartBytes(
            bytes = bytes,
            contentType = "text/plain; charset=koi8-r",
            isHtml = false
        )
        assertEquals("Уважаемый студент МЭИ! Расписание обновлено.", decoded)
    }

    @Test
    fun `decodeEmailPartBytes reads HTML meta charset when Content-Type lacks charset`() {
        val koi8r = Charset.forName("KOI8-R")
        val html = """<html><head><meta charset="koi8-r"></head><body><p>Квитанция на оплату</p></body></html>"""
        val bytes = html.toByteArray(koi8r)
        val decoded = OsepMailClient.decodeEmailPartBytes(
            bytes = bytes,
            contentType = "text/html",
            isHtml = true
        )
        assertTrue(decoded.contains("Квитанция на оплату"))
    }

    @Test
    fun `repairUtf8MojibakeIfNeeded repairs UTF-8 bytes interpreted as CP1252 or ISO-8859-1`() {
        val mojibake = "Ð£Ð²Ð°Ð¶Ð°ÐµÐ¼Ñ‹Ð¹(Ð°Ñ\u008F)"
        val repaired = OsepMailClient.repairUtf8MojibakeIfNeeded(mojibake)
        assertEquals("Уважаемый(ая)", repaired)

        val validRussian = "Обычный русский текст без повреждений"
        assertEquals(validRussian, OsepMailClient.repairUtf8MojibakeIfNeeded(validRussian))
    }

    @Test
    fun `extractBody decodes raw MIME email with UTF-8 bytes and ISO-8859-1 Content-Type`() {
        val bodyUtf8 = "<html><body><p>$sampleRussian</p></body></html>"
        val rawMime = buildString {
            append("From: receipts@mpei.ru\r\n")
            append("Subject: =?UTF-8?B?0JrQstC40YLQsNC90YbQuNGP?=\r\n")
            append("MIME-Version: 1.0\r\n")
            append("Content-Type: text/html; charset=ISO-8859-1\r\n")
            append("Content-Transfer-Encoding: 8bit\r\n")
            append("\r\n")
            append(String(bodyUtf8.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1))
        }

        val session = Session.getInstance(Properties())
        val msg = MimeMessage(session, ByteArrayInputStream(rawMime.toByteArray(Charsets.ISO_8859_1)))
        val client = OsepMailClient()
        val (plain, html) = client.extractBody(msg)

        assertTrue("Expected Russian text in plain body, got: $plain", plain.contains("Уважаемый(ая) студент"))
        assertTrue("Expected Russian text in html body, got: $html", html?.contains("Уважаемый(ая) студент") == true)
    }

    @Test
    fun `extractBody decodes multipart MIME with windows-1251 and KOI8-R parts`() {
        val session = Session.getInstance(Properties())
        val msg = MimeMessage(session)
        val mp = MimeMultipart("alternative")

        val cp1251Text = "Привет от деканата (windows-1251)"
        val koi8Html = "<html><body><p>Письмо в кодировке KOI8-R</p></body></html>"

        val part1 = MimeBodyPart().apply {
            setDataHandler(
                javax.activation.DataHandler(
                    javax.mail.util.ByteArrayDataSource(
                        cp1251Text.toByteArray(Charset.forName("windows-1251")),
                        "text/plain; charset=windows-1251"
                    )
                )
            )
        }
        val part2 = MimeBodyPart().apply {
            setDataHandler(
                javax.activation.DataHandler(
                    javax.mail.util.ByteArrayDataSource(
                        koi8Html.toByteArray(Charset.forName("KOI8-R")),
                        "text/html; charset=koi8-r"
                    )
                )
            )
        }
        mp.addBodyPart(part1)
        mp.addBodyPart(part2)
        msg.setContent(mp)
        msg.saveChanges()

        val client = OsepMailClient()
        val (plain, html) = client.extractBody(msg)

        assertEquals(cp1251Text, plain)
        assertEquals(koi8Html, html)
    }
}
