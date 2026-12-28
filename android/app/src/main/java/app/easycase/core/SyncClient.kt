package app.easycase.core

import app.easycase.data.AiSettings
import app.easycase.data.AppJson
import app.easycase.data.BackupEnvelope
import app.easycase.data.CaseRecord
import app.easycase.data.DeletedEnvelope
import app.easycase.data.DeletedRecord
import app.easycase.data.SyncConfig
import app.easycase.data.SyncOutcome
import app.easycase.data.SyncSecrets
import app.easycase.data.SyncSettingsDoc
import app.easycase.data.SyncableSettings
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// ---------------------------------------------------------------------------
// Pure merge / settings-resolution logic (mirrored in Windows SyncLogic; unit tested)
// ---------------------------------------------------------------------------

data class RecordMergeResult(
    val merged: List<CaseRecord>,
    val pulledNew: Int,
    val pulledUpdated: Int,
    val pushedNew: Int,
    val pushedUpdated: Int,
    val mergedDeleted: List<DeletedRecord> = emptyList(),
    val deletedApplied: Int = 0,
    val remoteDeletedRemoved: Int = 0,
    val tombstonesChanged: Boolean = false,
) {
    val remoteChanged: Boolean get() = pulledNew + pulledUpdated > 0
    val localChanged: Boolean get() = pushedNew + pushedUpdated > 0
    val changed: Boolean get() = remoteChanged || localChanged || deletedApplied > 0 || remoteDeletedRemoved > 0
}

object SyncLogic {
    const val KIND_SETTINGS = "easycase.sync.settings"
    const val KIND_DELETED = "easycase.deleted"
    const val RECORDS_FILE = "records.json"
    const val SETTINGS_FILE = "settings.json"
    const val DELETED_FILE = "deleted.json"
    const val AI_USAGE_FILE = "ai-usage.json"

    /** Merges local and remote records: newer `updatedAt` wins for the same id; nothing is deleted. */
    fun mergeRecords(local: List<CaseRecord>, remote: List<CaseRecord>): RecordMergeResult =
        mergeRecordsWithDeletions(local, remote, emptyList(), emptyList())

    /**
     * Merges records together with deletion tombstones. A tombstone with `deletedAt >= record.updatedAt`
     * removes the record (and stays in the cloud so it is not downloaded again); a record edited/imported
     * with `updatedAt > deletedAt` wins and clears its tombstone.
     */
    fun mergeRecordsWithDeletions(
        local: List<CaseRecord>,
        remote: List<CaseRecord>,
        localDeleted: List<DeletedRecord>,
        remoteDeleted: List<DeletedRecord>,
    ): RecordMergeResult {
        val tombstones = linkedMapOf<String, DeletedRecord>()
        fun addTombstones(list: List<DeletedRecord>) {
            for (t in list) {
                if (t.id.isBlank()) continue
                val old = tombstones[t.id]
                if (old == null || t.deletedAt > old.deletedAt) tombstones[t.id] = t
            }
        }
        addTombstones(localDeleted)
        addTombstones(remoteDeleted)
        var deletedApplied = 0
        var remoteDeletedRemoved = 0
        fun filterRecords(source: List<CaseRecord>, isLocal: Boolean): List<CaseRecord> {
            val out = mutableListOf<CaseRecord>()
            val seen = mutableSetOf<String>()
            for (rec in source) {
                if (rec.id.isBlank() || !seen.add(rec.id)) continue
                val tomb = tombstones[rec.id]
                if (tomb != null) {
                    if (tomb.deletedAt >= rec.updatedAt) {
                        if (isLocal) deletedApplied++ else remoteDeletedRemoved++
                        continue
                    }
                    // Record was created/edited/imported after the deletion -> newer record wins.
                    tombstones.remove(rec.id)
                }
                out.add(rec)
            }
            return out
        }
        val left = filterRecords(local, true)
        val right = filterRecords(remote, false)
        val base = mergeRecordsNoTombstones(left, right)
        for (rec in base.merged) tombstones.remove(rec.id)
        val mergedDeleted = tombstones.values.sortedByDescending { it.deletedAt }
        fun canonical(list: List<DeletedRecord>): Map<String, String> {
            val map = linkedMapOf<String, String>()
            for (t in list) if (t.id.isNotBlank()) {
                val old = map[t.id]
                if (old == null || t.deletedAt > old) map[t.id] = t.deletedAt
            }
            return map
        }
        val tombstonesChanged = canonical(remoteDeleted) != canonical(mergedDeleted)
        return base.copy(
            mergedDeleted = mergedDeleted,
            deletedApplied = deletedApplied,
            remoteDeletedRemoved = remoteDeletedRemoved,
            tombstonesChanged = tombstonesChanged,
        )
    }

    private fun mergeRecordsNoTombstones(local: List<CaseRecord>, remote: List<CaseRecord>): RecordMergeResult {
        val localMap = local.filter { it.id.isNotBlank() }.associateBy { it.id }
        val remoteMap = remote.filter { it.id.isNotBlank() }.associateBy { it.id }
        var pulledNew = 0
        var pulledUpdated = 0
        var pushedNew = 0
        var pushedUpdated = 0
        val merged = linkedMapOf<String, CaseRecord>()
        for ((id, rec) in localMap) {
            val other = remoteMap[id]
            when {
                other == null -> {
                    merged[id] = rec
                    pushedNew++
                }
                rec.updatedAt >= other.updatedAt -> {
                    merged[id] = rec
                    if (rec.updatedAt > other.updatedAt) pushedUpdated++
                }
                else -> {
                    merged[id] = other
                    pulledUpdated++
                }
            }
        }
        for ((id, rec) in remoteMap) {
            if (!localMap.containsKey(id)) {
                merged[id] = rec
                pulledNew++
            }
        }
        return RecordMergeResult(
            merged = merged.values.sortedByDescending { it.updatedAt },
            pulledNew = pulledNew,
            pulledUpdated = pulledUpdated,
            pushedNew = pushedNew,
            pushedUpdated = pushedUpdated,
        )
    }

    data class SettingsResolution(
        val action: String, // 上传 | 下载 | 一致
        val applyRemote: SyncSettingsDoc? = null,
        val pushDoc: SyncSettingsDoc? = null,
    )

    /**
     * Settings are last-write-wins by their envelope timestamp. A device with no local timestamp
     * (fresh install) adopts the remote document when one exists.
     */
    fun resolveSettings(
        local: SyncableSettings,
        localUpdatedAt: String,
        remote: SyncSettingsDoc?,
        nowIso: String,
    ): SettingsResolution {
        if (remote != null && (localUpdatedAt.isBlank() || remote.updatedAt > localUpdatedAt)) {
            if (remote.updatedAt.isBlank() && localUpdatedAt.isNotBlank()) {
                // Malformed remote timestamp: fall through to local push.
            } else {
                return SettingsResolution(action = "下载", applyRemote = remote)
            }
        }
        val ts = localUpdatedAt.ifBlank { nowIso }
        if (remote != null && remote.settings == local) {
            return SettingsResolution(action = "一致")
        }
        return SettingsResolution(
            action = "上传",
            pushDoc = SyncSettingsDoc(kind = KIND_SETTINGS, updatedAt = ts, settings = local),
        )
    }
}

class SyncException(message: String) : Exception(message)

// ---------------------------------------------------------------------------
// Remote transport: WebDAV (Basic auth) / S3-compatible (AWS Signature V4)
// ---------------------------------------------------------------------------

class RemoteSyncClient(private val config: SyncConfig, private val secrets: SyncSecrets) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun getText(name: String): String? = when (config.provider) {
        "webdav" -> webDavGet(name)
        "s3" -> s3Get(name)
        else -> throw SyncException("尚未选择同步方式（WebDAV 或 S3）")
    }

    fun putText(name: String, text: String) {
        when (config.provider) {
            "webdav" -> webDavPut(name, text)
            "s3" -> s3Put(name, text)
            else -> throw SyncException("尚未选择同步方式（WebDAV 或 S3）")
        }
    }

    fun testConnection() {
        when (config.provider) {
            "webdav" -> {
                ensureWebDavDirs()
                webDavProbe()
            }
            "s3" -> s3Probe()
            else -> throw SyncException("尚未选择同步方式（WebDAV 或 S3）")
        }
    }

    // ------------------------------------------------------------- WebDAV

    private fun webDavBase(): String {
        var raw = config.webdavUrl.trim()
        if (raw.isEmpty()) throw SyncException("请填写 WebDAV 服务器地址")
        if (!raw.startsWith("http://", ignoreCase = true) && !raw.startsWith("https://", ignoreCase = true)) {
            raw = "https://$raw"
        }
        return raw.trimEnd('/')
    }

    private fun webDavDirs(): List<String> =
        config.remoteDir.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }

    private fun webDavAuth(): String =
        Credentials.basic(config.webdavUsername.trim(), secrets.webdavPassword, Charsets.UTF_8)

    private fun webDavUrl(name: String, dirs: List<String> = webDavDirs()): String {
        val base = webDavBase()
        val path = (dirs + name).joinToString("/")
        return if (path.isEmpty()) base else "$base/$path"
    }

    private fun webDavStatusError(code: Int, body: String, action: String): SyncException {
        val detail = body.trim().take(160).replace(Regex("\\s+"), " ")
        return when (code) {
            401 -> SyncException("WebDAV 认证失败（401）：请检查用户名与密码")
            403 -> SyncException("WebDAV 无权限（403）：请检查账号对目标目录的读写权限")
            404 -> SyncException("WebDAV 地址不存在（404）：$action")
            409 -> SyncException("WebDAV 目录不存在（409）：无法创建远程目录")
            507 -> SyncException("WebDAV 存储空间不足（507）")
            else -> SyncException("WebDAV 请求失败（HTTP $code）$action${if (detail.isNotEmpty()) "：$detail" else ""}")
        }
    }

    private fun ensureWebDavDirs() {
        val base = webDavBase()
        val dirs = webDavDirs()
        val current = StringBuilder(base)
        for (seg in dirs) {
            current.append('/').append(seg)
            val req = Request.Builder()
                .url(current.toString())
                .header("Authorization", webDavAuth())
                .method("MKCOL", null)
                .build()
            client.newCall(req).execute().use { resp ->
                val code = resp.code
                if (code !in 200..299 && code != 405 && code != 301 && code != 302) {
                    throw webDavStatusError(code, resp.body?.string().orEmpty(), "创建目录 ${current.toString().removePrefix(base)} 失败")
                }
            }
        }
    }

    private fun webDavPut(name: String, text: String) {
        ensureWebDavDirs()
        val req = Request.Builder()
            .url(webDavUrl(name))
            .header("Authorization", webDavAuth())
            .put(text.toRequestBody(jsonType))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw webDavStatusError(resp.code, resp.body?.string().orEmpty(), "上传 $name 失败")
        }
    }

    private fun webDavGet(name: String): String? {
        val req = Request.Builder()
            .url(webDavUrl(name))
            .header("Authorization", webDavAuth())
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw webDavStatusError(resp.code, resp.body?.string().orEmpty(), "下载 $name 失败")
            return resp.body?.string()
        }
    }

    private fun webDavProbe() {
        val probe = ".easycase-probe"
        val token = "easycase-ok-${System.currentTimeMillis()}"
        webDavPut(probe, token)
        val got = webDavGet(probe)
        if (got != token) throw SyncException("WebDAV 读写校验失败：上传的内容与读回的不一致")
        val req = Request.Builder()
            .url(webDavUrl(probe))
            .header("Authorization", webDavAuth())
            .delete()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 404) {
                throw webDavStatusError(resp.code, resp.body?.string().orEmpty(), "删除测试文件失败")
            }
        }
    }

    // --------------------------------------------------------------- S3

    private data class S3Endpoint(val scheme: String, val host: String, val port: Int, val basePath: String)

    private fun s3Endpoint(): S3Endpoint {
        var raw = config.s3Endpoint.trim()
        if (raw.isEmpty()) throw SyncException("请填写 S3 服务端点（Endpoint）")
        if (!raw.startsWith("http://", ignoreCase = true) && !raw.startsWith("https://", ignoreCase = true)) {
            raw = "https://$raw"
        }
        val url = raw.toHttpUrlOrNull() ?: throw SyncException("S3 服务端点格式不正确：${config.s3Endpoint}")
        return S3Endpoint(url.scheme, url.host, url.port, url.encodedPath.trimEnd('/'))
    }

    private fun s3Key(name: String): String {
        val prefix = config.s3Prefix.trim().trim('/')
        return if (prefix.isEmpty()) name else "$prefix/$name"
    }

    private fun percentEncode(segment: String): String =
        URLEncoder.encode(segment, "UTF-8")
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")

    private fun encodeKeyPath(key: String): String = key.split('/').joinToString("/") { percentEncode(it) }

    private data class S3Target(val url: String, val hostHeader: String, val canonicalUri: String)

    private fun s3Target(name: String): S3Target {
        val ep = s3Endpoint()
        val bucket = config.s3Bucket.trim()
        if (bucket.isEmpty()) throw SyncException("请填写 S3 存储桶名称（Bucket）")
        val key = s3Key(name)
        val encodedKey = encodeKeyPath(key)
        val defaultPort = (ep.scheme == "https" && ep.port == 443) || (ep.scheme == "http" && ep.port == 80)
        val hostForUrl: String
        val hostForHeaderBase: String
        val canonicalUri: String
        if (config.s3PathStyle || ep.host == "localhost" || ep.host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) {
            hostForUrl = if (defaultPort) ep.host else "${ep.host}:${ep.port}"
            hostForHeaderBase = hostForUrl
            canonicalUri = "${ep.basePath}/${percentEncode(bucket)}/$encodedKey"
        } else {
            val virtualHost = if (ep.host.startsWith("$bucket.")) ep.host else "$bucket.${ep.host}"
            hostForUrl = if (defaultPort) virtualHost else "$virtualHost:${ep.port}"
            hostForHeaderBase = hostForUrl
            canonicalUri = "${ep.basePath}/$encodedKey"
        }
        return S3Target("${ep.scheme}://$hostForUrl$canonicalUri", hostForHeaderBase, canonicalUri)
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun sha256Hex(data: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(data))

    private fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun s3Request(method: String, name: String, body: ByteArray? = null): okhttp3.Response {
        val accessKey = secrets.s3AccessKey.trim()
        val secretKey = secrets.s3SecretKey.trim()
        if (accessKey.isEmpty() || secretKey.isEmpty()) throw SyncException("请填写 S3 Access Key 与 Secret Key")
        val region = config.s3Region.trim().ifEmpty { "us-east-1" }
        val target = s3Target(name)
        val payloadHash = sha256Hex(body ?: ByteArray(0))
        val amzDate = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        val dateStamp = amzDate.substring(0, 8)
        val signedHeaders = "host;x-amz-content-sha256;x-amz-date"
        val canonicalHeaders = "host:${target.hostHeader}\n" +
            "x-amz-content-sha256:$payloadHash\n" +
            "x-amz-date:$amzDate\n"
        val canonicalRequest = "$method\n${target.canonicalUri}\n\n$canonicalHeaders\n$signedHeaders\n$payloadHash"
        val scope = "$dateStamp/$region/s3/aws4_request"
        val stringToSign = "AWS4-HMAC-SHA256\n$amzDate\n$scope\n${sha256Hex(canonicalRequest.toByteArray(Charsets.UTF_8))}"
        val kDate = hmacSha256(("AWS4$secretKey").toByteArray(Charsets.UTF_8), dateStamp)
        val kRegion = hmacSha256(kDate, region)
        val kService = hmacSha256(kRegion, "s3")
        val kSigning = hmacSha256(kService, "aws4_request")
        val signature = hex(hmacSha256(kSigning, stringToSign))
        val authorization = "AWS4-HMAC-SHA256 Credential=$accessKey/$scope, SignedHeaders=$signedHeaders, Signature=$signature"

        val builder = Request.Builder()
            .url(target.url)
            .header("x-amz-date", amzDate)
            .header("x-amz-content-sha256", payloadHash)
            .header("Authorization", authorization)
        when (method) {
            "GET" -> builder.get()
            "PUT" -> builder.put((body ?: ByteArray(0)).toRequestBody(jsonType))
            "DELETE" -> builder.delete()
            else -> builder.method(method, null)
        }
        return client.newCall(builder.build()).execute()
    }

    private fun s3StatusError(code: Int, body: String, action: String): SyncException {
        val detail = body.trim().take(200).replace(Regex("\\s+"), " ")
        return when (code) {
            403 -> SyncException("S3 拒绝访问（403）：请检查 Access Key / Secret Key、区域（Region）、Bucket 与端点是否匹配")
            404 -> SyncException("S3 资源不存在（404）：$action${if (detail.isNotEmpty()) "（$detail）" else ""}")
            400 -> SyncException("S3 请求无效（400）：$action${if (detail.isNotEmpty()) "（$detail）" else ""}")
            else -> SyncException("S3 请求失败（HTTP $code）$action${if (detail.isNotEmpty()) "：$detail" else ""}")
        }
    }

    private fun s3Put(name: String, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        s3Request("PUT", name, bytes).use { resp ->
            if (!resp.isSuccessful) throw s3StatusError(resp.code, resp.body?.string().orEmpty(), "上传 $name 失败")
        }
    }

    private fun s3Get(name: String): String? {
        s3Request("GET", name).use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw s3StatusError(resp.code, resp.body?.string().orEmpty(), "下载 $name 失败")
            return resp.body?.string()
        }
    }

    private fun s3Probe() {
        val probe = ".easycase-probe"
        val token = "easycase-ok-${System.currentTimeMillis()}"
        s3Put(probe, token)
        val got = s3Get(probe)
        if (got != token) throw SyncException("S3 读写校验失败：上传的内容与读回的不一致")
        s3Request("DELETE", probe).use { resp ->
            if (!resp.isSuccessful && resp.code != 404) {
                throw s3StatusError(resp.code, resp.body?.string().orEmpty(), "删除测试文件失败")
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Sync orchestration
// ---------------------------------------------------------------------------

data class SyncRunResult(
    val outcome: SyncOutcome,
    val mergedRecords: List<CaseRecord>? = null, // non-null when local records must be replaced
    val mergedDeleted: List<DeletedRecord>? = null, // non-null when local tombstones must be replaced
    val appliedSettings: SyncableSettings? = null,
    val appliedSettingsUpdatedAt: String? = null,
    val mergedAiUsage: AiUsageDoc? = null,
)

object SyncService {
    fun currentSettings(
        config: AiSettings,
        themeMode: String,
        themeColor: String,
        updateChannel: String,
        autoCheck: Boolean,
        syncApiKeys: Boolean = false,
        aiApiKey: String = "",
        ocrApiKey: String = "",
        voiceApiKey: String = "",
    ): SyncableSettings =
        SyncableSettings(
            themeMode = themeMode,
            themeColor = themeColor,
            aiPresetId = config.presetId,
            aiBaseUrl = config.baseUrl,
            aiModel = config.model,
            aiTemperature = config.temperature,
            updateChannel = updateChannel,
            autoCheckUpdate = autoCheck,
            aiApiKey = if (syncApiKeys) aiApiKey else "",
            ocrApiKey = if (syncApiKeys) ocrApiKey else "",
            voiceApiKey = if (syncApiKeys) voiceApiKey else "",
            apiKeysIncluded = syncApiKeys && (aiApiKey.isNotBlank() || ocrApiKey.isNotBlank() || voiceApiKey.isNotBlank()),
        )

    fun parseRecords(text: String?): List<CaseRecord> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            RecordEngine.parseImport(text)
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("远端 records.json 解析失败：${e.message ?: "格式不正确"}")
        }
    }

    fun parseDeleted(text: String?): List<DeletedRecord> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val doc = AppJson.decodeFromString(DeletedEnvelope.serializer(), text)
            if (doc.kind != SyncLogic.KIND_DELETED) throw SyncException("远端 deleted.json 类型不正确（kind=${doc.kind}）")
            doc.deleted.filter { it.id.isNotBlank() }
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("远端 deleted.json 解析失败：${e.message ?: "格式不正确"}")
        }
    }

    fun parseSettings(text: String?): SyncSettingsDoc? {
        if (text.isNullOrBlank()) return null
        return try {
            val doc = AppJson.decodeFromString(SyncSettingsDoc.serializer(), text)
            if (doc.kind != SyncLogic.KIND_SETTINGS) throw SyncException("远端 settings.json 类型不正确（kind=${doc.kind}）")
            doc
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("远端 settings.json 解析失败：${e.message ?: "格式不正确"}")
        }
    }

    fun parseAiUsage(text: String?): AiUsageSyncEnvelope {
        if (text.isNullOrBlank()) return AiUsageSyncEnvelope()
        return try {
            val doc = AppJson.decodeFromString(AiUsageSyncEnvelope.serializer(), text)
            if (doc.kind != AiUsage.KIND_AI_USAGE) throw SyncException("远端 ai-usage.json 类型不正确（kind=${doc.kind}）")
            doc.copy(devices = doc.devices.filter { it.id.isNotBlank() })
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("远端 ai-usage.json 解析失败：${e.message ?: "格式不正确"}")
        }
    }

    fun sync(
        config: SyncConfig,
        secrets: SyncSecrets,
        localRecords: List<CaseRecord>,
        localSettings: SyncableSettings,
        localSettingsUpdatedAt: String,
        localDeleted: List<DeletedRecord> = emptyList(),
        localAiUsage: AiUsageDoc? = null,
    ): SyncRunResult {
        if (!config.syncRecords && !config.syncSettings && !config.syncAiUsage) {
            throw SyncException("请至少勾选「同步病历」「同步设置」或「同步 AI 用量」")
        }
        val remote = RemoteSyncClient(config, secrets)
        var merged: List<CaseRecord>? = null
        var mergedDeleted: List<DeletedRecord>? = null
        var pulledNew = 0
        var pulledUpdated = 0
        var pushedNew = 0
        var pushedUpdated = 0
        var deletedApplied = 0
        var remoteDeletedRemoved = 0
        var recordsPushedFile = false
        var deletedPushedFile = false
        if (config.syncRecords) {
            val remoteText = remote.getText(SyncLogic.RECORDS_FILE)
            val remoteRecords = parseRecords(remoteText)
            val remoteDeletedText = remote.getText(SyncLogic.DELETED_FILE)
            val remoteDeleted = parseDeleted(remoteDeletedText)
            val merge = SyncLogic.mergeRecordsWithDeletions(localRecords, remoteRecords, localDeleted, remoteDeleted)
            pulledNew = merge.pulledNew
            pulledUpdated = merge.pulledUpdated
            pushedNew = merge.pushedNew
            pushedUpdated = merge.pushedUpdated
            deletedApplied = merge.deletedApplied
            remoteDeletedRemoved = merge.remoteDeletedRemoved
            merged = merge.merged
            mergedDeleted = merge.mergedDeleted
            if (remoteRecords.isEmpty() || merge.changed || remoteText.isNullOrBlank()) {
                // Upload first; only apply the merged set locally after the remote write succeeded.
                val envelope = BackupEnvelope(records = merge.merged, exportedAt = RecordEngine.nowIso())
                remote.putText(SyncLogic.RECORDS_FILE, AppJson.encodeToString(BackupEnvelope.serializer(), envelope))
                recordsPushedFile = true
            }
            if (merge.tombstonesChanged || (remoteDeletedText.isNullOrBlank() && merge.mergedDeleted.isNotEmpty())) {
                val doc = DeletedEnvelope(
                    kind = SyncLogic.KIND_DELETED,
                    updatedAt = RecordEngine.nowIso(),
                    deleted = merge.mergedDeleted,
                )
                remote.putText(SyncLogic.DELETED_FILE, AppJson.encodeToString(DeletedEnvelope.serializer(), doc))
                deletedPushedFile = true
            }
        }
        var action = "跳过"
        var applySettings: SyncableSettings? = null
        var appliedAt: String? = null
        if (config.syncSettings) {
            val remoteDoc = parseSettings(remote.getText(SyncLogic.SETTINGS_FILE))
            val resolution = SyncLogic.resolveSettings(localSettings, localSettingsUpdatedAt, remoteDoc, RecordEngine.nowIso())
            action = resolution.action
            if (resolution.applyRemote != null) {
                applySettings = resolution.applyRemote.settings
                appliedAt = resolution.applyRemote.updatedAt
            } else if (resolution.pushDoc != null) {
                remote.putText(SyncLogic.SETTINGS_FILE, AppJson.encodeToString(SyncSettingsDoc.serializer(), resolution.pushDoc))
            }
        }
        val parts = mutableListOf<String>()
        if (config.syncRecords) {
            parts += "病历：拉取新增 $pulledNew、更新 $pulledUpdated；上传新增 $pushedNew、更新 $pushedUpdated" +
                if (recordsPushedFile) "（已写入远端）" else "（远端已是最新）"
            if (deletedApplied > 0 || remoteDeletedRemoved > 0 || deletedPushedFile) {
                parts += "删除状态：清理本地 $deletedApplied、清理云端 $remoteDeletedRemoved" +
                    if (deletedPushedFile) "（删除记录已写入云端）" else ""
            }
        }
        if (config.syncSettings) parts += "设置：$action"
        var mergedAiUsage: AiUsageDoc? = null
        var aiUsagePushed = false
        if (config.syncAiUsage && localAiUsage != null) {
            val remoteUsageText = remote.getText(SyncLogic.AI_USAGE_FILE)
            val remoteUsage = parseAiUsage(remoteUsageText)
            val mergedUsage = AiUsage.mergeForSync(localAiUsage, remoteUsage.devices, RecordEngine.nowIso())
            mergedAiUsage = mergedUsage
            val remoteMap = remoteUsage.devices.filter { it.id.isNotBlank() }.associateBy { it.id }
            if (remoteUsageText.isNullOrBlank() || remoteMap != mergedUsage.devices) {
                val envelope = AiUsageSyncEnvelope(
                    kind = AiUsage.KIND_AI_USAGE,
                    updatedAt = RecordEngine.nowIso(),
                    devices = mergedUsage.devices.values.sortedBy { it.id },
                )
                remote.putText(SyncLogic.AI_USAGE_FILE, AppJson.encodeToString(AiUsageSyncEnvelope.serializer(), envelope))
                aiUsagePushed = true
            }
            parts += "AI 用量：汇总 ${mergedUsage.devices.size} 台设备" +
                if (aiUsagePushed) "（已写入云端）" else "（云端已是最新）"
        }
        return SyncRunResult(
            outcome = SyncOutcome(
                ok = true,
                message = "同步完成 · " + parts.joinToString("；"),
                pulledNew = pulledNew,
                pulledUpdated = pulledUpdated,
                pushedNew = pushedNew,
                pushedUpdated = pushedUpdated,
                deletedApplied = deletedApplied,
                remoteDeletedRemoved = remoteDeletedRemoved,
                settingsAction = action,
            ),
            mergedRecords = merged,
            mergedDeleted = mergedDeleted,
            appliedSettings = applySettings,
            appliedSettingsUpdatedAt = appliedAt,
            mergedAiUsage = mergedAiUsage,
        )
    }
    // -------------------------------------------------- online record management

    data class OnlineLoadResult(
        val remoteRecords: List<CaseRecord>,
        val remoteDeleted: List<DeletedRecord>,
        val diff: OnlineDiff,
    )

    data class OnlineOperationResult(
        val localRecords: List<CaseRecord>? = null,
        val localDeleted: List<DeletedRecord>? = null,
        val remoteRecords: List<CaseRecord> = emptyList(),
        val remoteDeleted: List<DeletedRecord> = emptyList(),
        val diff: OnlineDiff = OnlineDiff(),
        val message: String = "",
    )

    private fun encodeBackup(records: List<CaseRecord>): String =
        AppJson.encodeToString(BackupEnvelope.serializer(), BackupEnvelope(records = records, exportedAt = RecordEngine.nowIso()))

    private fun encodeDeletedDoc(deleted: List<DeletedRecord>): String =
        AppJson.encodeToString(
            DeletedEnvelope.serializer(),
            DeletedEnvelope(kind = SyncLogic.KIND_DELETED, updatedAt = RecordEngine.nowIso(), deleted = deleted),
        )

    private fun requireOnlineClient(config: SyncConfig, secrets: SyncSecrets): RemoteSyncClient {
        if (config.provider != "webdav" && config.provider != "s3") {
            throw SyncException("请先在同步与备份中选择并保存同步方式（WebDAV 或 S3）")
        }
        return RemoteSyncClient(config, secrets)
    }

    fun loadOnline(
        config: SyncConfig,
        secrets: SyncSecrets,
        localRecords: List<CaseRecord>,
        localDeleted: List<DeletedRecord>,
    ): OnlineLoadResult {
        val remote = requireOnlineClient(config, secrets)
        val remoteRecords = parseRecords(remote.getText(SyncLogic.RECORDS_FILE))
        val remoteDeleted = parseDeleted(remote.getText(SyncLogic.DELETED_FILE))
        return OnlineLoadResult(
            remoteRecords = remoteRecords,
            remoteDeleted = remoteDeleted,
            diff = OnlineRecordsLogic.compare(localRecords, remoteRecords, localDeleted, remoteDeleted),
        )
    }

    fun uploadOnlineRecord(
        config: SyncConfig,
        secrets: SyncSecrets,
        localRecords: List<CaseRecord>,
        localDeleted: List<DeletedRecord>,
        recordId: String,
    ): OnlineOperationResult {
        val record = localRecords.firstOrNull { it.id == recordId }
            ?: throw SyncException("本机未找到该病历，无法上传")
        val remote = requireOnlineClient(config, secrets)
        val remoteRecords = parseRecords(remote.getText(SyncLogic.RECORDS_FILE))
        val remoteDeletedText = remote.getText(SyncLogic.DELETED_FILE)
        val remoteDeleted = parseDeleted(remoteDeletedText)
        val uploaded = OnlineRecordsLogic.uploadRecord(remoteRecords, remoteDeleted, record)
        remote.putText(SyncLogic.RECORDS_FILE, encodeBackup(uploaded.records))
        if (uploaded.deleted != remoteDeleted || (remoteDeletedText.isNullOrBlank() && uploaded.deleted.isNotEmpty())) {
            remote.putText(SyncLogic.DELETED_FILE, encodeDeletedDoc(uploaded.deleted))
        }
        val newLocalDeleted = localDeleted.filter { it.id != recordId }
        return OnlineOperationResult(
            localRecords = null,
            localDeleted = newLocalDeleted,
            remoteRecords = uploaded.records,
            remoteDeleted = uploaded.deleted,
            diff = OnlineRecordsLogic.compare(localRecords, uploaded.records, newLocalDeleted, uploaded.deleted),
            message = "已上传病历到云端存档",
        )
    }

    fun pullOnlineRecord(
        config: SyncConfig,
        secrets: SyncSecrets,
        localRecords: List<CaseRecord>,
        localDeleted: List<DeletedRecord>,
        recordId: String,
    ): OnlineOperationResult {
        val remote = requireOnlineClient(config, secrets)
        val remoteRecords = parseRecords(remote.getText(SyncLogic.RECORDS_FILE))
        val remoteDeleted = parseDeleted(remote.getText(SyncLogic.DELETED_FILE))
        val cloud = OnlineRecordsLogic.findActiveRemoteRecord(remoteRecords, remoteDeleted, recordId)
            ?: throw SyncException("云端未找到该病历（可能已被删除），请刷新在线列表")
        val pulled = OnlineRecordsLogic.pullRecord(localRecords, localDeleted, cloud)
        return OnlineOperationResult(
            localRecords = pulled.records,
            localDeleted = pulled.deleted,
            remoteRecords = remoteRecords,
            remoteDeleted = remoteDeleted,
            diff = OnlineRecordsLogic.compare(pulled.records, remoteRecords, pulled.deleted, remoteDeleted),
            message = "已从云端拉取病历到本机",
        )
    }

    fun deleteOnlineRecord(
        config: SyncConfig,
        secrets: SyncSecrets,
        localRecords: List<CaseRecord>,
        localDeleted: List<DeletedRecord>,
        recordId: String,
        nowIso: String = RecordEngine.nowIso(),
    ): OnlineOperationResult {
        val remote = requireOnlineClient(config, secrets)
        val remoteRecords = parseRecords(remote.getText(SyncLogic.RECORDS_FILE))
        val remoteDeleted = parseDeleted(remote.getText(SyncLogic.DELETED_FILE))
        val deleted = OnlineRecordsLogic.deleteRecord(localRecords, remoteRecords, localDeleted, remoteDeleted, recordId, nowIso)
        // Write the tombstone first, then remove the record, so other devices cannot resurrect it mid-way.
        remote.putText(SyncLogic.DELETED_FILE, encodeDeletedDoc(deleted.remoteDeleted))
        remote.putText(SyncLogic.RECORDS_FILE, encodeBackup(deleted.remoteRecords))
        return OnlineOperationResult(
            localRecords = deleted.localRecords,
            localDeleted = deleted.localDeleted,
            remoteRecords = deleted.remoteRecords,
            remoteDeleted = deleted.remoteDeleted,
            diff = OnlineRecordsLogic.compare(deleted.localRecords, deleted.remoteRecords, deleted.localDeleted, deleted.remoteDeleted),
            message = "已删除该病历（本机与云端均已清理，并写入删除记录）",
        )
    }

}
