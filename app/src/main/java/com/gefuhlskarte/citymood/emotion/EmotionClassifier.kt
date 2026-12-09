package com.gefuhlskarte.citymood.emotion

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Un model de recunoaștere a expresiilor faciale.
 * Interfața permite înlocuirea ușoară a modelului (de ex. HSEmotion în versiunea finală).
 */
interface EmotionClassifier : AutoCloseable {
    /** Latura imaginii de intrare (pătrată, tonuri de gri). */
    val inputSize: Int

    /** @param input inputSize×inputSize valori în [-1, 1]; @return 7 probabilități (ordinea BasicEmotion) */
    fun classify(input: FloatArray): FloatArray
}

/**
 * mini-Xception (Arriaga et al., 2017) antrenat pe FER-2013:
 * intrare 64×64×1 în tonuri de gri, ieșire softmax pe 7 emoții, ~58k parametri, ~66% acuratețe.
 * Modelul original (Keras, licență MIT) a fost convertit în format TFLite / LiteRT.
 * Rulează local, pe procesorul telefonului; nicio imagine nu părăsește dispozitivul.
 */
class MiniXceptionClassifier(context: Context) : EmotionClassifier {

    override val inputSize = FacePreprocessor.INPUT_SIZE

    private val interpreter: Interpreter

    private val inputBuffer: ByteBuffer = ByteBuffer
        .allocateDirect(inputSize * inputSize * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder())

    private val output = Array(1) { FloatArray(BasicEmotion.COUNT) }

    init {
        val modelBytes = context.assets.open(MODEL_PATH).use { it.readBytes() }
        val modelBuffer = ByteBuffer.allocateDirect(modelBytes.size)
            .order(ByteOrder.nativeOrder())
            .put(modelBytes)
            .apply { rewind() }

        interpreter = Interpreter(modelBuffer, Interpreter.Options().setNumThreads(2))
    }

    override fun classify(input: FloatArray): FloatArray {
        require(input.size == inputSize * inputSize) {
            "Expected ${inputSize * inputSize} values, got ${input.size}"
        }
        inputBuffer.rewind()
        input.forEach { inputBuffer.putFloat(it) }
        inputBuffer.rewind()

        interpreter.run(inputBuffer, output)
        return output[0].copyOf()
    }

    override fun close() {
        interpreter.close()
    }

    companion object {
        const val MODEL_PATH = "models/mini_xception_fer2013.tflite"
        const val MODEL_NAME = "mini-Xception (FER-2013)"
    }
}
