package com.gefuhlskarte.citymood.aggregation

import kotlin.math.sqrt

/** Cele două strategii de recomandare din studiu. */
enum class RecommendationMode(val label: String, val emoji: String) {
    /** Locuri care se potrivesc cu starea ta actuală. */
    CONGRUENT("Aceeași stare", "🎯"),

    /** Locuri care te pot ajuta să te simți mai bine. */
    REPAIR("Îmbunătățește-mi starea", "🌱")
}

/** Un loc recomandat, cu scorul și explicația afișată utilizatorului. */
data class Recommendation(
    val placeId: String,
    val score: Float,     // 0..1, mai mare = mai potrivit
    val reason: String
)

/**
 * Recomandă locuri pe baza profilului emoțional al fiecăruia (valență și activare medii)
 * și a încrederii în acel profil.
 *
 * Fiecare stare a aplicației are o poziție în spațiul valență (-1..+1) × activare (0..1).
 *  - Mood-Congruent: căutăm locuri apropiate de starea ta.
 *  - Mood-Repair: pentru stările negative căutăm locuri dintr-o zonă „reparatoare”:
 *      Stressed (neplăcut, agitat)  → locuri calme și plăcute;
 *      Sad (neplăcut, lipsit de energie) → locuri vesele, cu ceva mai multă energie.
 *    Pentru stările pozitive, Mood-Repair înseamnă menținerea stării (la fel ca Mood-Congruent).
 *
 * Scor = încredere × similaritate, unde similaritatea scade cu distanța față de țintă.
 */
object PlaceRecommender {

    /** Poziția fiecărei stări din aplicație: (valență, activare). */
    private val moodPoints: Map<String, Pair<Float, Float>> = mapOf(
        "Great" to (0.8f to 0.75f),
        "Happy" to (0.6f to 0.5f),
        "Calm" to (0.4f to 0.15f),
        "Stressed" to (-0.6f to 0.8f),
        "Sad" to (-0.6f to 0.2f)
    )

    /** Ce stare „repară” fiecare stare negativă. */
    private val repairTargets: Map<String, String> = mapOf(
        "Stressed" to "Calm",
        "Sad" to "Happy"
    )

    // Distanța maximă posibilă în spațiul (valență -1..1) × (activare 0..1)
    private val MAX_DISTANCE = sqrt(2f * 2f + 1f * 1f)

    val supportedMoods: List<String> get() = moodPoints.keys.toList()

    fun moodPoint(mood: String): Pair<Float, Float> =
        moodPoints[mood] ?: error("Unknown mood: $mood")

    /** Starea țintă: aceeași pentru Mood-Congruent, cea „reparatoare” pentru Mood-Repair. */
    fun targetMood(userMood: String, mode: RecommendationMode): String = when (mode) {
        RecommendationMode.CONGRUENT -> userMood
        RecommendationMode.REPAIR -> repairTargets[userMood] ?: userMood
    }

    fun isRepairNeeded(userMood: String): Boolean = userMood in repairTargets

    /**
     * @param places locurile care au stări înregistrate, cu statisticile lor (id → statistici)
     * @param minMoods câte stări trebuie să aibă un loc ca să poată fi recomandat
     */
    fun recommend(
        userMood: String,
        mode: RecommendationMode,
        places: Map<String, PlaceMoodStats>,
        limit: Int = 3,
        minMoods: Int = 1
    ): List<Recommendation> {
        val target = targetMood(userMood, mode)
        val (targetValence, targetArousal) = moodPoint(target)
        val (userValence, _) = moodPoint(userMood)
        val repairing = mode == RecommendationMode.REPAIR && isRepairNeeded(userMood)

        return places
            .filter { (_, stats) -> stats.count >= minMoods }
            // Mood-Repair are sens doar spre locuri mai plăcute decât starea ta.
            .filter { (_, stats) -> !repairing || stats.averageValence > userValence }
            .map { (id, stats) ->
                val dv = stats.averageValence - targetValence
                val da = stats.averageArousal - targetArousal
                val similarity = (1f - sqrt(dv * dv + da * da) / MAX_DISTANCE).coerceIn(0f, 1f)
                val score = stats.reliability * similarity

                Recommendation(
                    placeId = id,
                    score = score,
                    reason = reasonFor(stats, target, repairing)
                )
            }
            .sortedByDescending { it.score }
            .take(limit)
    }

    private fun reasonFor(stats: PlaceMoodStats, target: String, repairing: Boolean): String {
        val profile = "${stats.dominantEmoji} ${stats.dominantMood} · ${stats.count} " +
                (if (stats.count == 1) "stare" else "stări") +
                " · încredere ${stats.reliabilityLevel.label.lowercase()}"
        val repairPhrase = repairPhrases[target]
        return if (repairing && repairPhrase != null) "$repairPhrase · $profile" else profile
    }

    private val repairPhrases = mapOf(
        "Calm" to "Te poate ajuta să te liniștești",
        "Happy" to "Te poate ajuta să te înveselești"
    )
}
