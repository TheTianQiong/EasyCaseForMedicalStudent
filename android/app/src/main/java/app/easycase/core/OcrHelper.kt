package app.easycase.core

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.TimeUnit

/** Offline Chinese OCR using ML Kit's bundled text-recognition-chinese model (no network needed). */
object OcrHelper {
    /** Blocking call — run on Dispatchers.IO. Accepts PNG/JPG/PDF picked by the user. */
    fun recognize(context: Context, uri: Uri): String {
        val doc = DocumentSupport.prepare(context, uri)
        return recognizeJpegPages(doc.jpegPages)
    }

    /** Recognizes a list of prepared page JPEGs sequentially and joins page results. */
    fun recognizeJpegPages(jpegs: List<ByteArray>): String {
        if (jpegs.isEmpty()) throw AiException("没有可识别的图片页面。")
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val pages = ArrayList<String>(jpegs.size)
        try {
            for ((index, jpeg) in jpegs.withIndex()) {
                val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                    ?: throw AiException("无法解压第 ${index + 1} 页图片，请重新选择或拍摄。")
                try {
                    val image = InputImage.fromBitmap(bitmap, 0)
                    val result = Tasks.await(recognizer.process(image), 90, TimeUnit.SECONDS)
                    val text = result.text.trim()
                    if (text.isNotBlank()) pages.add(text)
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            runCatching { recognizer.close() }
        }
        return pages.joinToString("\n\n")
    }
}
