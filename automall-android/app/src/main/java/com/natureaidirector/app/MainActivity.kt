package com.natureaidirector.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.Effect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(UnstableApi::class)
class MainActivity : ComponentActivity() {
    private data class Shot(
        val uri: Uri, val sourceOrder: Int, val startMs: Long, val endMs: Long,
        val score: Double, val sharpness: Double, val exposure: Double, val motion: Double,
        val motionCv: Double = 0.5, val brain: MiniDirectorModel.Decision? = null,
        val scene: String = "general", val sceneLabel: String = "", val sceneConfidence: Float = 0f,
        val faceCount: Int = 0
    ) { val durationMs: Long get() = endMs - startMs }

    private val selected = mutableListOf<Uri>()
    private lateinit var status: TextView
    private lateinit var selectedText: TextView
    private lateinit var exportButton: Button
    private lateinit var autoMallToggle: CheckBox
    private lateinit var presetSpinner: Spinner
    private lateinit var presetHint: TextView
    private var outputFile: File? = null
    private var transformer: Transformer? = null

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val clip = data?.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) addUri(clip.getItemAt(i).uri)
            } else data?.data?.let { addUri(it) }
            refreshSelection()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); buildScreen() }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFF101820.toInt())
        }
        fun label(value: String, size: Float, color: Int = 0xFFFFFFFF.toInt()) =
            TextView(this).apply { text = value; textSize = size; setTextColor(color) }

        val title = label("NATURE AI DIRECTOR", 23f).apply { gravity = Gravity.CENTER }
        val subtitle = label("محرّك Nature + AutoMall الذكي • معالجة محلية", 15f, 0xFFB8CAD8.toInt()).apply { gravity = Gravity.CENTER }
        val choose = Button(this).apply {
            text = "اختيار فيديوهات من الهاتف"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "video/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }
                picker.launch(intent)
            }
        }
        selectedText = label("لم يتم اختيار فيديوهات بعد", 14f, 0xFFDCE7EF.toInt())
        autoMallToggle = CheckBox(this).apply {
            text = "تفعيل AutoMall: تحليل المشاهد وانتقاء أفضل اللقطات"
            setTextColor(0xFFFFFFFF.toInt()); isChecked = true
        }
        presetSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                DirectorPresetCatalog.all.map { it.label })
            setSelection(0)
        }
        presetHint = label(DirectorPresetCatalog.at(0).description, 13f, 0xFFB8CAD8.toInt())
        presetSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                presetHint.text = DirectorPresetCatalog.at(position).description
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        val clear = Button(this).apply { text = "مسح القائمة"; setOnClickListener { selected.clear(); refreshSelection() } }
        exportButton = Button(this).apply {
            text = "إنشاء الفيديو"
            isEnabled = false
            setOnClickListener { startExport() }
        }
        status = label("AutoMall مفعّل افتراضيًا. ألغِ التحديد لاستخدام التجميع الطبيعي لكل المقاطع.", 14f, 0xFF80CBC4.toInt())
        val share = Button(this).apply { text = "مشاركة آخر فيديو تم إنشاؤه"; setOnClickListener { shareOutput() } }
        listOf(title, subtitle, choose, selectedText, autoMallToggle, presetSpinner, presetHint, clear, exportButton, status, share).forEach { view ->
            root.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (view == title || view == subtitle) 12 else 18
            })
        }
        setContentView(root)
    }

    private fun addUri(uri: Uri) {
        if (!selected.contains(uri)) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            selected.add(uri)
        }
    }

    private fun refreshSelection() {
        val totalMs = selected.sumOf { durationMs(it) }
        val sec = totalMs / 1000
        selectedText.text = if (selected.isEmpty()) "لم يتم اختيار فيديوهات بعد" else
            "المقاطع: ${selected.size}  •  المدة الأصلية: ${sec / 60} دقيقة و${sec % 60} ثانية"
        exportButton.isEnabled = selected.isNotEmpty()
    }

    private fun durationMs(uri: Uri): Long {
        val r = MediaMetadataRetriever()
        return try { r.setDataSource(this, uri); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L }
        catch (_: Exception) { 0L } finally { r.release() }
    }

    // Lightweight on-device shot analysis: scene-change score, edge sharpness,
    // exposure balance and frame-to-frame motion. Frames are reduced to 64x64.
    private fun analyze(uri: Uri, order: Int, sampleIntervalMs: Long): List<Shot> {
        val retriever = MediaMetadataRetriever()
        val duration = try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) { 0L }
        if (duration < 500L) { retriever.release(); return emptyList() }

        data class Sample(val t: Long, val pixels: IntArray, val brightness: Double, val sharp: Double, val motion: Double)
        val samples = ArrayList<Sample>()
        var previous: IntArray? = null
        var t = 0L
        while (t < duration) {
            val frame = try { retriever.getFrameAtTime(t * 1000L, MediaMetadataRetriever.OPTION_CLOSEST) } catch (_: Exception) { null }
            if (frame != null) {
                val small = Bitmap.createScaledBitmap(frame, 64, 64, true)
                if (small !== frame) frame.recycle()
                val px = IntArray(4096); small.getPixels(px, 0, 64, 0, 0, 64, 64); small.recycle()
                var lum = 0.0; var edge = 0.0; var diff = 0.0
                for (i in px.indices) {
                    val c = px[i]
                    val yv = (((c shr 16) and 255) * 0.299 + ((c shr 8) and 255) * 0.587 + (c and 255) * 0.114)
                    lum += yv
                    if (i % 64 != 0) {
                        val left = px[i - 1]
                        val ly = (((left shr 16) and 255) * 0.299 + ((left shr 8) and 255) * 0.587 + (left and 255) * 0.114)
                        edge += abs(yv - ly)
                    }
                    val prev = previous
                    if (prev != null) {
                        val q = prev[i]
                        val py = (((q shr 16) and 255) * 0.299 + ((q shr 8) and 255) * 0.587 + (q and 255) * 0.114)
                        diff += abs(yv - py)
                    }
                }
                samples.add(Sample(t, px, lum / 4096.0, edge / 4096.0, if (previous == null) 0.0 else diff / 4096.0))
                previous = px
            }
            t += sampleIntervalMs.coerceIn(250L, 1200L)
        }
        retriever.release()
        if (samples.isEmpty()) return listOf(Shot(uri, order, 0, duration, 0.5, 0.0, 128.0, 0.0))

        val cuts = mutableListOf(0L)
        for (i in 1 until samples.size) {
            val s = samples[i]
            if (s.motion > 22.0 && s.t - cuts.last() >= 1100L) cuts.add(s.t)
        }
        if (duration - cuts.last() < 700L && cuts.size > 1) cuts.removeAt(cuts.lastIndex)
        cuts.add(duration)

        val shots = ArrayList<Shot>()
        for (i in 0 until cuts.size - 1) {
            val a = cuts[i]; val b = cuts[i + 1]
            if (b - a < 700L) continue
            val rows = samples.filter { it.t >= a && it.t < b }
            if (rows.isEmpty()) continue
            val sharp = rows.map { it.sharp }.average()
            val exposure = rows.map { it.brightness }.average()
            val motion = rows.map { it.motion }.average()
            val motionVariance = rows.map { (it.motion - motion) * (it.motion - motion) }.average()
            val motionCv = kotlin.math.sqrt(motionVariance) / (motion + 1.0)
            val sharpScore = min(1.0, sharp / 55.0)
            val lightScore = max(0.0, 1.0 - abs(exposure - 128.0) / 128.0)
            val motionScore = max(0.0, 1.0 - abs(motion - 9.0) / 45.0)
            val score = 0.55 * sharpScore + 0.30 * lightScore + 0.15 * motionScore
            shots.add(Shot(uri, order, a, b, score, sharp, exposure, motion, motionCv))
        }
        return if (shots.isEmpty()) listOf(Shot(uri, order, 0, duration, 0.5, 0.0, 128.0, 0.0)) else shots
    }

    private fun startExport() {
        if (selected.isEmpty()) return
        exportButton.isEnabled = false
        val useAutoMall = autoMallToggle.isChecked
        val preset = DirectorPresetCatalog.at(presetSpinner.selectedItemPosition)
        status.text = if (useAutoMall) "AutoMall يحلل المشاهد والوضوح والإضاءة والحركة..." else "جارٍ تجهيز المقاطع كاملة..."
        Thread {
            try {
                var detectedBpmText = if (useAutoMall) "جارٍ تحليل الإيقاع..." else "تحليل BPM غير مفعّل في وضع التجميع الكامل"
                val chosen: List<Shot> = if (useAutoMall) {
                    val rawShots = selected.mapIndexed { index, uri -> analyze(uri, index, preset.sampleIntervalMs) }.flatten()
                    if (rawShots.isEmpty()) throw IllegalStateException("لم يتم العثور على مشاهد صالحة")
                    runOnUiThread { status.text = "يحلل الصوت محليًا لاستخراج BPM ونقاط الإيقاع..." }
                    val beatAnalyzer = AudioBeatAnalyzer(this)
                    val beatResults = selected.associateWith { uri -> beatAnalyzer.analyze(uri) }
                    fun snapToBeat(timeMs: Long, beats: List<Long>): Long {
                        val nearest = beats.minByOrNull { kotlin.math.abs(it - timeMs) } ?: return timeMs
                        return if (kotlin.math.abs(nearest - timeMs) <= 220L) nearest else timeMs
                    }
                    val analysisShots = rawShots.map { shot ->
                        val beats = beatResults[shot.uri]?.beatTimesMs ?: emptyList()
                        val start = if (shot.startMs > 0L) snapToBeat(shot.startMs, beats) else shot.startMs
                        val end = snapToBeat(shot.endMs, beats)
                        if (end - start >= 700L) shot.copy(startMs = start, endMs = end) else shot
                    }
                    val bpmValues = beatResults.values.mapNotNull { it.bpm }
                    detectedBpmText = if (bpmValues.isEmpty()) "لم يُكتشف إيقاع ثابت" else
                        "BPM: ${bpmValues.average().toInt()} (تحليل صوتي محلي)"
                    val brainModel = MiniDirectorModel(this)
                    val sceneModel = MobileNetSceneModel(this)
                    val faceModel = FaceFrameAnalyzer()
                    try {
                        val maxMotion = max(1.0, analysisShots.maxOf { it.motion })
                        // Run expensive ONNX + face inference only on the strongest visual candidates.
                        // This keeps the director selective without classifying every detected segment.
                        val shortlist = analysisShots.sortedByDescending { it.score }
                            .take(maxOf(preset.maxShots * 2, 20))
                        val enriched = shortlist.map { shot ->
                            // Analyze the representative frame first so the real face count
                            // is available to MiniDirector's feature vector.
                            val retriever = MediaMetadataRetriever()
                            var detectedFaces = 0
                            val semantic = try {
                                retriever.setDataSource(this, shot.uri)
                                val frame = retriever.getFrameAtTime(((shot.startMs + shot.endMs) / 2L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                                if (frame != null) {
                                    try {
                                        detectedFaces = faceModel.count(frame)
                                        sceneModel.predict(frame)
                                    } finally { frame.recycle() }
                                } else MobileNetSceneModel.Prediction("unknown", "general", 0f)
                            } catch (_: Exception) {
                                MobileNetSceneModel.Prediction("unknown", "general", 0f)
                            } finally { retriever.release() }

                            val motionRank = rawShots.count { it.motion <= shot.motion }.toFloat() / rawShots.size
                            val sharpRank = rawShots.count { it.sharpness <= shot.sharpness }.toFloat() / rawShots.size
                            val features = floatArrayOf(
                                motionRank,
                                sharpRank,
                                sharpRank,
                                (shot.motion / maxMotion).toFloat().coerceIn(0f, 1f),
                                0.5f,
                                (detectedFaces / 3f).coerceIn(0f, 1f),
                                0f,
                                (shot.motionCv / 2.0).toFloat().coerceIn(0f, 1f),
                                (shot.exposure / 255.0).toFloat().coerceIn(0f, 1f),
                                min(shot.durationMs / 2000.0, 1.0).toFloat()
                            )
                            val decision = brainModel.predict(features)
                            val semanticBoost = if (semantic.scene == "general") 0.0 else semantic.confidence.toDouble()
                            val faceBoost = if (detectedFaces > 0) min(1.0, detectedFaces / 3.0) else 0.0
                            val sceneFit = if (preset.preferredScenes.isNotEmpty() && semantic.scene in preset.preferredScenes) 1.0 else 0.0
                            val motionFit = max(0.0, 1.0 - abs(shot.motion - preset.motionTarget) / max(20.0, preset.motionTarget * 2.0))
                            val combined = preset.qualityWeight * shot.score +
                                preset.brainWeight * decision.keep +
                                preset.sceneWeight * max(semanticBoost, sceneFit * semantic.confidence.coerceAtLeast(0.25f).toDouble()) +
                                preset.faceWeight * faceBoost +
                                0.04 * motionFit
                            shot.copy(score = combined, brain = decision, scene = semantic.scene,
                                sceneLabel = semantic.label, sceneConfidence = semantic.confidence, faceCount = detectedFaces)
                        }
                        val ranked = enriched.sortedByDescending { it.score }.take(preset.maxShots).toSet()
                        enriched.filter { it in ranked }.sortedWith(compareBy<Shot> { it.sourceOrder }.thenBy { it.startMs })
                    } finally {
                        faceModel.close()
                        sceneModel.close()
                    }
                } else {
                    selected.mapIndexed { index, uri -> Shot(uri, index, 0L, durationMs(uri), 1.0, 0.0, 128.0, 0.0) }
                        .filter { it.durationMs >= 500L }
                }
                runOnUiThread { status.text = "القالب: ${preset.label}\nاكتمل تحليل AI والوجوه والموسيقى. ${detectedBpmText}. المختار: ${chosen.size}. جارٍ تجهيز التصدير..." }
                if (chosen.isEmpty()) throw IllegalStateException("لم يتم العثور على لقطات صالحة")
                val planText = chosen.mapIndexed { index, shot ->
                    val startSec = shot.startMs / 1000.0
                    val endSec = shot.endMs / 1000.0
                    val sceneName = shot.sceneLabel.ifBlank { shot.scene }
                    "${index + 1}. المصدر ${shot.sourceOrder + 1}  |  ${String.format(Locale.US, "%.1f", startSec)}–${String.format(Locale.US, "%.1f", endSec)} ث  |  ${sceneName}"
                }.joinToString("\n")
                val approved = AtomicBoolean(false)
                val previewLatch = CountDownLatch(1)
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("معاينة خطة المونتاج • ${preset.label}")
                        .setMessage(planText)
                        .setPositiveButton("اعتماد الخطة والتصدير") { _, _ ->
                            approved.set(true)
                            previewLatch.countDown()
                        }
                        .setNegativeButton("إلغاء") { _, _ -> previewLatch.countDown() }
                        .setOnCancelListener { previewLatch.countDown() }
                        .show()
                    status.text = "راجع ترتيب اللقطات ونقاط القص قبل التصدير."
                }
                previewLatch.await()
                if (!approved.get()) {
                    runOnUiThread {
                        status.text = "تم إلغاء التصدير. يمكنك تغيير القالب أو اختيار فيديوهات أخرى."
                        exportButton.isEnabled = true
                    }
                    return@Thread
                }
                val clips = chosen.map { shot ->
                    val clipping = MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(shot.startMs)
                        .setEndPositionMs(shot.endMs)
                        .build()
                    val item = MediaItem.Builder().setUri(shot.uri).setClippingConfiguration(clipping).build()
                    val videoEffects = mutableListOf<Effect>(
                        Presentation.createForWidthAndHeight(1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
                    )
                    val decision = shot.brain
                    if (decision != null && decision.zoom >= 0.55f) {
                        videoEffects.add(ScaleAndRotateTransformation.Builder().setScale(1.08f, 1.08f).build())
                    }
                    val speedPair = if (decision != null && decision.speed >= 0.60f) {
                        Effects.createExperimentalSpeedChangingEffect(object : SpeedProvider {
                            override fun getSpeed(presentationTimeUs: Long): Float = 1.5f
                            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                        })
                    } else null
                    if (speedPair != null) videoEffects.add(speedPair.second)
                    val audioProcessors = if (speedPair != null) listOf(speedPair.first) else emptyList()
                    EditedMediaItem.Builder(item).setEffects(Effects(audioProcessors, videoEffects)).build()
                }
                val sequence = EditedMediaItemSequence.Builder(clips).build()
                val composition = Composition.Builder(sequence).build()
                val folder = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
                if (!folder.exists()) folder.mkdirs()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val out = File(folder, "NatureAutoMall_${stamp}.mp4")
                outputFile = out
                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        runOnUiThread {
                            val length = chosen.sumOf { it.durationMs } / 1000
                            status.text = "اكتمل الفيديو: ${chosen.size} لقطة • ${length} ثانية.\nتم استخدام MiniDirector + MobileNet + كشف الوجوه.\n${detectedBpmText}\n${out.absolutePath}"
                            exportButton.isEnabled = true
                        }
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        runOnUiThread { status.text = "تعذر التصدير: ${exportException.message ?: "خطأ غير معروف"}"; exportButton.isEnabled = true }
                    }
                }
                runOnUiThread {
                    transformer = Transformer.Builder(this).addListener(listener).build()
                    try {
                        transformer?.start(composition, out.absolutePath)
                        status.text = "بدأ التصدير محليًا. اترك التطبيق مفتوحًا حتى ينتهي."
                    } catch (e: Exception) {
                        status.text = "فشل بدء التصدير: ${e.message}"; exportButton.isEnabled = true
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "تعذر التحليل: ${e.message}"; exportButton.isEnabled = true }
            }
        }.start()
    }

    private fun shareOutput() {
        val file = outputFile
        if (file == null || !file.exists()) { status.text = "أنشئ الفيديو أولًا."; return }
        val uri = androidx.core.content.FileProvider.getUriForFile(this, "${packageName}.provider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"; putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "مشاركة الفيديو"))
    }
}
