package ru.mpei.assistant.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationDeepLinkTest {

    @Test
    fun `parseDeepLinkFields returns null when route missing`() {
        assertNull(NotificationHelper.parseDeepLinkFields(null, null, null, null, null))
        assertNull(NotificationHelper.parseDeepLinkFields("   ", "grades", "Физика", null, null))
    }

    @Test
    fun `parseDeepLinkFields parses email notification with UID`() {
        val link = NotificationHelper.parseDeepLinkFields(
            rawRoute = "email",
            rawBarsTab = null,
            subjectName = null,
            measureName = null,
            emailId = 4219L
        )
        assertNotNull(link)
        assertEquals("email", link!!.route)
        assertEquals(4219L, link.emailId)
        assertNull(link.barsTab)
    }

    @Test
    fun `parseDeepLinkFields parses BARS grade notification with subject and measure`() {
        val link = NotificationHelper.parseDeepLinkFields(
            rawRoute = "bars",
            rawBarsTab = NotificationHelper.BARS_TAB_GRADES,
            subjectName = "Электротехника",
            measureName = "1. Контрольная работа №1",
            emailId = null
        )
        assertNotNull(link)
        assertEquals("bars", link!!.route)
        assertEquals(NotificationHelper.BARS_TAB_GRADES, link.barsTab)
        assertEquals("Электротехника", link.subjectName)
        assertEquals("1. Контрольная работа №1", link.measureName)
    }

    @Test
    fun `parseDeepLinkFields normalizes legacy absences route to BARS absences tab`() {
        val link = NotificationHelper.parseDeepLinkFields(
            rawRoute = "absences",
            rawBarsTab = null,
            subjectName = "Физика",
            measureName = null,
            emailId = null
        )
        assertNotNull(link)
        assertEquals("bars", link!!.route)
        assertEquals(NotificationHelper.BARS_TAB_ABSENCES, link.barsTab)
        assertEquals("Физика", link.subjectName)
    }

    @Test
    fun `parseDeepLinkFields rejects invalid routes, non-positive emailId, untrusted barsTab, and strips control chars`() {
        // Недопустимый маршрут отклоняется
        assertNull(
            NotificationHelper.parseDeepLinkFields(
                rawRoute = "evil://inject",
                rawBarsTab = null,
                subjectName = null,
                measureName = null,
                emailId = null
            )
        )

        // emailId <= 0 отбрасывается
        val zeroEmail = NotificationHelper.parseDeepLinkFields(
            rawRoute = "email",
            rawBarsTab = null,
            subjectName = null,
            measureName = null,
            emailId = 0L
        )
        assertNotNull(zeroEmail)
        assertNull(zeroEmail!!.emailId)

        val negativeEmail = NotificationHelper.parseDeepLinkFields(
            rawRoute = "email",
            rawBarsTab = null,
            subjectName = null,
            measureName = null,
            emailId = -5L
        )
        assertNull(negativeEmail!!.emailId)

        // Недопустимый barsTab сбрасывается на grades, управляющие символы вырезаются, длина ограничивается 200
        val longSubject = "А\u0000\n\t" + "Б".repeat(300)
        val sanitizedBars = NotificationHelper.parseDeepLinkFields(
            rawRoute = "bars",
            rawBarsTab = "arbitrary_tab",
            subjectName = longSubject,
            measureName = "КМ\u0007 №1",
            emailId = null
        )
        assertNotNull(sanitizedBars)
        assertEquals(NotificationHelper.BARS_TAB_GRADES, sanitizedBars!!.barsTab)
        assertEquals(NotificationHelper.MAX_EXTRA_TEXT_LENGTH, sanitizedBars.subjectName!!.length)
        assertEquals("А" + "Б".repeat(199), sanitizedBars.subjectName)
        assertEquals("КМ №1", sanitizedBars.measureName)
    }
}
