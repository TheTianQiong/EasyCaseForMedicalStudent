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
            id = "deepseek-ocr-siliconflow",
            name = "DeepSeek-OCR · 硅基流动",
            baseUrl = "https://api.siliconflow.cn/v1",
            model = "deepseek-ai/DeepSeek-OCR",
            note = "使用官方开源模型 deepseek-ai/DeepSeek-OCR（硅基流动模型广场需已上架该模型）；按 DeepSeek-OCR 官方提示词 Free OCR / Convert the document to markdown 调用，适合化验单、影像报告、表格与复杂版面。",
        ),
        AiPreset(
            id = "deepseek-ocr-modelscope",
            name = "DeepSeek-OCR · 魔搭 ModelScope",
            baseUrl = "https://api-inference.modelscope.cn/v1",
            model = "deepseek-ai/DeepSeek-OCR",
            note = "使用魔搭社区 Inference API 调用 deepseek-ai/DeepSeek-OCR；需在魔搭控制台绑定阿里云账号并创建 API Token（作为 API Key）。",
        ),
        AiPreset(
            id = "deepseek",
            name = "DeepSeek · 官方 API（与 AI 助手合并）",
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat",
            note = "官方 DeepSeek-OCR 与 DeepSeek API 共用同一模型名称与 OpenAI 兼容接口，已与 AI 助手的 DeepSeek 预设合并：直接填写 DeepSeek 开放平台的 API Key，即可同时用于 AI 助手与 OCR；提示词仍按 DeepSeek-OCR 官方 Free OCR / Convert the document to markdown. 调用。",
        ),
        AiPreset(
            id = "deepseek-ocr-local",
            name = "DeepSeek-OCR · 本地 vLLM / 自建",
            baseUrl = "http://127.0.0.1:8000/v1",
            model = "deepseek-ai/DeepSeek-OCR",
            note = "按官方 GitHub/网页说明用 vLLM 启动 deepseek-ai/DeepSeek-OCR（如 vllm serve deepseek-ai/DeepSeek-OCR），OpenAI 兼容地址默认 /v1；也可把 Base URL 换成其他 DeepSeek-OCR 兼容服务。提示词使用官方 Free OCR / <|grounding|>Convert the document to markdown.。",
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
        if (Regex("^https?://[^/]+$", RegexOption.IGNORE_CASE).matches(base)) {
            val host = base.lowercase()
            if (host.contains("siliconflow") || host.contains("dashscope") || host.contains("modelscope") || host.contains("deepseek.com")) {
                base += "/v1"
            }
        }
        return base
    }

    /** Whether the selected provider is a DeepSeek-OCR model (official open-source model / vLLM endpoint). */
    fun isDeepSeekOcr(settings: ToolSettings): Boolean {
        val model = settings.model.lowercase()
        return settings.presetId.startsWith("deepseek-ocr") ||
            settings.presetId == "deepseek" ||
            model.contains("deepseek-ocr") ||
            settings.baseUrl.lowercase().contains("deepseek-ocr")
    }

    /** Official DeepSeek-OCR prompts from the model card: "\nFree OCR. " or "\n<|grounding|>Convert the document to markdown. ". */
    private fun promptText(settings: ToolSettings): String {
        if (!isDeepSeekOcr(settings)) return "请识别并输出这张图片中的全部文字，只返回识别出的文字。"
        return when (settings.promptMode) {
            "free" -> "\nFree OCR. "
            else -> "\n<|grounding|>Convert the document to markdown. "
        }
    }

    /** Recognizes one or more prepared page JPEGs and joins the text. */
    fun recognize(settings: ToolSettings, apiKey: String, jpegPages: List<ByteArray>): String {
        if (jpegPages.isEmpty()) throw AiException("没有可识别的图片页面，请重新选择或拍摄。")
        val results = ArrayList<String>(jpegPages.size)
        for ((index, jpeg) in jpegPages.withIndex()) {
            val text = recognizePage(settings, apiKey, jpeg).trim()
            if (text.isNotBlank()) {
                results.add(if (jpegPages.size > 1) "【第 ${index + 1} 页】\n$text" else text)
            }
        }
        val joined = results.joinToString("\n\n").trim()
        if (joined.isEmpty()) throw AiException("在线 OCR 未返回文字，请确认模型支持图片输入并重试。")
        return joined
    }

    fun recognize(settings: ToolSettings, apiKey: String, jpegBytes: ByteArray): String =
        recognize(settings, apiKey, listOf(jpegBytes))

    private fun recognizePage(settings: ToolSettings, apiKey: String, jpegBytes: ByteArray): String {
        val base = normalizeEndpoint(settings.baseUrl)
        if (base.isEmpty()) throw AiException("在线 OCR 接口地址为空，请到「设置 → OCR 与语音输入」中填写。")
        val model = settings.model.trim()
        if (model.isEmpty()) throw AiException("在线 OCR 模型名称为空，请到「设置 → OCR 与语音输入」中填写。")
        val key = apiKey.trim()
        val localEndpoint = base.contains("127.0.0.1") || base.contains("localhost") || base.contains("10.0.2.2") ||
            base.startsWith("http://192.168.") || base.startsWith("http://10.")
        if (key.isEmpty() && !localEndpoint) throw AiException("尚未配置在线 OCR API Key，请到「设置 → OCR 与语音输入」中填写。")
        val deepSeek = isDeepSeekOcr(settings)
        val dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.0)
            put("stream", false)
            if (deepSeek) put("max_tokens", 8192)
            putJsonArray("messages") {
                if (deepSeek) {
                    // Official DeepSeek-OCR vLLM usage: image first, then the official prompt text.
                    addJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            addJsonObject {
                                put("type", "image_url")
                                put("image_url", buildJsonObject { put("url", dataUrl) })
                            }
                            addJsonObject {
                                put("type", "text")
                                put("text", promptText(settings))
                            }
                        }
                    }
                } else {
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
        }
        val requestBuilder = Request.Builder()
            .url("$base/chat/completions")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
        if (key.isNotEmpty()) requestBuilder.header("Authorization", "Bearer $key")
        val request = requestBuilder.build()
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
                ?: (root["message"] as? JsonPrimitive)?.contentOrNull
            throw AiException(if (!err.isNullOrBlank()) "在线 OCR 服务错误：$err" else "在线 OCR 返回内容为空，请检查模型名称或稍后重试。")
        }
        return content
    }

    fun cleanOcrText(raw: String): String {
        var text = raw.trim()
        // DeepSeek-OCR grounding output includes layout/coordinate tags; keep the recognized text/markdown only.
        text = text.replace(Regex("<\\|det\\|>.*?<\\|/det\\|>", RegexOption.DOT_MATCHES_ALL), "")
        text = text.replace(Regex("<\\|[^|>]+\\|>"), "")
        text = text.replace(Regex("\\[\\[\\d+(?:\\.\\d+)?,\\s*\\d+(?:\\.\\d+)?,\\s*\\d+(?:\\.\\d+)?,\\s*\\d+(?:\\.\\d+)?\\]\\]"), "")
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
