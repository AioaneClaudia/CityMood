package com.gefuhlskarte.citymood.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class TimeContextCalculatorTest {

    private val bucharest = TimeZone.getTimeZone("Europe/Bucharest")

    /** Construiește un moment fix în timp, în fusul orar al Bucureștiului. */
    private fun timestamp(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(bucharest).apply {
            clear()
            set(year, month - 1, day, hour, minute)
        }.timeInMillis

    // ---------- Ora, ziua și weekendul ----------

    @Test
    fun weekdayMorningInAutumn() {
        // Miercuri, 25 noiembrie 2026, 08:30
        val context = TimeContextCalculator.from(
            timestamp(2026, 11, 25, 8, 30),
            latitude = 46.77,
            timeZone = bucharest
        )

        assertEquals(8, context.hourOfDay)
        assertEquals("morning", context.timeOfDay)
        assertEquals(3, context.dayOfWeek) // miercuri
        assertFalse(context.isWeekend)
        assertEquals("autumn", context.season)
    }

    @Test
    fun sundayNightInWinter() {
        // Duminică, 6 decembrie 2026, 23:00
        val context = TimeContextCalculator.from(
            timestamp(2026, 12, 6, 23),
            latitude = 46.77,
            timeZone = bucharest
        )

        assertEquals(23, context.hourOfDay)
        assertEquals("night", context.timeOfDay)
        assertEquals(7, context.dayOfWeek) // duminică = 7 (ISO)
        assertTrue(context.isWeekend)
        assertEquals("winter", context.season)
    }

    @Test
    fun saturdayIsWeekendAndMondayIsNot() {
        val saturday = TimeContextCalculator.from(timestamp(2026, 12, 5, 14), timeZone = bucharest)
        val monday = TimeContextCalculator.from(timestamp(2026, 12, 7, 14), timeZone = bucharest)

        assertEquals(6, saturday.dayOfWeek)
        assertTrue(saturday.isWeekend)

        assertEquals(1, monday.dayOfWeek)
        assertFalse(monday.isWeekend)
    }

    @Test
    fun usesTheGivenTimeZone() {
        // Același moment: 10:00 în București este 08:00 UTC (iarna, UTC+2).
        val moment = timestamp(2026, 12, 8, 10)

        val local = TimeContextCalculator.from(moment, timeZone = bucharest)
        val utc = TimeContextCalculator.from(moment, timeZone = TimeZone.getTimeZone("UTC"))

        assertEquals(10, local.hourOfDay)
        assertEquals(8, utc.hourOfDay)
    }

    // ---------- Momentul zilei: limitele intervalelor ----------

    @Test
    fun timeOfDayBoundaries() {
        val expected = mapOf(
            0 to "night",
            4 to "night",
            5 to "morning",
            11 to "morning",
            12 to "afternoon",
            16 to "afternoon",
            17 to "evening",
            21 to "evening",
            22 to "night",
            23 to "night"
        )

        expected.forEach { (hour, label) ->
            assertEquals("ora $hour", label, TimeContextCalculator.timeOfDay(hour))
        }
    }

    @Test
    fun everyHourHasATimeOfDay() {
        val valid = setOf("night", "morning", "afternoon", "evening")
        for (hour in 0..23) {
            assertTrue("ora $hour", TimeContextCalculator.timeOfDay(hour) in valid)
        }
    }

    // ---------- Anotimpuri ----------

    @Test
    fun meteorologicalSeasonsInNorthernHemisphere() {
        val expected = mapOf(
            1 to "winter", 2 to "winter", 3 to "spring", 4 to "spring",
            5 to "spring", 6 to "summer", 7 to "summer", 8 to "summer",
            9 to "autumn", 10 to "autumn", 11 to "autumn", 12 to "winter"
        )

        expected.forEach { (month, season) ->
            assertEquals("luna $month", season, TimeContextCalculator.season(month))
        }
    }

    @Test
    fun seasonsAreReversedInSouthernHemisphere() {
        assertEquals("summer", TimeContextCalculator.season(1, southernHemisphere = true))
        assertEquals("autumn", TimeContextCalculator.season(4, southernHemisphere = true))
        assertEquals("winter", TimeContextCalculator.season(7, southernHemisphere = true))
        assertEquals("spring", TimeContextCalculator.season(10, southernHemisphere = true))
    }

    @Test
    fun negativeLatitudeMeansSouthernHemisphere() {
        // Ianuarie în Sydney (latitudine negativă) este vară.
        val sydney = TimeContextCalculator.from(
            timestamp(2026, 1, 15, 12),
            latitude = -33.87,
            timeZone = bucharest
        )
        assertEquals("summer", sydney.season)
    }

    @Test
    fun missingLatitudeFallsBackToNorthernHemisphere() {
        val context = TimeContextCalculator.from(
            timestamp(2026, 1, 15, 12),
            latitude = null,
            timeZone = bucharest
        )
        assertEquals("winter", context.season)
    }
}
