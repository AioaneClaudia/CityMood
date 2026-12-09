package com.gefuhlskarte.citymood.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.gefuhlskarte.citymood.emotion.EmotionClassifier
import com.gefuhlskarte.citymood.emotion.EmotionReading
import com.gefuhlskarte.citymood.emotion.EmotionSmoother
import com.gefuhlskarte.citymood.emotion.FaceBox
import com.gefuhlskarte.citymood.emotion.FacePreprocessor
import com.gefuhlskarte.citymood.emotion.ImagePoint
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark

/** Ce afișează ecranul camerei după fiecare cadru analizat. */
data class FaceAnalysisUpdate(
    val reading: EmotionReading?,   // ultima citire netezită (null până la încălzire)
    val hint: String?,              // mesaj pentru utilizator (ex. „Move closer to the camera”)
    val framesPerSecond: Float,     // cadre analizate efectiv pe secundă
    val inferenceMs: Long           // timpul pentru preprocesare + model, pe ultimul cadru
)

/**
 * Pipeline-ul de recunoaștere a emoției, complet local, pe telefon:
 *   cameră (~5 cadre/s) → detectare față + puncte ale ochilor (ML Kit)
 *   → filtre de calitate → aliniere, decupare, 64×64 gri → mini-Xception (7 probabilități)
 *   → netezire EMA → fiabilitate, valență, activare.
 * Imaginile nu sunt salvate și nu sunt trimise nicăieri; se păstrează doar probabilitățile.
 *
 * Toată analiza rulează pe executorul camerei (nu pe firul principal);
 * rezultatele sunt trimise interfeței pe firul principal.
 */
class FaceAnalyzer(
    private val classifier: EmotionClassifier,
    private val onUpdate: (FaceAnalysisUpdate) -> Unit
) : ImageAnalysis.Analyzer, AutoCloseable {

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.15f)
            .build()
    )

    private val smoother = EmotionSmoother()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var lastFrameAt = 0L
    private var fps = 0f
    private var lastReading: EmotionReading? = null

    @Volatile
    private var closed = false

    override fun analyze(imageProxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()

        // Limităm analiza la ~5 cadre pe secundă; restul cadrelor sunt ignorate.
        if (closed || now - lastFrameAt < FRAME_INTERVAL_MS) {
            imageProxy.close()
            return
        }
        if (lastFrameAt > 0) {
            val instantFps = 1000f / (now - lastFrameAt)
            fps = if (fps == 0f) instantFps else 0.8f * fps + 0.2f * instantFps
        }
        lastFrameAt = now

        try {
            val upright = imageProxy.toUprightBitmap()
            val faces = Tasks.await(detector.process(InputImage.fromBitmap(upright, 0)))

            // Dacă sunt mai multe fețe, o analizăm pe cea mai mare (cea mai apropiată).
            val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            if (face == null) {
                smoother.noFace(System.currentTimeMillis())
                publish(hint = "Looking for a face…", inferenceMs = 0)
                return
            }

            val rect = face.boundingBox
            val box = FaceBox(
                rect.left.toFloat(), rect.top.toFloat(),
                rect.right.toFloat(), rect.bottom.toFloat()
            )

            FacePreprocessor.qualityIssue(box, face.headEulerAngleY, face.headEulerAngleX)?.let { issue ->
                smoother.noFace(System.currentTimeMillis())
                publish(hint = issue, inferenceMs = 0)
                return
            }

            val start = SystemClock.elapsedRealtime()

            val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
                ?.let { ImagePoint(it.x, it.y) }
            val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                ?.let { ImagePoint(it.x, it.y) }

            val width = upright.width
            val height = upright.height
            val pixels = IntArray(width * height)
            upright.getPixels(pixels, 0, width, 0, 0, width, height)

            val input = FacePreprocessor.alignAndCrop(
                pixels, width, height, box, leftEye, rightEye,
                outputSize = classifier.inputSize
            )
            val probabilities = classifier.classify(input)
            val inferenceMs = SystemClock.elapsedRealtime() - start

            val reading = smoother.add(probabilities, System.currentTimeMillis())
            if (reading != null) lastReading = reading

            publish(hint = if (reading == null) "Analysing…" else null, inferenceMs = inferenceMs)
        } catch (e: Exception) {
            if (!closed) Log.w(TAG, "Frame analysis failed", e)
        } finally {
            imageProxy.close()
        }
    }

    private fun publish(hint: String?, inferenceMs: Long) {
        val update = FaceAnalysisUpdate(
            reading = lastReading,
            hint = hint,
            framesPerSecond = fps,
            inferenceMs = inferenceMs
        )
        mainHandler.post { if (!closed) onUpdate(update) }
    }

    /** Imaginea camerei, rotită astfel încât fața să fie în picioare. */
    private fun ImageProxy.toUprightBitmap(): Bitmap {
        val bitmap = toBitmap()
        val rotation = imageInfo.rotationDegrees
        if (rotation == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /** Trebuie apelat pe același executor ca analyze(), ca modelul să nu fie închis în timpul rulării. */
    override fun close() {
        closed = true
        detector.close()
        classifier.close()
    }

    companion object {
        private const val TAG = "FaceAnalyzer"
        const val FRAME_INTERVAL_MS = 200L // ~5 cadre pe secundă
    }
}
