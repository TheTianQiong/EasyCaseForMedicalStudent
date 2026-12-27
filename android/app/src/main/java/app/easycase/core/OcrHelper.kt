package app.easycase.core

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.TimeUnit

/** Offline Chinese OCR using ML Kit's bundled text-recognition-chinese model (no network needed). */
object OcrHelper {
    /** Blocking call — run on Dispatchers.IO. */
    fun recognize(context: Context, uri: Uri): String {
        val image = InputImage.fromFilePath(context, uri)
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val result = Tasks.await(recognizer.process(image), 90, TimeUnit.SECONDS)
            return result.text.trim()
        } finally {
            runCatching { recognizer.close() }
        }
    }
}
