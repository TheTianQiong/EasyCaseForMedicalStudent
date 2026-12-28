package app.easycase.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import app.easycase.data.AppJson
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import kotlinx.serialization.Serializable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * PC → phone settings transfer via QR code. Compact JSON is gzip-compressed and Base64URL-encoded
 * with the "ECASE1:" prefix. Secrets (API keys, WebDAV/S3 passwords & keys) are never included.
 */
@Serializable
data class QrSettingsData(
    val tm: String = "", // theme mode
    val tc: String = "", // theme color
    val ap: String = "", // AI preset
    val au: String = "", // AI base URL
    val am: String = "", // AI model
    val at: Double? = null, // AI temperature
    val uc: String = "", // update channel
    val ac: Boolean? = null, // auto check update
    val op: String = "", // OCR preset
    val ou: String = "", // OCR base URL
    val om: String = "", // OCR model
    val vp: String = "", // voice preset
    val vu: String = "", // voice base URL
    val vm: String = "", // voice model
    val sp: String = "", // sync provider
    val wu: String = "", // webdav url
    val wn: String = "", // webdav username
    val wd: String = "", // webdav remote dir
    val se: String = "", // s3 endpoint
    val sr: String = "", // s3 region
    val sb: String = "", // s3 bucket
    val sx: String = "", // s3 prefix
    val sl: Boolean? = null, // s3 path style
    val rr: Boolean? = null, // sync records
    val rs: Boolean? = null, // sync settings
    val ra: Boolean? = null, // auto sync
    val sk: Boolean? = null, // sync API keys toggle
    val ru: Boolean? = null, // sync AI usage stats
    val ak: String = "", // AI API key (only when the PC user opted to include keys)
    val ok: String = "", // OCR API key
    val vk: String = "", // voice API key
    val wp: String = "", // WebDAV password
    val ka: String = "", // S3 Access Key
    val ks: String = "", // S3 Secret Key
)

@Serializable
data class QrPayload(
    val v: Int = 1,
    val k: String = QrSync.KIND,
    val t: String = "",
    val s: QrSettingsData = QrSettingsData(),
)

object QrSync {
    const val PREFIX = "ECASE1:"
    const val KIND = "easycase.settings"

    fun encode(payload: QrPayload): String {
        val json = AppJson.encodeToString(QrPayload.serializer(), payload)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        return PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    fun decode(raw: String): QrPayload {
        val text = raw.trim()
        if (!text.startsWith(PREFIX)) throw IllegalArgumentException("这不是易病历的同步码（应以 $PREFIX 开头）")
        val bytes = try {
            java.util.Base64.getUrlDecoder().decode(text.removePrefix(PREFIX).trim())
        } catch (_: Exception) {
            throw IllegalArgumentException("同步码格式不正确，请重新生成后扫描")
        }
        val json = try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (_: Exception) {
            throw IllegalArgumentException("同步码内容无法解压，可能已损坏")
        }
        val payload = try {
            AppJson.decodeFromString(QrPayload.serializer(), json)
        } catch (_: Exception) {
            throw IllegalArgumentException("同步码内容无法解析")
        }
        if (payload.v != 1 || payload.k != KIND) throw IllegalArgumentException("不支持的同步码版本，请升级应用后重试")
        return payload
    }
}

/** Decodes a QR code from an image picked via camera / gallery using ZXing (pure Java, works offline). */
object QrCodeReader {
    fun decode(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("无法读取图片，请重新拍摄或选择二维码图片")
        var sample = 1
        while (bounds.outWidth / sample > 2400 || bounds.outHeight / sample > 2400) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalArgumentException("无法读取图片，请重新拍摄或选择二维码图片")
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        )
        val source = RGBLuminanceSource(width, height, pixels)
        val readers = listOf(
            BinaryBitmap(HybridBinarizer(source)),
            BinaryBitmap(GlobalHistogramBinarizer(source)),
            BinaryBitmap(HybridBinarizer(source.invert())),
            BinaryBitmap(GlobalHistogramBinarizer(source.invert())),
        )
        for (image in readers) {
            try {
                val result = MultiFormatReader().apply { setHints(hints) }.decodeWithState(image)
                val text = result.text
                if (!text.isNullOrBlank()) return text.trim()
            } catch (_: NotFoundException) {
                // try the next binarizer
            } catch (_: Exception) {
                // try the next binarizer
            }
        }
        throw IllegalArgumentException("未在图片中识别到二维码。请确保二维码完整、清晰、光线充足，或放大后重试；也可以在电脑端点击「复制同步码」后粘贴到下方输入框。")
    }
}
