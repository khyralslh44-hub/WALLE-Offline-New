package com.natureaidirector.app

import android.app.Activity
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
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

@OptIn(UnstableApi::class)
class MainActivity : ComponentActivity() {
    private val selected = mutableListOf<Uri>()
    private lateinit var status: TextView
    private lateinit var selectedText: TextView
    private lateinit var exportButton: Button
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFF101820.toInt())
        }
        fun label(value: String, size: Float, color: Int = 0xFFFFFFFF.toInt()): TextView =
            TextView(this).apply { text = value; textSize = size; setTextColor(color) }
        val title = label("NATURE AI DIRECTOR", 23f).apply { gravity = Gravity.CENTER }
        val subtitle = label("مونتاج فيديوهاتك من الهاتف • يعمل محليًا", 15f, 0xFFB8CAD8.toInt()).apply {
            gravity = Gravity.CENTER
        }
        val choose = Button(this).apply {
            text = "اختيار فيديوهات من الهاتف"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "video/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }
                picker.launch(intent)
            }
        }
        selectedText = label("لم يتم اختيار فيديوهات بعد", 14f, 0xFFDCE7EF.toInt())
        val clear = Button(this).apply {
            text = "مسح القائمة"
            setOnClickListener { selected.clear(); refreshSelection() }
        }
        exportButton = Button(this).apply {
            text = "إنشاء الفيديو"
            isEnabled = false
            setOnClickListener { startExport() }
        }
        status = label("اختر مقطعًا واحدًا أو عدة مقاطع للبدء.", 14f, 0xFF80CBC4.toInt())
        val share = Button(this).apply {
            text = "مشاركة آخر فيديو تم إنشاؤه"
            setOnClickListener { shareOutput() }
        }
        listOf(title, subtitle, choose, selectedText, clear, exportButton, status, share).forEach { view ->
            root.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (view == title || view == subtitle) 12 else 18
            })
        }
        setContentView(root)
    }

    private fun addUri(uri: Uri) {
        if (!selected.contains(uri)) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            selected.add(uri)
        }
    }

    private fun refreshSelection() {
        val totalMs = selected.sumOf { durationMs(it) }
        val totalSec = totalMs / 1000
        selectedText.text = if (selected.isEmpty()) "لم يتم اختيار فيديوهات بعد" else
            "المقاطع المختارة: ${selected.size}\nالمدة الإجمالية: ${totalSec / 60} دقيقة و${totalSec % 60} ثانية\nسيتم الحفاظ على المدة الطبيعية للمقاطع."
        exportButton.isEnabled = selected.isNotEmpty()
    }

    private fun durationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) { 0L } finally { retriever.release() }
    }

    private fun startExport() {
        if (selected.isEmpty()) return
        exportButton.isEnabled = false
        status.text = "جارٍ تجهيز الفيديو..."
        val clips = selected.map { uri ->
            val item = MediaItem.Builder().setUri(uri).build()
            EditedMediaItem.Builder(item)
                .setEffects(Effects(emptyList(), listOf<Effect>(
                    Presentation.createForWidthAndHeight(
                        1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                )))
                .build()
        }
        val sequence = EditedMediaItemSequence.Builder(clips).build()
        val composition = Composition.Builder(sequence).build()
        val folder = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        if (!folder.exists()) folder.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val out = File(folder, "NatureAI_${stamp}.mp4")
        outputFile = out
        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                runOnUiThread {
                    status.text = "اكتمل إنشاء الفيديو بنجاح.\n${out.absolutePath}"
                    exportButton.isEnabled = true
                }
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                runOnUiThread {
                    status.text = "تعذر التصدير: ${exportException.message ?: "خطأ غير معروف"}"
                    exportButton.isEnabled = true
                }
            }
        }
        try {
            transformer = Transformer.Builder(this)
                .addListener(listener)
                .build()
            transformer?.start(composition, out.absolutePath)
            status.text = "بدأ التصدير محليًا. اترك التطبيق مفتوحًا حتى ينتهي."
        } catch (e: Exception) {
            status.text = "فشل بدء التصدير: ${e.message}"
            exportButton.isEnabled = true
        }
    }

    private fun shareOutput() {
        val file = outputFile
        if (file == null || !file.exists()) {
            status.text = "أنشئ الفيديو أولًا."
            return
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(
            this, "${packageName}.provider", file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "مشاركة الفيديو"))
    }
}
