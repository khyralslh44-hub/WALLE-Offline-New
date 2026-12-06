package com.natureaidirector.app

import android.content.Context
import android.graphics.Bitmap
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONObject
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Native inference for the original 10-8-3 MiniDirector and MobileNetV3-Small ONNX. */
class MiniDirectorModel(context: Context) {
    private val w1: Array<DoubleArray>
    private val b1: DoubleArray
    private val w2: Array<DoubleArray>
    private val b2: DoubleArray

    init {
        val json = context.assets.open("taste_example.json").bufferedReader().use { it.readText() }
        val root = JSONObject(json)
        w1 = root.getJSONArray("W1").toDoubleMatrix()
        b1 = root.getJSONArray("b1").toDoubleVector()
        w2 = root.getJSONArray("W2").toDoubleMatrix()
        b2 = root.getJSONArray("b2").toDoubleVector()
        require(w1.size == 10 && w1.all { it.size == 8 } && w2.size == 8 && w2.all { it.size == 3 }) {
            "MiniDirector weights must be 10x8x3"
        }
    }

    data class Decision(val keep: Float, val zoom: Float, val speed: Float)

    fun predict(input: FloatArray): Decision {
        require(input.size == 10) { "MiniDirector requires 10 input features" }
        val hidden = DoubleArray(8)
        for (j in 0 until 8) {
            var z = b1[j]
            for (i in 0 until 10) z += input[i].toDouble() * w1[i][j]
            hidden[j] = kotlin.math.tanh(z)
        }
        val out = DoubleArray(3)
        for (k in 0 until 3) {
            var z = b2[k]
            for (j in 0 until 8) z += hidden[j] * w2[j][k]
            out[k] = 1.0 / (1.0 + exp(-z.coerceIn(-30.0, 30.0)))
        }
        return Decision(out[0].toFloat(), out[1].toFloat(), out[2].toFloat())
    }

    private fun org.json.JSONArray.toDoubleVector(): DoubleArray =
        DoubleArray(length()) { getDouble(it) }

    private fun org.json.JSONArray.toDoubleMatrix(): Array<DoubleArray> =
        Array(length()) { getJSONArray(it).toDoubleVector() }
}

class MobileNetSceneModel(context: Context) : AutoCloseable {
    data class Prediction(val label: String, val scene: String, val confidence: Float)

    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val labels: List<String>

    init {
        val modelBytes = context.assets.open("mobilenet_v3_small.onnx").use { it.readBytes() }
        val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
        session = env.createSession(modelBytes, options)
        labels = context.assets.open("imagenet_labels.txt").bufferedReader().useLines { it.toList() }
        require(labels.size >= 1000) { "ImageNet labels are missing or incomplete" }
    }

    fun predict(bitmap: Bitmap): Prediction {
        val scaled = Bitmap.createScaledBitmap(bitmap, 224, 224, true)
        val pixels = IntArray(224 * 224)
        scaled.getPixels(pixels, 0, 224, 0, 0, 224, 224)
        if (scaled !== bitmap) scaled.recycle()
        val tensorData = FloatArray(3 * 224 * 224)
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = ((c shr 16) and 255) / 255f
            val g = ((c shr 8) and 255) / 255f
            val b = (c and 255) / 255f
            tensorData[i] = (r - mean[0]) / std[0]
            tensorData[224 * 224 + i] = (g - mean[1]) / std[1]
            tensorData[2 * 224 * 224 + i] = (b - mean[2]) / std[2]
        }
        val inputName = session.inputNames.iterator().next()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(tensorData), longArrayOf(1, 3, 224, 224)).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val logits = (result[0].value as Array<*>)[0] as FloatArray
                var maxIndex = 0
                var maxLogit = Float.NEGATIVE_INFINITY
                for (i in logits.indices) if (logits[i] > maxLogit) { maxLogit = logits[i]; maxIndex = i }
                var sum = 0.0
                val exps = DoubleArray(logits.size) { i -> exp((logits[i] - maxLogit).toDouble()).also { sum += it } }
                val confidence = (exps[maxIndex] / max(1e-12, sum)).toFloat()
                val label = labels.getOrElse(maxIndex) { "class_$maxIndex" }
                return Prediction(label, sceneFor(label), confidence)
            }
        }
    }

    private fun sceneFor(label: String): String {
        val s = label.lowercase()
        val groups = linkedMapOf(
            "water" to listOf("ocean", "sea", "lake", "waterfall", "rapids", "geyser", "seashore", "lakeside", "coral reef", "swimming pool"),
            "snow" to listOf("alp", "mountain", "snow", "iceberg", "ski", "glacier", "valley"),
            "forest" to listOf("forest", "wood", "tree", "rainforest", "park", "grove"),
            "weather" to listOf("rain", "storm", "thunder", "cloud", "volcano", "geyser"),
            "city" to listOf("streetcar", "street", "building", "skyscraper", "traffic", "bridge", "castle", "church", "store", "shop"),
            "animal" to listOf("dog", "cat", "bird", "horse", "deer", "fox", "bear", "wolf", "elephant", "butterfly", "fish", "snake"),
            "person" to listOf("person", "bride", "groom", "athlete", "scuba diver", "swimmer", "skier", "man", "woman")
        )
        return groups.entries.firstOrNull { (_, words) -> words.any { s.contains(it) } }?.key ?: "general"
    }

    override fun close() { session.close() }
}
