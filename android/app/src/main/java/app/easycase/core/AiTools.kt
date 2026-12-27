package app.easycase.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import app.easycase.data.AiPreset
import app.easycase.data.AppJson
import app.easycase.data.ToolSettings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/** Presets for optional online handwriting OCR (OpenAI-compatible vision chat/completions). */
object OcrPresets {
    val items = listOf(
        AiPreset(
            id = "bailian-ocr",
            name = "阿里云百炼 · Qwen-VL-OCR",
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            model = "qwen-vl-ocr-latest",
            note = "阿里云百炼（DashScope）专用 OCR 模型，擅长中文印刷体与手写体、表格、票据等复杂版面；使用百炼 API Key。",
        ),
        AiPreset(
            id = "bailian-vl",
            name = "阿里云百炼 · Qwen-VL 通用",
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            model = "qwen-vl-max-latest",
            note = "通用视觉理解模型，手写识别与版面理解较强、响应略慢；使用百炼 API Key。",
        ),
        AiPreset(
            id = "deepseek-ocr",
            name = "DeepSeek-OCR（第三方 / 自建）",
            baseUrl = "",
            model = "deepseek-ocr",
            note = "DeepSeek-OCR 为开源模型，请在支持该模型的 OpenAI 兼容视觉服务或自建服务中填写 Base URL 与 API Key。",
        ),
        AiPreset(
            id = "custom",
            name = "自定义视觉 OCR（OpenAI 兼容）",
            baseUrl = "",
            model = "",
            note = "任意兼容 /chat/completions 且支持 image_url 图片输入的视觉模型（如 Qwen-VL、GLM-4V、GPT-4o、DeepSeek-OCR 等）。",
        ),
    )
}

/** Presets for voice input: system dictation (no config) or OpenAI-compatible /audio/transcriptions. */
object VoicePresets {
    val items = listOf(
        AiPreset(
            id = "system",
            name = "系统语音识别（无需配置）",
            baseUrl = "",
            model = "",
            note = "Android 调用系统语音识别（打开系统听写界面，需设备已安装语音服务）；Windows 使用系统中文语音识别（需安装中文语音识别语言包）。",
        ),
        AiPreset(
            id = "siliconflow",
            name = "硅基流动 · SenseVoice",
            baseUrl = "https://api.siliconflow.cn/v1",
            model = "FunAudioLLM/SenseVoiceSmall",
            note = "OpenAI 兼容 /audio/transcriptions 在线转写，中文识别效果好；需在硅基流动控制台申请 API Key。",
        ),
        AiPreset(
            id = "custom",
            name = "自定义语音转写（OpenAI 兼容）",
            baseUrl = "",
            model = "",
            note = "任意兼容 POST /audio/transcriptions 的服务（如 OpenAI Whisper、本地 whisper 服务、其他厂商 ASR）。",
        ),
    )
}

/** Appends a dictated segment to an existing field value with a natural Chinese separator. */
fun appendDictation(current: String, addition: String): String {
    val add = addition.trim()
    if (add.isEmpty()) return current
    val cur = current.trimEnd()
    if (cur.isBlank()) return add
    val last = cur.last()
    return if (last in "。；，、！？,.;!?：: \n\t" || last.isWhitespace()) cur + add else "$cur，$add"
}

/** Online handwriting OCR via an OpenAI-compatible multimodal chat/completions endpoint. */
object OnlineOcrClient {
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(220, TimeUnit.SECONDS)
        .build()

    private const val SYSTEM_PROMPT =
        "你是医学文档文字识别（OCR）助手。请识别图片中的全部文字，按自然阅读顺序逐行输出纯文本。" +
            "保留医学术语、数字、单位、符号及阴性/阳性描述；不要总结、不要翻译、不要添加解释，不要输出 Markdown 代码块。" +
            "如果图片中有手写文字，请尽力辨认；无法确认的字用“□”代替。"

    private fun normalizeEndpoint(baseUrl: String): String {
        var base = AiClient.normalizeBase(baseUrl)
        if (base.endsWith("/audio/transcriptions", ignoreCase = true)) base = base.dropLast("/audio/transcriptions".length)
        return base
    }

    /** Downscales an image picked from camera/gallery to a compact JPEG (max side 1600 px, quality 85). */
    fun prepareJpeg(context: Context, uri: Uri, maxSide: Int = 1600): ByteArray {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw AiException("无法读取图片，请重新选择或拍摄。")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw AiException("无法解析图片格式，请选择 JPG / PNG 图片。")
        var sample = 1
        while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) sample *= 2
        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOptions) }
            ?: throw AiException("无法读取图片，请重新选择或拍摄。")
        val maxDim = maxOf(decoded.width, decoded.height)
        val bitmap = if (maxDim > maxSide) {
            val scale = maxSide.toFloat() / maxDim
            Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
        } else decoded
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray()
    }

    fun recognize(settings: ToolSettings, apiKey: String, jpegBytes: ByteArray): String {
        val base = normalizeEndpoint(settings.baseUrl)
        if (base.isEmpty()) throw AiException("在线 OCR 接口地址为空，请到「设置 → OCR 与语音输入」中填写。")
        val model = settings.model.trim()
        if (model.isEmpty()) throw AiException("在线 OCR 模型名称为空，请到「设置 → OCR 与语音输入」中填写。")
        val key = apiKey.trim()
        if (key.isEmpty()) throw AiException("尚未配置在线 OCR API Key，请到「设置 → OCR 与语音输入」中填写。")
        val dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.0)
            put("stream", false)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", SYSTEM_PROMPT)
                }
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "text")
                            put("text", "请识别并输出这张图片中的全部文字，只返回识别出的文字。")
                        }
                        addJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject { put("url", dataUrl) })
                        }
                    }
                }
            }
        }
        val request = Request.Builder()
            .url("$base/chat/completions")
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val (code, body) = try {
            http.newCall(request).execute().use { resp -> resp.code to resp.body?.string().orEmpty() }
        } catch (e: Exception) {
            throw AiException("无法连接在线 OCR 服务：${e.message ?: e.javaClass.simpleName}。请检查网络与接口地址。")
        }
        if (code !in 200..299) throw AiException("在线 OCR 服务返回 HTTP $code：${errorText(body)}")
        val text = extractContent(body).trim()
        if (text.isEmpty()) throw AiException("在线 OCR 未返回文字，请确认模型支持图片输入并重试。")
        return cleanOcrText(text)
    }

    private fun extractContent(body: String): String {
        val root = try {
            AppJson.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: throw AiException("OCR 返回无法解析：${body.take(200)}")
        val choices = root["choices"] as? JsonArray
        val message = (choices?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
        val contentEl = message?.get("content")
        val content = when (contentEl) {
            is JsonPrimitive -> contentEl.contentOrNull
            is JsonArray -> contentEl.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                if ((obj["type"] as? JsonPrimitive)?.contentOrNull == "text" || obj["text"] != null) {
                    (obj["text"] as? JsonPrimitive)?.contentOrNull
                } else null
            }.joinToString("\n")
            else -> null
        }
        if (content.isNullOrBlank()) {
            val err = (root["error"] as? JsonObject)?.get("message")?.let { (it as? JsonPrimitive)?.contentOrNull }
            throw AiException(if (!err.isNullOrBlank()) "在线 OCR 服务错误：$err" else "在线 OCR 返回内容为空，请检查模型名称或稍后重试。")
        }
        return content
    }

    private fun cleanOcrText(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```")) {
            text = text.replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```$"), "")
        }
        return text.trim()
    }

    private fun errorText(body: String): String {
        val parsed = try {
            val root = AppJson.parseToJsonElement(body) as? JsonObject
            when (val err = root?.get("error")) {
                is JsonObject -> (err["message"] as? JsonPrimitive)?.contentOrNull
                is JsonPrimitive -> err.contentOrNull
                else -> root?.get("message")?.let { (it as? JsonPrimitive)?.contentOrNull }
            }
        } catch (_: Exception) {
            null
        }
        if (!parsed.isNullOrBlank()) return parsed.take(300)
        return body.replace(Regex("\\s+"), " ").trim().take(300).ifEmpty { "无响应内容" }
    }
}

/** Online speech-to-text via an OpenAI-compatible POST /audio/transcriptions endpoint. */
object VoiceClient {
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(160, TimeUnit.SECONDS)
        .build()

    fun transcribe(settings: ToolSettings, apiKey: String, audioFile: File, mimeType: String = "audio/mp4"): String {
        val base = normalizeEndpoint(settings.baseUrl)
        if (base.isEmpty()) throw AiException("语音转写接口地址为空，请到「设置 → OCR 与语音输入」中填写。")
        val model = settings.model.trim()
        if (model.isEmpty()) throw AiException("语音转写模型名称为空，请到「设置 → OCR 与语音输入」中填写。")
        val key = apiKey.trim()
        if (key.isEmpty()) throw AiException("尚未配置语音转写 API Key，请到「设置 → OCR 与语音输入」中填写，或改用「系统语音识别」。")
        if (!audioFile.exists() || audioFile.length() == 0L) throw AiException("录音文件为空，请重新录制。")
        val ext = if (mimeType.contains("wav")) "wav" else "m4a"
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "voice.$ext", audioFile.asRequestBody(mimeType.toMediaType()))
            .addFormDataPart("model", model)
            .addFormDataPart("language", "zh")
            .addFormDataPart("response_format", "json")
            .build()
        val request = Request.Builder()
            .url("$base/audio/transcriptions")
            .header("Authorization", "Bearer $key")
            .post(multipart)
            .build()
        val (code, body) = try {
            http.newCall(request).execute().use { resp -> resp.code to resp.body?.string().orEmpty() }
        } catch (e: Exception) {
            throw AiException("无法连接语音转写服务：${e.message ?: e.javaClass.simpleName}。请检查网络与接口地址。")
        }
        if (code !in 200..299) throw AiException("语音转写服务返回 HTTP $code：${errorText(body)}")
        return parseText(body)
    }

    private fun normalizeEndpoint(baseUrl: String): String {
        var base = AiClient.normalizeBase(baseUrl)
        if (base.endsWith("/audio/transcriptions", ignoreCase = true)) base = base.dropLast("/audio/transcriptions".length)
        return base
    }

    private fun parseText(body: String): String {
        val root = try {
            AppJson.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        }
        val text = when {
            root != null -> {
                (root["text"] as? JsonPrimitive)?.contentOrNull
                    ?: ((root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)
                        ?.let { c -> ((c["message"] as? JsonObject)?.get("content") as? JsonPrimitive)?.contentOrNull }
            }
            else -> body.trim()
        }
        if (text.isNullOrBlank()) {
            val err = (root?.get("error") as? JsonObject)?.get("message")?.let { (it as? JsonPrimitive)?.contentOrNull }
            throw AiException(if (!err.isNullOrBlank()) "语音转写服务错误：$err" else "语音转写返回内容为空，请重试或检查模型名称。")
        }
        return text.trim().trim('"')
    }

    private fun errorText(body: String): String {
        val parsed = try {
            val root = AppJson.parseToJsonElement(body) as? JsonObject
            when (val err = root?.get("error")) {
                is JsonObject -> (err["message"] as? JsonPrimitive)?.contentOrNull
                is JsonPrimitive -> err.contentOrNull
                else -> root?.get("message")?.let { (it as? JsonPrimitive)?.contentOrNull }
            }
        } catch (_: Exception) {
            null
        }
        if (!parsed.isNullOrBlank()) return parsed.take(300)
        return body.replace(Regex("\\s+"), " ").trim().take(300).ifEmpty { "无响应内容" }
    }
}

/** Simple MediaRecorder wrapper producing a compact AAC/M4A file for voice input. */
object VoiceRecorder {
    fun start(output: File): android.media.MediaRecorder {
        if (output.exists()) output.delete()
        val recorder = android.media.MediaRecorder()
        recorder.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
        recorder.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
        recorder.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
        recorder.setAudioSamplingRate(44100)
        recorder.setAudioEncodingBitRate(96000)
        recorder.setOutputFile(output.absolutePath)
        recorder.prepare()
        recorder.start()
        return recorder
    }

    /** Stops the recorder safely; returns the output file regardless of minor stop errors. */
    fun stop(recorder: android.media.MediaRecorder?, output: File): File? {
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }
        try {
            recorder?.release()
        } catch (_: Exception) {
        }
        return if (output.exists() && output.length() > 0) output else null
    }
}
