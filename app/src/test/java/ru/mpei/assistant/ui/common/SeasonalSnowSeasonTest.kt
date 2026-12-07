package ru.mpei.assistant.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SeasonalSnowSeasonTest {

    @Test
    fun `isWinterSnowSeason active from Nov 15 to Feb 15 inclusive`() {
        assertFalse(isWinterSnowSeason(LocalDate.of(2026, 11, 14)))
        assertTrue(isWinterSnowSeason(LocalDate.of(2026, 11, 15)))
        assertTrue(isWinterSnowSeason(LocalDate.of(2026, 11, 30)))

        assertTrue(isWinterSnowSeason(LocalDate.of(2026, 12, 1)))
        assertTrue(isWinterSnowSeason(LocalDate.of(2026, 12, 31)))

        assertTrue(isWinterSnowSeason(LocalDate.of(2027, 1, 1)))
        assertTrue(isWinterSnowSeason(LocalDate.of(2027, 1, 31)))

        assertTrue(isWinterSnowSeason(LocalDate.of(2027, 2, 1)))
        assertTrue(isWinterSnowSeason(LocalDate.of(2027, 2, 15)))
        assertFalse(isWinterSnowSeason(LocalDate.of(2027, 2, 16)))

        assertFalse(isWinterSnowSeason(LocalDate.of(2026, 3, 1)))
        assertFalse(isWinterSnowSeason(LocalDate.of(2026, 7, 15)))
        assertFalse(isWinterSnowSeason(LocalDate.of(2026, 10, 31)))
    }
}
