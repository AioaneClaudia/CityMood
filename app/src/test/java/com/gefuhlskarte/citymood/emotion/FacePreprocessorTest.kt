package com.gefuhlskarte.citymood.emotion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class FacePreprocessorTest {

    private fun gray(level: Int): Int = (0xFF shl 24) or (level shl 16) or (level shl 8) or level

    private fun image(width: Int, height: Int, pixel: (x: Int, y: Int) -> Int) =
        IntArray(width * height) { i -> pixel(i % width, i / width) }

    // ---------- Conversie în tonuri de gri ----------

    @Test
    fun lumaUsesStandardWeights() {
        assertEquals(255f, FacePreprocessor.luma(gray(255)), 0.01f)
        assertEquals(0f, FacePreprocessor.luma(gray(0)), 0.01f)
        assertEquals(0.299f * 255, FacePreprocessor.luma(0xFFFF0000.toInt()), 0.01f)
        assertEquals(0.587f * 255, FacePreprocessor.luma(0xFF00FF00.toInt()), 0.01f)
        assertEquals(0.114f * 255, FacePreprocessor.luma(0xFF0000FF.toInt()), 0.01f)
    }

    // ---------- Dimensiune și normalizare ----------

    @Test
    fun outputIs64By64() {
        val pixels = image(200, 200) { _, _ -> gray(100) }
        val out = FacePreprocessor.alignAndCrop(pixels, 200, 200, FaceBox(50f, 50f, 150f, 150f))
        assertEquals(64 * 64, out.size)
    }

    @Test
    fun valuesAreNormalizedLikeDuringTraining() {
        // (pixel / 255 - 0.5) * 2: alb → 1, negru → -1
        val white = FacePreprocessor.alignAndCrop(image(100, 100) { _, _ -> gray(255) }, 100, 100, FaceBox(20f, 20f, 80f, 80f))
        val black = FacePreprocessor.alignAndCrop(image(100, 100) { _, _ -> gray(0) }, 100, 100, FaceBox(20f, 20f, 80f, 80f))
        val mid = FacePreprocessor.alignAndCrop(image(100, 100) { _, _ -> gray(128) }, 100, 100, FaceBox(20f, 20f, 80f, 80f))

        white.forEach { assertEquals(1f, it, 0.001f) }
        black.forEach { assertEquals(-1f, it, 0.001f) }
        mid.forEach { assertEquals((128f / 255f - 0.5f) * 2f, it, 0.001f) }
    }

    @Test
    fun cropOnlyLooksAtTheFaceAndItsMargin() {
        // Fața (pătratul 40..60) e albă, restul imaginii e negru.
        // Cu o margine de 10%, centrul decupajului trebuie să fie alb, iar colțurile negre.
        val pixels = image(100, 100) { x, y -> if (x in 40..59 && y in 40..59) gray(255) else gray(0) }
        val out = FacePreprocessor.alignAndCrop(pixels, 100, 100, FaceBox(40f, 40f, 60f, 60f))

        assertEquals(1f, out[32 * 64 + 32], 0.01f)   // centru
        assertEquals(-1f, out[0], 0.01f)             // colț stânga-sus (marginea de 10%)
        assertEquals(-1f, out[64 * 64 - 1], 0.01f)   // colț dreapta-jos
    }

    @Test
    fun pixelsOutsideTheImageRepeatTheEdge() {
        // Fața atinge marginea imaginii; nu trebuie să apară erori sau valori „negre” artificiale.
        val pixels = image(50, 50) { _, _ -> gray(200) }
        val out = FacePreprocessor.alignAndCrop(pixels, 50, 50, FaceBox(0f, 0f, 50f, 50f))
        out.forEach { assertEquals((200f / 255f - 0.5f) * 2f, it, 0.001f) }
    }

    // ---------- Alinierea după linia ochilor ----------

    @Test
    fun eyeLineAngleIsZeroForLevelEyes() {
        assertEquals(0f, FacePreprocessor.eyeLineAngle(ImagePoint(10f, 50f), ImagePoint(90f, 50f)), 0.0001f)
    }

    @Test
    fun eyeLineAngleDoesNotDependOnWhichEyeIsWhich() {
        val a = ImagePoint(10f, 10f)
        val b = ImagePoint(60f, 60f)
        assertEquals((PI / 4).toFloat(), FacePreprocessor.eyeLineAngle(a, b), 0.0001f)
        assertEquals((PI / 4).toFloat(), FacePreprocessor.eyeLineAngle(b, a), 0.0001f)
    }

    @Test
    fun missingEyesMeanNoRotation() {
        assertEquals(0f, FacePreprocessor.eyeLineAngle(null, ImagePoint(1f, 1f)), 0.0001f)
        assertEquals(0f, FacePreprocessor.eyeLineAngle(null, null), 0.0001f)
    }

    @Test
    fun tiltedFaceIsStraightenedAlongTheEyeLine() {
        // Imagine cu luminozitate crescătoare de la stânga la dreapta.
        val pixels = image(200, 200) { x, _ -> gray((x * 255 / 199)) }
        val box = FaceBox(60f, 60f, 140f, 140f)

        // Fără rotație: luminozitatea crește pe orizontală în fața decupată.
        val level = FacePreprocessor.alignAndCrop(pixels, 200, 200, box)
        assertTrue(level[32 * 64 + 60] > level[32 * 64 + 4])
        assertEquals(level[4 * 64 + 32], level[60 * 64 + 32], 0.01f)

        // Ochi pe verticală (cap înclinat la 90°): după îndreptare, gradientul trece pe verticală.
        val rotated = FacePreprocessor.alignAndCrop(
            pixels, 200, 200, box,
            eyeA = ImagePoint(100f, 70f), eyeB = ImagePoint(100f, 130f)
        )
        assertEquals(rotated[32 * 64 + 4], rotated[32 * 64 + 60], 0.02f)
        assertTrue(rotated[4 * 64 + 32] > rotated[60 * 64 + 32])
    }

    // ---------- Filtre de calitate ----------

    @Test
    fun goodFacePassesTheQualityFilters() {
        assertNull(FacePreprocessor.qualityIssue(FaceBox(0f, 0f, 120f, 140f), yawDegrees = 5f, pitchDegrees = -3f))
    }

    @Test
    fun tooSmallOrTurnedFacesAreRejected() {
        assertNotNull(FacePreprocessor.qualityIssue(FaceBox(0f, 0f, 30f, 30f), 0f, 0f))
        assertNotNull(FacePreprocessor.qualityIssue(FaceBox(0f, 0f, 120f, 120f), yawDegrees = 45f, pitchDegrees = 0f))
        assertNotNull(FacePreprocessor.qualityIssue(FaceBox(0f, 0f, 120f, 120f), yawDegrees = 0f, pitchDegrees = -40f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun wrongPixelCountIsRejected() {
        FacePreprocessor.alignAndCrop(IntArray(10), 5, 5, FaceBox(0f, 0f, 5f, 5f))
    }
}
