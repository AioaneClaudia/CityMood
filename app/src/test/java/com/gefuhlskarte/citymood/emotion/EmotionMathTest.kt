package com.gefuhlskarte.citymood.emotion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmotionMathTest {

    private fun oneHot(emotion: BasicEmotion): List<Float> =
        List(BasicEmotion.COUNT) { if (it == emotion.ordinal) 1f else 0f }

    private fun uniform(): List<Float> = List(BasicEmotion.COUNT) { 1f / BasicEmotion.COUNT }

    // ---------- Etichete ----------

    @Test
    fun labelsFollowTheModelOutputOrder() {
        // Ordinea ieșirilor mini-Xception antrenat pe FER-2013
        assertEquals(
            listOf("angry", "disgust", "fear", "happy", "sad", "surprise", "neutral"),
            BasicEmotion.entries.map { it.key }
        )
    }

    @Test
    fun emotionIsFoundByItsKey() {
        BasicEmotion.entries.forEach { assertEquals(it, BasicEmotion.fromKey(it.key)) }
        assertNull(BasicEmotion.fromKey("contempt"))
        assertNull(BasicEmotion.fromKey(null))
    }

    // ---------- Valență și activare ----------

    @Test
    fun happyIsPleasantAndSadIsUnpleasant() {
        val (happyValence, _) = EmotionMath.valenceArousal(oneHot(BasicEmotion.HAPPY))
        val (sadValence, sadArousal) = EmotionMath.valenceArousal(oneHot(BasicEmotion.SAD))
        val (_, fearArousal) = EmotionMath.valenceArousal(oneHot(BasicEmotion.FEAR))

        assertTrue(happyValence > 0.5f)
        assertTrue(sadValence < -0.5f)
        assertTrue("frica e mai activă decât tristețea", fearArousal > sadArousal)
    }

    @Test
    fun valenceArousalIsTheProbabilityWeightedAverage() {
        val mix = MutableList(BasicEmotion.COUNT) { 0f }
        mix[BasicEmotion.HAPPY.ordinal] = 0.5f
        mix[BasicEmotion.NEUTRAL.ordinal] = 0.5f

        val (valence, arousal) = EmotionMath.valenceArousal(mix)
        val (hv, ha) = EmotionMath.valenceArousal(oneHot(BasicEmotion.HAPPY))
        val (nv, na) = EmotionMath.valenceArousal(oneHot(BasicEmotion.NEUTRAL))

        assertEquals((hv + nv) / 2, valence, 0.0001f)
        assertEquals((ha + na) / 2, arousal, 0.0001f)
    }

    @Test
    fun valenceAndArousalStayInTheAppRanges() {
        BasicEmotion.entries.forEach { emotion ->
            val (v, a) = EmotionMath.valenceArousal(oneHot(emotion))
            assertTrue(v in -1f..1f)
            assertTrue(a in 0f..1f)
        }
    }

    // ---------- Fiabilitate ----------

    @Test
    fun reliabilityIsOneWhenCertainAndZeroWhenUniform() {
        assertEquals(1f, EmotionMath.reliability(oneHot(BasicEmotion.HAPPY)), 0.0001f)
        assertEquals(0f, EmotionMath.reliability(uniform()), 0.0001f)
    }

    @Test
    fun reliabilityDropsWhenTheModelHesitates() {
        val confident = MutableList(BasicEmotion.COUNT) { 0.01f }.apply { this[3] = 0.94f }
        val hesitant = MutableList(BasicEmotion.COUNT) { 0.05f }.apply { this[3] = 0.40f; this[6] = 0.35f }

        assertTrue(EmotionMath.reliability(confident) > EmotionMath.reliability(hesitant))
    }

    // ---------- Starea propusă în aplicație ----------

    @Test
    fun pureEmotionsMapToTheExpectedAppMoods() {
        val expected = mapOf(
            BasicEmotion.HAPPY to "Great",
            BasicEmotion.NEUTRAL to "Calm",
            BasicEmotion.SAD to "Sad",
            BasicEmotion.ANGRY to "Stressed",
            BasicEmotion.FEAR to "Stressed",
            BasicEmotion.SURPRISE to "Happy"
        )
        expected.forEach { (emotion, mood) ->
            val (v, a) = EmotionMath.valenceArousal(oneHot(emotion))
            assertEquals(emotion.key, mood, EmotionMath.appMood(v, a).first)
        }
    }

    @Test
    fun appMoodsUseTheSameEmojisAsTheHomeScreen() {
        val emojis = mapOf("Great" to "🤩", "Happy" to "😊", "Calm" to "😌", "Stressed" to "😰", "Sad" to "😔")
        listOf(0.9f to 0.9f, 0.3f to 0.3f, 0f to 0.3f, -0.6f to 0.8f, -0.6f to 0.2f).forEach { (v, a) ->
            val (mood, emoji) = EmotionMath.appMood(v, a)
            assertEquals(emojis[mood], emoji)
        }
    }

    // ---------- Normalizare ----------

    @Test
    fun normalizeMakesProbabilitiesSumToOne() {
        val p = EmotionMath.normalize(floatArrayOf(2f, 0f, 0f, 6f, 0f, 0f, 2f))
        assertEquals(1f, p.sum(), 0.0001f)
        assertEquals(0.6f, p[3], 0.0001f)
    }

    @Test
    fun normalizeHandlesNegativeAndAllZeroValues() {
        val clipped = EmotionMath.normalize(floatArrayOf(-1f, 0f, 0f, 1f, 0f, 0f, 0f))
        assertEquals(1f, clipped[3], 0.0001f)

        val zeros = EmotionMath.normalize(FloatArray(7))
        zeros.forEach { assertEquals(1f / 7f, it, 0.0001f) }
    }

    // ---------- Netezire în timp (EMA) ----------

    private fun probs(emotion: BasicEmotion, p: Float = 0.94f): FloatArray =
        FloatArray(BasicEmotion.COUNT) { if (it == emotion.ordinal) p else (1f - p) / 6f }

    @Test
    fun smootherNeedsAFewFramesBeforeTheFirstReading() {
        val smoother = EmotionSmoother(warmUpFrames = 3)
        assertNull(smoother.add(probs(BasicEmotion.HAPPY), 0))
        assertNull(smoother.add(probs(BasicEmotion.HAPPY), 200))
        assertNotNull(smoother.add(probs(BasicEmotion.HAPPY), 400))
    }

    @Test
    fun smootherAppliesTheExponentialMovingAverage() {
        val smoother = EmotionSmoother(alpha = 0.4f, warmUpFrames = 1)
        val first = FloatArray(7).apply { this[BasicEmotion.HAPPY.ordinal] = 1f }
        val second = FloatArray(7).apply { this[BasicEmotion.SAD.ordinal] = 1f }

        smoother.add(first, 0)
        val reading = smoother.add(second, 200)!!

        // s = 0.4 * second + 0.6 * first
        assertEquals(0.6f, reading.probabilityOf(BasicEmotion.HAPPY), 0.0001f)
        assertEquals(0.4f, reading.probabilityOf(BasicEmotion.SAD), 0.0001f)
        assertEquals(BasicEmotion.HAPPY, reading.dominant)
        assertEquals(2, reading.framesUsed)
    }

    @Test
    fun aSingleNoisyFrameDoesNotFlipTheEmotion() {
        val smoother = EmotionSmoother(warmUpFrames = 1)
        var t = 0L
        repeat(5) { smoother.add(probs(BasicEmotion.HAPPY), t); t += 200 }

        val afterNoise = smoother.add(probs(BasicEmotion.ANGRY), t)!!
        assertEquals(BasicEmotion.HAPPY, afterNoise.dominant)
    }

    @Test
    fun aLastingChangeIsFollowedWithinAboutOneSecond() {
        val smoother = EmotionSmoother(warmUpFrames = 1)
        var t = 0L
        repeat(10) { smoother.add(probs(BasicEmotion.HAPPY), t); t += 200 }

        var reading: EmotionReading? = null
        repeat(5) { reading = smoother.add(probs(BasicEmotion.SAD), t); t += 200 } // ~1 secundă
        assertEquals(BasicEmotion.SAD, reading!!.dominant)
    }

    @Test
    fun smootherResetsAfterAPauseWithoutFaces() {
        val smoother = EmotionSmoother(resetAfterMs = 1_500, warmUpFrames = 3)
        smoother.add(probs(BasicEmotion.HAPPY), 0)
        smoother.add(probs(BasicEmotion.HAPPY), 200)
        smoother.add(probs(BasicEmotion.HAPPY), 400)

        // 2 secunde fără față: media veche nu mai contează, încălzirea începe din nou
        smoother.noFace(2_500)
        assertNull(smoother.add(probs(BasicEmotion.SAD), 2_600))
    }

    @Test
    fun readingContainsConsistentDerivedValues() {
        val smoother = EmotionSmoother(warmUpFrames = 1)
        val reading = smoother.add(probs(BasicEmotion.HAPPY), 1234)!!

        assertEquals(1f, reading.probabilities.sum(), 0.0001f)
        assertEquals(reading.probabilityOf(BasicEmotion.HAPPY), reading.confidence, 0.0001f)
        assertEquals(EmotionMath.reliability(reading.probabilities), reading.reliability, 0.0001f)
        assertEquals("Great", reading.appMood)
        assertEquals(1234L, reading.timestamp)
    }

    @Test(expected = IllegalArgumentException::class)
    fun smootherRejectsWrongNumberOfProbabilities() {
        EmotionSmoother().add(FloatArray(8), 0)
    }
}
