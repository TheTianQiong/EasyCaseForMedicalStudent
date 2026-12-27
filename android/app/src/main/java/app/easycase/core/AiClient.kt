package app.easycase.core

import app.easycase.data.AiSettings
import app.easycase.data.AppJson
import app.easycase.data.ChatTurn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class AiException(message: String) : Exception(message)

/** Minimal OpenAI-compatible chat client (non-streaming). */
object AiClient {
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(200, TimeUnit.SECONDS)
        .build()

    fun normalizeBase(raw: String): String {
        var value = raw.trim()
        if (value.isEmpty()) return ""
        if (!value.startsWith("http://", ignoreCase = true) && !value.startsWith("https://", ignoreCase = true)) {
            value = "https://$value"
        }
        value = value.trimEnd('/')
        if (value.endsWith("/chat/completions", ignoreCase = true)) {
            value = value.dropLast("/chat/completions".length)
        }
        return value
    }

    fun chat(settings: AiSettings, apiKey: String, messages: List<ChatTurn>): String {
        val key = apiKey.trim()
        if (key.isEmpty()) throw AiException("尚未配置 AI 服务 API Key，请到「设置 → AI 助手」中填写。")
        val base = normalizeBase(settings.baseUrl)
        if (base.isEmpty()) throw AiException("AI 接口地址为空，请到「设置 → AI 助手」中填写。")
        val model = settings.model.trim()
        if (model.isEmpty()) throw AiException("模型名称为空，请到「设置 → AI 助手」中填写。")
        if (messages.isEmpty()) throw AiException("消息为空。")

        val payload = buildJsonObject {
            put("model", model)
            put("temperature", settings.temperature.coerceIn(0.0, 1.5))
            put("stream", false)
            putJsonArray("messages") {
                for (turn in messages) {
                    addJsonObject {
                        put("role", turn.role)
                        put("content", turn.content)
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
            http.newCall(request).execute().use { resp ->
                (resp.code to resp.body?.string().orEmpty())
            }
        } catch (e: AiException) {
            throw e
        } catch (e: Exception) {
            throw AiException("无法连接 AI 服务：${e.message ?: e.javaClass.simpleName}。请检查网络、接口地址或代理设置。")
        }
        if (code !in 200..299) throw AiException("AI 接口返回 HTTP $code：${errorText(body)}")
        return extractContent(body)
    }

    fun test(settings: AiSettings, apiKey: String): String {
        val messages = listOf(
            ChatTurn("system", "你是连接测试助手。"),
            ChatTurn("user", "请只回复四个字：连接成功"),
        )
        return chat(settings.copy(temperature = 0.0), apiKey, messages)
    }

    private fun extractContent(body: String): String {
        val root = try {
            AppJson.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: throw AiException("AI 返回无法解析：${body.take(200)}")
        val choices = root["choices"] as? JsonArray
        val message = (choices?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
        val content = (message?.get("content") as? JsonPrimitive)?.contentOrNull
        if (content.isNullOrBlank()) {
            val err = (root["error"] as? JsonObject)?.get("message")?.let { (it as? JsonPrimitive)?.contentOrNull }
            throw AiException(if (!err.isNullOrBlank()) "AI 服务错误：$err" else "AI 返回内容为空，请检查模型名称或稍后重试。")
        }
        return content
    }

    private fun errorText(body: String): String {
        val parsed = try {
            val root = AppJson.parseToJsonElement(body) as? JsonObject
            val err = root?.get("error")
            when (err) {
                is JsonObject -> (err["message"] as? JsonPrimitive)?.contentOrNull
                is JsonPrimitive -> err.contentOrNull
                else -> root?.get("message")?.let { (it as? JsonPrimitive)?.contentOrNull }
            }
        } catch (_: Exception) {
            null
        }
        if (!parsed.isNullOrBlank()) return parsed.take(300)
        val compact = body.replace(Regex("\\s+"), " ").trim()
        return compact.take(300).ifEmpty { "无响应内容" }
    }
}
