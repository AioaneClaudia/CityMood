package com.gefuhlskarte.citymood.emotion

import kotlin.math.ln

/**
 * Cele 7 emoții de bază din FER-2013, în ordinea ieșirilor modelului mini-Xception.
 * `key` este valoarea salvată în baza de date.
 */
enum class BasicEmotion(val key: String, val label: String, val emoji: String) {
    ANGRY("angry", "Angry", "😠"),
    DISGUST("disgust", "Disgust", "🤢"),
    FEAR("fear", "Fear", "😨"),
    HAPPY("happy", "Happy", "😄"),
    SAD("sad", "Sad", "😢"),
    SURPRISE("surprise", "Surprise", "😲"),
    NEUTRAL("neutral", "Neutral", "😐");

    companion object {
        val COUNT = entries.size
        fun fromKey(key: String?): BasicEmotion? = entries.firstOrNull { it.key == key }
    }
}

/** Rezultatul (netezit) al analizei feței la un moment dat. */
data class EmotionReading(
    val probabilities: List<Float>,  // 7 valori, în ordinea BasicEmotion, suma = 1
    val dominant: BasicEmotion,
    val confidence: Float,           // cea mai mare probabilitate
    val reliability: Float,          // 1 - entropia normalizată (0 = nesigur, 1 = sigur)
    val valence: Float,              // -1..+1, derivată din probabilități
    val arousal: Float,              // 0..1, derivată din probabilități
    val appMood: String,             // una dintre stările aplicației: Great/Happy/Calm/Stressed/Sad
    val appEmoji: String,
    val framesUsed: Int,             // câte cadre au intrat în medie
    val timestamp: Long
) {
    fun probabilityOf(emotion: BasicEmotion): Float = probabilities[emotion.ordinal]
}

object EmotionMath {

    /**
     * Poziția aproximativă a fiecărei emoții în modelul circumplex (Russell, 1980):
     * valență pe -1..+1, activare pe 0..1, aceleași scări ca slider-ele din aplicație.
     * Valența/activarea unei citiri = media ponderată cu probabilitățile.
     */
    private val circumplex: Map<BasicEmotion, Pair<Float, Float>> = mapOf(
        BasicEmotion.ANGRY to (-0.6f to 0.80f),
        BasicEmotion.DISGUST to (-0.7f to 0.50f),
        BasicEmotion.FEAR to (-0.7f to 0.85f),
        BasicEmotion.HAPPY to (0.8f to 0.60f),
        BasicEmotion.SAD to (-0.7f to 0.25f),
        BasicEmotion.SURPRISE to (0.2f to 0.85f),
        BasicEmotion.NEUTRAL to (0.0f to 0.30f)
    )

    fun valenceArousal(probabilities: List<Float>): Pair<Float, Float> {
        var valence = 0f
        var arousal = 0f
        BasicEmotion.entries.forEach { emotion ->
            val (v, a) = circumplex.getValue(emotion)
            valence += probabilities[emotion.ordinal] * v
            arousal += probabilities[emotion.ordinal] * a
        }
        return valence.coerceIn(-1f, 1f) to arousal.coerceIn(0f, 1f)
    }

    /** 1 - H(p)/ln(7): 1 când modelul e sigur pe o singură emoție, 0 când toate sunt egale. */
    fun reliability(probabilities: List<Float>): Float {
        val entropy = probabilities
            .filter { it > 0f }
            .sumOf { p -> -(p * ln(p.toDouble())) }
        return (1.0 - entropy / ln(probabilities.size.toDouble())).toFloat().coerceIn(0f, 1f)
    }

    /** Transformă valența și activarea în una dintre cele 5 stări folosite în aplicație. */
    fun appMood(valence: Float, arousal: Float): Pair<String, String> = when {
        valence >= 0.45f && arousal >= 0.5f -> "Great" to "🤩"
        valence >= 0.15f -> "Happy" to "😊"
        valence <= -0.2f && arousal >= 0.5f -> "Stressed" to "😰"
        valence <= -0.2f -> "Sad" to "😔"
        else -> "Calm" to "😌"
    }

    /** Aduce un vector de scoruri la suma 1 (protecție față de erori numerice). */
    fun normalize(values: FloatArray): List<Float> {
        val clipped = values.map { it.coerceAtLeast(0f) }
        val sum = clipped.sum()
        return if (sum <= 0f) List(values.size) { 1f / values.size } else clipped.map { it / sum }
    }
}

/**
 * Netezire temporală cu medie mobilă exponențială (EMA) peste probabilitățile cadrelor:
 *   s_t = alpha * p_t + (1 - alpha) * s_(t-1)
 * La ~5 cadre/s, alpha = 0.4 înseamnă că ultima secundă contează cel mai mult.
 * Dacă nu a fost văzută nicio față timp de [resetAfterMs], media se resetează.
 */
class EmotionSmoother(
    private val alpha: Float = 0.4f,
    private val resetAfterMs: Long = 1_500L,
    private val warmUpFrames: Int = 3
) {
    private var smoothed: FloatArray? = null
    private var frames = 0
    private var lastUpdate = 0L

    fun reset() {
        smoothed = null
        frames = 0
    }

    /** Adaugă un cadru nou. Întoarce null până când există destule cadre pentru o citire stabilă. */
    fun add(rawProbabilities: FloatArray, timestamp: Long): EmotionReading? {
        require(rawProbabilities.size == BasicEmotion.COUNT) {
            "Expected ${BasicEmotion.COUNT} probabilities, got ${rawProbabilities.size}"
        }
        if (smoothed != null && timestamp - lastUpdate > resetAfterMs) reset()

        val p = EmotionMath.normalize(rawProbabilities)
        val previous = smoothed
        smoothed = if (previous == null) {
            p.toFloatArray()
        } else {
            FloatArray(p.size) { i -> alpha * p[i] + (1 - alpha) * previous[i] }
        }
        frames++
        lastUpdate = timestamp

        return if (frames < warmUpFrames) null else currentReading()
    }

    /** Marchează un cadru fără față validă (pentru resetarea după o pauză). */
    fun noFace(timestamp: Long) {
        if (smoothed != null && timestamp - lastUpdate > resetAfterMs) reset()
    }

    private fun currentReading(): EmotionReading {
        val p = EmotionMath.normalize(smoothed!!)
        val dominantIndex = p.indices.maxBy { p[it] }
        val (valence, arousal) = EmotionMath.valenceArousal(p)
        val (mood, emoji) = EmotionMath.appMood(valence, arousal)

        return EmotionReading(
            probabilities = p,
            dominant = BasicEmotion.entries[dominantIndex],
            confidence = p[dominantIndex],
            reliability = EmotionMath.reliability(p),
            valence = valence,
            arousal = arousal,
            appMood = mood,
            appEmoji = emoji,
            framesUsed = frames,
            timestamp = lastUpdate
        )
    }
}
