package com.gefuhlskarte.citymood.aggregation

import com.gefuhlskarte.citymood.data.cloud.CloudMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceMoodAggregatorTest {

    // Un punct de referință în centrul Clujului
    private val placeLat = 46.7694
    private val placeLon = 23.5898

    // Pe latitudine, 0.0001 grade ≈ 11.1 m
    private val meters50 = 0.00045   // ≈ 50 m
    private val meters90 = 0.0008    // ≈ 89 m
    private val meters150 = 0.00135  // ≈ 150 m
    private val meters500 = 0.0045   // ≈ 500 m

    private var nextTime = 1_000L

    private fun mood(
        label: String,
        valence: Float,
        arousal: Float,
        latOffset: Double? = 0.0,
        lonOffset: Double = 0.0,
        placeName: String = "Test place",
        createdAt: Long = nextTime++
    ) = CloudMood(
        id = "m$createdAt",
        placeName = placeName,
        moodLabel = label,
        emoji = emojiFor(label),
        valence = valence,
        arousal = arousal,
        createdAt = createdAt,
        latitude = latOffset?.let { placeLat + it },
        longitude = latOffset?.let { placeLon + lonOffset }
    )

    private fun emojiFor(label: String) = when (label) {
        "Great" -> "🤩"
        "Happy" -> "😊"
        "Calm" -> "😌"
        "Stressed" -> "😰"
        else -> "😔"
    }

    // ---------- Distanța ----------

    @Test
    fun distanceToTheSamePointIsZero() {
        assertEquals(0.0, PlaceMoodAggregator.distanceMeters(placeLat, placeLon, placeLat, placeLon), 0.001)
    }

    @Test
    fun oneThousandthOfADegreeOfLatitudeIsAbout111Meters() {
        val d = PlaceMoodAggregator.distanceMeters(placeLat, placeLon, placeLat + 0.001, placeLon)
        assertEquals(111.19, d, 0.5)
    }

    @Test
    fun distanceFromClujToBucharestIsAbout326Km() {
        val d = PlaceMoodAggregator.distanceMeters(46.7694, 23.5898, 44.4268, 26.1025)
        assertEquals(325_645.0, d, 1_000.0)
    }

    @Test
    fun distanceIsSymmetric() {
        val ab = PlaceMoodAggregator.distanceMeters(46.77, 23.59, 46.75, 23.60)
        val ba = PlaceMoodAggregator.distanceMeters(46.75, 23.60, 46.77, 23.59)
        assertEquals(ab, ba, 0.0001)
    }

    // ---------- Media unui loc ----------

    @Test
    fun noMoodsMeansNoStats() {
        assertNull(PlaceMoodAggregator.statsFor(placeLat, placeLon, emptyList()))
    }

    @Test
    fun moodsWithoutGpsAreIgnored() {
        val moods = listOf(mood("Happy", 0.5f, 0.5f, latOffset = null))
        assertNull(PlaceMoodAggregator.statsFor(placeLat, placeLon, moods))
    }

    @Test
    fun onlyMoodsWithin100MetersAreCounted() {
        val moods = listOf(
            mood("Happy", 0.6f, 0.4f, latOffset = meters50),    // în rază
            mood("Happy", 0.8f, 0.6f, latOffset = meters90),    // în rază
            mood("Sad", -0.9f, 0.2f, latOffset = meters150),    // în afara razei
            mood("Sad", -0.9f, 0.2f, latOffset = null)          // fără GPS
        )

        val stats = PlaceMoodAggregator.statsFor(placeLat, placeLon, moods)

        assertNotNull(stats)
        assertEquals(2, stats!!.count)
        assertEquals("Happy", stats.dominantMood)
    }

    @Test
    fun averagesAreComputedCorrectly() {
        val moods = listOf(
            mood("Happy", 0.6f, 0.2f),
            mood("Calm", 0.2f, 0.1f),
            mood("Stressed", -0.5f, 0.9f)
        )

        val stats = PlaceMoodAggregator.statsFor(placeLat, placeLon, moods)!!

        assertEquals(3, stats.count)
        assertEquals((0.6f + 0.2f - 0.5f) / 3f, stats.averageValence, 0.0001f)
        assertEquals((0.2f + 0.1f + 0.9f) / 3f, stats.averageArousal, 0.0001f)
    }

    @Test
    fun dominantMoodIsTheMostFrequentOne() {
        val moods = listOf(
            mood("Calm", 0.3f, 0.1f),
            mood("Calm", 0.4f, 0.2f),
            mood("Calm", 0.2f, 0.1f),
            mood("Stressed", -0.6f, 0.9f)
        )

        val stats = PlaceMoodAggregator.statsFor(placeLat, placeLon, moods)!!

        assertEquals("Calm", stats.dominantMood)
        assertEquals("😌", stats.dominantEmoji)
        assertEquals(listOf("Calm" to 3, "Stressed" to 1), stats.moodCounts)
    }

    @Test
    fun onATieTheMostRecentMoodWins() {
        val moods = listOf(
            mood("Sad", -0.7f, 0.3f, createdAt = 100),
            mood("Happy", 0.7f, 0.5f, createdAt = 200),
            mood("Sad", -0.6f, 0.3f, createdAt = 300),
            mood("Happy", 0.6f, 0.5f, createdAt = 400) // cea mai recentă
        )

        val stats = PlaceMoodAggregator.statsFor(placeLat, placeLon, moods)!!

        assertEquals("Happy", stats.dominantMood)
    }

    @Test
    fun moodCountsAreSortedFromMostToLeastFrequent() {
        val moods = listOf(
            mood("Sad", -0.5f, 0.2f),
            mood("Happy", 0.5f, 0.5f),
            mood("Happy", 0.5f, 0.5f),
            mood("Calm", 0.2f, 0.1f),
            mood("Happy", 0.5f, 0.5f),
            mood("Calm", 0.2f, 0.1f)
        )

        val counts = PlaceMoodAggregator.statsFor(placeLat, placeLon, moods)!!.moodCounts

        assertEquals(listOf("Happy" to 3, "Calm" to 2, "Sad" to 1), counts)
    }

    @Test
    fun customRadiusIsRespected() {
        val moods = listOf(mood("Happy", 0.5f, 0.5f, latOffset = meters150))

        assertNull(PlaceMoodAggregator.statsFor(placeLat, placeLon, moods, radiusMeters = 100.0))
        assertNotNull(PlaceMoodAggregator.statsFor(placeLat, placeLon, moods, radiusMeters = 200.0))
    }

    @Test
    fun statsOfEmptyListIsNull() {
        assertNull(PlaceMoodAggregator.statsOf(emptyList()))
    }

    // ---------- Locuri noi, create din stările utilizatorilor ----------

    @Test
    fun moodsNearAKnownPlaceDoNotCreateANewPlace() {
        val moods = listOf(mood("Happy", 0.5f, 0.5f, latOffset = meters50))

        val clusters = PlaceMoodAggregator.clusterUnmatched(
            moods,
            knownPlaces = listOf(placeLat to placeLon)
        )

        assertTrue(clusters.isEmpty())
    }

    @Test
    fun nearbyMoodsFormASinglePlace() {
        val moods = listOf(
            mood("Happy", 0.5f, 0.5f, latOffset = meters500, placeName = "Parc"),
            mood("Calm", 0.3f, 0.1f, latOffset = meters500 + meters50, placeName = "Parc")
        )

        val clusters = PlaceMoodAggregator.clusterUnmatched(
            moods,
            knownPlaces = listOf(placeLat to placeLon)
        )

        assertEquals(1, clusters.size)
        assertEquals(2, clusters[0].moods.size)
        assertEquals("Parc", clusters[0].name)
    }

    @Test
    fun distantMoodsFormSeparatePlaces() {
        val moods = listOf(
            mood("Happy", 0.5f, 0.5f, latOffset = meters500, placeName = "Nord"),
            mood("Sad", -0.5f, 0.2f, latOffset = -meters500, placeName = "Sud")
        )

        val clusters = PlaceMoodAggregator.clusterUnmatched(moods, knownPlaces = emptyList())

        assertEquals(2, clusters.size)
        assertEquals(setOf("Nord", "Sud"), clusters.map { it.name }.toSet())
    }

    @Test
    fun placeNameIsTheMostFrequentlyTypedName() {
        val moods = listOf(
            mood("Happy", 0.5f, 0.5f, placeName = "Olivo"),
            mood("Happy", 0.5f, 0.5f, placeName = "olivo "),   // aceeași denumire, scrisă altfel
            mood("Calm", 0.3f, 0.1f, placeName = "Cafenea")
        )

        val clusters = PlaceMoodAggregator.clusterUnmatched(moods, knownPlaces = emptyList())

        assertEquals(1, clusters.size)
        assertEquals("Olivo", clusters[0].name)
    }

    @Test
    fun placeWithoutTypedNamesGetsADefaultName() {
        val moods = listOf(mood("Happy", 0.5f, 0.5f, placeName = "   "))

        val clusters = PlaceMoodAggregator.clusterUnmatched(moods, knownPlaces = emptyList())

        assertEquals("Loc fără nume", clusters.single().name)
    }

    @Test
    fun moodsWithoutGpsNeverCreatePlaces() {
        val moods = listOf(mood("Happy", 0.5f, 0.5f, latOffset = null))

        val clusters = PlaceMoodAggregator.clusterUnmatched(moods, knownPlaces = emptyList())

        assertTrue(clusters.isEmpty())
    }

    @Test
    fun placeCenterIsTheAverageOfItsMoods() {
        val moods = listOf(
            mood("Happy", 0.5f, 0.5f, latOffset = 0.0),
            mood("Happy", 0.5f, 0.5f, latOffset = meters90)
        )

        val cluster = PlaceMoodAggregator.clusterUnmatched(moods, knownPlaces = emptyList()).single()

        assertEquals(placeLat + meters90 / 2, cluster.latitude, 0.000001)
        assertEquals(placeLon, cluster.longitude, 0.000001)
    }

    @Test
    fun clusterStatsMatchItsMoods() {
        val moods = listOf(
            mood("Stressed", -0.4f, 0.8f, latOffset = meters500),
            mood("Stressed", -0.6f, 0.9f, latOffset = meters500),
            mood("Calm", 0.4f, 0.1f, latOffset = meters500)
        )

        val cluster = PlaceMoodAggregator.clusterUnmatched(moods, knownPlaces = emptyList()).single()
        val stats = PlaceMoodAggregator.statsOf(cluster.moods)!!

        assertEquals(3, stats.count)
        assertEquals("Stressed", stats.dominantMood)
        assertEquals((-0.4f - 0.6f + 0.4f) / 3f, stats.averageValence, 0.0001f)
    }
}
