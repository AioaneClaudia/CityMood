package com.gefuhlskarte.citymood.aggregation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceRecommenderTest {

    /** Statistici de test pentru un loc cu [count] stări, din care [dominantCount] sunt [dominant]. */
    private fun stats(
        valence: Float,
        arousal: Float,
        count: Int = 12,
        dominant: String = "Calm",
        dominantCount: Int = count
    ): PlaceMoodStats {
        val agreement = dominantCount.toFloat() / count
        return PlaceMoodStats(
            count = count,
            averageValence = valence,
            averageArousal = arousal,
            dominantMood = dominant,
            dominantEmoji = "😌",
            moodCounts = listOf(dominant to dominantCount),
            agreement = agreement,
            reliability = PlaceMoodAggregator.reliability(count, agreement)
        )
    }

    // ---------- Scorul de încredere ----------

    @Test
    fun noMoodsMeansZeroReliability() {
        assertEquals(0f, PlaceMoodAggregator.reliability(0, 1f), 0.0001f)
    }

    @Test
    fun moreMoodsMeanMoreReliability() {
        val one = PlaceMoodAggregator.reliability(1, 1f)
        val five = PlaceMoodAggregator.reliability(5, 1f)
        val twenty = PlaceMoodAggregator.reliability(20, 1f)

        assertEquals(1f / 6f, one, 0.0001f)   // 1 / (1 + 5)
        assertEquals(0.5f, five, 0.0001f)     // 5 / (5 + 5)
        assertTrue(twenty > five && five > one)
    }

    @Test
    fun disagreementLowersReliability() {
        val agreeing = PlaceMoodAggregator.reliability(10, agreement = 1f)
        val split = PlaceMoodAggregator.reliability(10, agreement = 0.4f)

        assertTrue(agreeing > split)
        // Chiar și la dezacord total, scorul nu scade sub jumătate din scorul de date
        assertEquals(10f / 15f * 0.7f, split, 0.0001f)
    }

    @Test
    fun aSingleMoodCanNeverGiveHighReliability() {
        assertEquals(ReliabilityLevel.LOW, ReliabilityLevel.of(PlaceMoodAggregator.reliability(1, 1f)))
    }

    @Test
    fun reliabilityLevels() {
        assertEquals(ReliabilityLevel.LOW, ReliabilityLevel.of(0.2f))
        assertEquals(ReliabilityLevel.MEDIUM, ReliabilityLevel.of(0.35f))
        assertEquals(ReliabilityLevel.MEDIUM, ReliabilityLevel.of(0.59f))
        assertEquals(ReliabilityLevel.HIGH, ReliabilityLevel.of(0.6f))
    }

    @Test
    fun aggregatorFillsInAgreementAndReliability() {
        val moods = listOf("Calm", "Calm", "Calm", "Sad").mapIndexed { i, label ->
            com.gefuhlskarte.citymood.data.cloud.CloudMood(
                id = "m$i", placeName = "P", moodLabel = label, emoji = "x",
                valence = 0f, arousal = 0f, createdAt = i.toLong(),
                latitude = 46.77, longitude = 23.59
            )
        }

        val stats = PlaceMoodAggregator.statsFor(46.77, 23.59, moods)!!

        assertEquals(0.75f, stats.agreement, 0.0001f)
        assertEquals(PlaceMoodAggregator.reliability(4, 0.75f), stats.reliability, 0.0001f)
    }

    // ---------- Mood-Congruent ----------

    @Test
    fun congruentRecommendsPlacesThatMatchYourMood() {
        val places = mapOf(
            "calm_park" to stats(valence = 0.4f, arousal = 0.15f, dominant = "Calm"),
            "busy_bar" to stats(valence = 0.7f, arousal = 0.8f, dominant = "Great"),
            "sad_station" to stats(valence = -0.6f, arousal = 0.2f, dominant = "Sad")
        )

        val result = PlaceRecommender.recommend("Calm", RecommendationMode.CONGRUENT, places)

        assertEquals("calm_park", result.first().placeId)
    }

    @Test
    fun congruentForStressedCanRecommendStressfulPlaces() {
        val places = mapOf(
            "calm_park" to stats(valence = 0.4f, arousal = 0.15f),
            "crowded_square" to stats(valence = -0.5f, arousal = 0.8f, dominant = "Stressed")
        )

        val result = PlaceRecommender.recommend("Stressed", RecommendationMode.CONGRUENT, places)

        assertEquals("crowded_square", result.first().placeId)
    }

    // ---------- Mood-Repair ----------

    @Test
    fun repairForStressedRecommendsCalmPleasantPlaces() {
        val places = mapOf(
            "calm_park" to stats(valence = 0.45f, arousal = 0.2f, dominant = "Calm"),
            "party_club" to stats(valence = 0.7f, arousal = 0.85f, dominant = "Great"),
            "crowded_square" to stats(valence = -0.5f, arousal = 0.8f, dominant = "Stressed")
        )

        val result = PlaceRecommender.recommend("Stressed", RecommendationMode.REPAIR, places)

        assertEquals("calm_park", result.first().placeId)
        assertTrue(result.first().reason.contains("liniștești"))
    }

    @Test
    fun repairForSadRecommendsCheerfulPlaces() {
        val places = mapOf(
            "quiet_library" to stats(valence = 0.3f, arousal = 0.1f, dominant = "Calm"),
            "lively_cafe" to stats(valence = 0.6f, arousal = 0.55f, dominant = "Happy")
        )

        val result = PlaceRecommender.recommend("Sad", RecommendationMode.REPAIR, places)

        assertEquals("lively_cafe", result.first().placeId)
        assertTrue(result.first().reason.contains("înveselești"))
    }

    @Test
    fun repairNeverRecommendsPlacesThatFeelWorseThanYou() {
        val places = mapOf(
            "gloomy_place" to stats(valence = -0.8f, arousal = 0.2f, dominant = "Sad"),
            "ok_place" to stats(valence = 0.1f, arousal = 0.4f)
        )

        val result = PlaceRecommender.recommend("Sad", RecommendationMode.REPAIR, places)

        assertEquals(listOf("ok_place"), result.map { it.placeId })
    }

    @Test
    fun repairForPositiveMoodsKeepsTheMood() {
        assertFalse(PlaceRecommender.isRepairNeeded("Happy"))
        assertEquals("Happy", PlaceRecommender.targetMood("Happy", RecommendationMode.REPAIR))
        assertEquals("Calm", PlaceRecommender.targetMood("Stressed", RecommendationMode.REPAIR))
        assertEquals("Happy", PlaceRecommender.targetMood("Sad", RecommendationMode.REPAIR))
    }

    // ---------- Încrederea contează ----------

    @Test
    fun aWellDocumentedPlaceBeatsAPerfectMatchWithOneMood() {
        val places = mapOf(
            // potrivire perfectă, dar o singură stare
            "lucky_guess" to stats(valence = 0.4f, arousal = 0.15f, count = 1),
            // potrivire foarte bună, cu 20 de stări care spun același lucru
            "known_calm" to stats(valence = 0.35f, arousal = 0.2f, count = 20)
        )

        val result = PlaceRecommender.recommend("Calm", RecommendationMode.CONGRUENT, places)

        assertEquals("known_calm", result.first().placeId)
    }

    @Test
    fun resultsAreSortedAndLimited() {
        val places = (1..6).associate { i ->
            "p$i" to stats(valence = 0.4f - i * 0.1f, arousal = 0.15f)
        }

        val result = PlaceRecommender.recommend("Calm", RecommendationMode.CONGRUENT, places, limit = 3)

        assertEquals(3, result.size)
        assertEquals(listOf("p1", "p2", "p3"), result.map { it.placeId })
        assertTrue(result.zipWithNext().all { (a, b) -> a.score >= b.score })
    }

    @Test
    fun placesWithTooFewMoodsAreSkipped() {
        val places = mapOf("new_place" to stats(valence = 0.4f, arousal = 0.15f, count = 2))

        assertTrue(PlaceRecommender.recommend("Calm", RecommendationMode.CONGRUENT, places, minMoods = 3).isEmpty())
    }

    @Test
    fun scoresStayBetweenZeroAndOne() {
        val places = mapOf(
            "a" to stats(valence = -1f, arousal = 1f),
            "b" to stats(valence = 1f, arousal = 0f)
        )
        PlaceRecommender.supportedMoods.forEach { mood ->
            RecommendationMode.entries.forEach { mode ->
                PlaceRecommender.recommend(mood, mode, places).forEach {
                    assertTrue(it.score in 0f..1f)
                }
            }
        }
    }
}
