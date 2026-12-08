package com.gefuhlskarte.citymood.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeatherAndSocialContextTest {

    // ---------- Codurile meteo WMO de la Open-Meteo ----------

    @Test
    fun weatherCodesAreGroupedIntoCategories() {
        val expected = mapOf(
            0 to "clear",
            1 to "partly_cloudy",
            2 to "partly_cloudy",
            3 to "overcast",
            45 to "fog",
            48 to "fog",
            51 to "drizzle",
            57 to "drizzle",
            61 to "rain",
            67 to "rain",
            80 to "rain",
            82 to "rain",
            71 to "snow",
            77 to "snow",
            85 to "snow",
            86 to "snow",
            95 to "thunderstorm",
            99 to "thunderstorm"
        )

        expected.forEach { (code, category) ->
            assertEquals("cod $code", category, WeatherService.describeWeatherCode(code))
        }
    }

    @Test
    fun unknownWeatherCodesAreMarkedUnknown() {
        listOf(-1, 4, 50, 70, 90, 100).forEach { code ->
            assertEquals("cod $code", "unknown", WeatherService.describeWeatherCode(code))
        }
    }

    @Test
    fun everyWeatherCategoryHasItsOwnEmoji() {
        val categories = listOf(
            "clear", "partly_cloudy", "overcast", "fog",
            "drizzle", "rain", "snow", "thunderstorm"
        )
        val fallback = WeatherService.emojiFor(null)

        categories.forEach { category ->
            assertNotEquals(category, fallback, WeatherService.emojiFor(category))
        }
        assertEquals(categories.size, categories.map { WeatherService.emojiFor(it) }.toSet().size)
    }

    // ---------- Cu cine este utilizatorul ----------

    @Test
    fun socialContextIsFoundByItsSavedKey() {
        SocialContext.entries.forEach { option ->
            assertEquals(option, SocialContext.fromKey(option.key))
        }
    }

    @Test
    fun unknownOrMissingSocialContextReturnsNull() {
        assertNull(SocialContext.fromKey(null))
        assertNull(SocialContext.fromKey(""))
        assertNull(SocialContext.fromKey("Friends")) // cheile sunt cu litere mici
        assertNull(SocialContext.fromKey("aliens"))
    }

    @Test
    fun socialContextKeysAreUnique() {
        val keys = SocialContext.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }
}
