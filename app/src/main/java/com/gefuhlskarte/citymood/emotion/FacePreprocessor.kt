package com.gefuhlskarte.citymood.emotion

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/** Un punct în coordonatele imaginii (pixeli). */
data class ImagePoint(val x: Float, val y: Float)

/** Dreptunghiul feței, în pixeli. */
data class FaceBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f
}

/**
 * Preprocesarea feței înainte de mini-Xception (cod Kotlin simplu, fără Android, ca să poată fi testat):
 *  1. aliniere: rotim fața astfel încât linia ochilor să fie orizontală;
 *  2. decupare: un pătrat în jurul feței, cu o margine de 10%;
 *  3. conversie în tonuri de gri și redimensionare la 64×64 (interpolare biliniară);
 *  4. normalizare la intervalul [-1, 1], exact ca la antrenarea modelului.
 */
object FacePreprocessor {

    const val INPUT_SIZE = 64
    const val DEFAULT_MARGIN = 0.10f

    // Filtre de calitate: fețele prea mici sau prea întoarse dau predicții nesigure.
    const val MIN_FACE_PIXELS = 48f
    const val MAX_YAW_DEGREES = 30f
    const val MAX_PITCH_DEGREES = 25f

    /** Unghiul (în radiani) al liniei care unește ochii, față de orizontală. 0 dacă lipsesc ochii. */
    fun eyeLineAngle(eyeA: ImagePoint?, eyeB: ImagePoint?): Float {
        if (eyeA == null || eyeB == null) return 0f
        // Ordonăm ochii de la stânga la dreapta în imagine (independent de oglindire).
        val (left, right) = if (eyeA.x <= eyeB.x) eyeA to eyeB else eyeB to eyeA
        return atan2(right.y - left.y, right.x - left.x)
    }

    /**
     * Motivul pentru care o față nu e analizată, sau null dacă trece filtrele.
     * Unghiurile vin de la ML Kit (headEulerAngleY = stânga/dreapta, headEulerAngleX = sus/jos).
     */
    fun qualityIssue(box: FaceBox, yawDegrees: Float?, pitchDegrees: Float?): String? = when {
        box.width < MIN_FACE_PIXELS || box.height < MIN_FACE_PIXELS -> "Move closer to the camera"
        yawDegrees != null && kotlin.math.abs(yawDegrees) > MAX_YAW_DEGREES -> "Look straight at the camera"
        pitchDegrees != null && kotlin.math.abs(pitchDegrees) > MAX_PITCH_DEGREES -> "Keep your head level"
        else -> null
    }

    /**
     * @param pixels imaginea în format ARGB (ca Bitmap.getPixels), rând cu rând
     * @return 64×64 valori în [-1, 1], rând cu rând, gata pentru intrarea modelului
     */
    fun alignAndCrop(
        pixels: IntArray,
        width: Int,
        height: Int,
        box: FaceBox,
        eyeA: ImagePoint? = null,
        eyeB: ImagePoint? = null,
        outputSize: Int = INPUT_SIZE,
        margin: Float = DEFAULT_MARGIN
    ): FloatArray {
        require(pixels.size == width * height) { "pixels.size must be width * height" }

        val angle = eyeLineAngle(eyeA, eyeB)
        val cosA = cos(angle)
        val sinA = sin(angle)
        val side = max(box.width, box.height) * (1f + 2f * margin)
        val cx = box.centerX
        val cy = box.centerY

        val output = FloatArray(outputSize * outputSize)
        for (v in 0 until outputSize) {
            val dy = ((v + 0.5f) / outputSize - 0.5f) * side
            for (u in 0 until outputSize) {
                val dx = ((u + 0.5f) / outputSize - 0.5f) * side
                // Punctul din imaginea originală care ajunge în pixelul (u, v) al feței îndreptate
                val sx = cx + dx * cosA - dy * sinA
                val sy = cy + dx * sinA + dy * cosA
                val gray = sampleGray(pixels, width, height, sx - 0.5f, sy - 0.5f)
                output[v * outputSize + u] = (gray / 255f - 0.5f) * 2f
            }
        }
        return output
    }

    /** Luminozitatea (0..255) a unui pixel ARGB, cu ponderile standard ITU-R BT.601. */
    fun luma(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    /** Interpolare biliniară în tonuri de gri; în afara imaginii se folosește pixelul de margine. */
    private fun sampleGray(pixels: IntArray, width: Int, height: Int, x: Float, y: Float): Float {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0

        fun at(px: Int, py: Int): Float {
            val cxp = px.coerceIn(0, width - 1)
            val cyp = py.coerceIn(0, height - 1)
            return luma(pixels[cyp * width + cxp])
        }

        val top = at(x0, y0) * (1 - fx) + at(x0 + 1, y0) * fx
        val bottom = at(x0, y0 + 1) * (1 - fx) + at(x0 + 1, y0 + 1) * fx
        return top * (1 - fy) + bottom * fy
    }
}
