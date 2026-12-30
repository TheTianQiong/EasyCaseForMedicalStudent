package app.easycase.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.easycase.data.AiSettings
import app.easycase.data.AppJson
import app.easycase.data.CaseRecord
import app.easycase.data.ProviderProfile
import app.easycase.data.DeletedRecord
import app.easycase.data.SectionDef
import app.easycase.data.SyncConfig
import app.easycase.data.SyncSecrets
import app.easycase.data.SyncableSettings
import app.easycase.data.ToolSettings
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts secrets (AI API key, sync credentials) with Android Keystore AES-GCM keys. */
class SecretBox(private val alias: String = "easycase_ai_key_v1") {

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        return try {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, 12)
            val body = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }
}

/** Local, app-private persistence. Case files never leave the device unless the user exports them. */
class LocalStore(context: Context) {
    private val dir = File(context.filesDir, "easycase").apply { mkdirs() }
    private val casesFile = File(dir, "cases.json")
    private val prefs = context.getSharedPreferences("easycase_settings", Context.MODE_PRIVATE)
    private val secret = SecretBox()
    private val syncSecretBox = SecretBox("easycase_sync_v1")
    private val ocrSecretBox = SecretBox("easycase_ocr_key_v1")
    private val voiceSecretBox = SecretBox("easycase_voice_key_v1")
    private val providerSecretBox = SecretBox("easycase_provider_keys_v1")

    fun loadCases(): List<CaseRecord> {
        if (!casesFile.exists()) return emptyList()
        return try {
            AppJson.decodeFromString(ListSerializer(CaseRecord.serializer()), casesFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            // Keep a copy of a corrupt file for manual recovery instead of deleting it.
            try {
                casesFile.copyTo(File(dir, "cases.corrupt-${System.currentTimeMillis()}.json"), overwrite = true)
            } catch (_: Exception) {
            }
            emptyList()
        }
    }

    fun saveCases(records: List<CaseRecord>) {
        dir.mkdirs()
        val json = AppJson.encodeToString(ListSerializer(CaseRecord.serializer()), records)
        val tmp = File(dir, "cases.json.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(casesFile)) {
            casesFile.writeText(json, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun loadSettings(): AiSettings = AiSettings(
        presetId = prefs.getString("ai.presetId", "deepseek") ?: "deepseek",
        baseUrl = prefs.getString("ai.baseUrl", "https://api.deepseek.com/v1") ?: "https://api.deepseek.com/v1",
        model = prefs.getString("ai.model", "deepseek-chat") ?: "deepseek-chat",
        temperature = prefs.getFloat("ai.temperature", 0.2f).toDouble(),
    )

    fun saveSettings(settings: AiSettings, markChanged: Boolean = true) {
        val editor = prefs.edit()
            .putString("ai.presetId", settings.presetId)
            .putString("ai.baseUrl", settings.baseUrl.trim())
            .putString("ai.model", settings.model.trim())
            .putFloat("ai.temperature", settings.temperature.toFloat())
        if (markChanged) editor.putString(KEY_SETTINGS_UPDATED_AT, RecordEngine.nowIso())
        editor.apply()
    }

    fun loadApiKey(): String = secret.decrypt(prefs.getString("ai.apiKeyEnc", "") ?: "")

    fun saveApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove("ai.apiKeyEnc").apply()
        } else {
            prefs.edit().putString("ai.apiKeyEnc", secret.encrypt(trimmed)).apply()
        }
    }

    // ------------------------------------------- online OCR / voice input

    fun loadOcrSettings(): ToolSettings = ToolSettings(
        presetId = prefs.getString("ocr.presetId", "bailian-ocr") ?: "bailian-ocr",
        baseUrl = prefs.getString("ocr.baseUrl", "https://dashscope.aliyuncs.com/compatible-mode/v1") ?: "",
        model = prefs.getString("ocr.model", "qwen-vl-ocr-latest") ?: "",
        promptMode = prefs.getString("ocr.promptMode", "auto") ?: "auto",
    )

    fun saveOcrSettings(settings: ToolSettings, key: String?) {
        val editor = prefs.edit()
            .putString("ocr.presetId", settings.presetId)
            .putString("ocr.baseUrl", settings.baseUrl.trim())
            .putString("ocr.model", settings.model.trim())
            .putString("ocr.promptMode", settings.promptMode.ifBlank { "auto" })
        if (key != null) {
            val trimmed = key.trim()
            if (trimmed.isEmpty()) editor.remove("ocr.apiKeyEnc") else editor.putString("ocr.apiKeyEnc", ocrSecretBox.encrypt(trimmed))
        }
        editor.apply()
    }

    fun loadOcrApiKey(): String = ocrSecretBox.decrypt(prefs.getString("ocr.apiKeyEnc", "") ?: "")

    fun saveOcrApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) prefs.edit().remove("ocr.apiKeyEnc").apply()
        else prefs.edit().putString("ocr.apiKeyEnc", ocrSecretBox.encrypt(trimmed)).apply()
    }

    fun loadVoiceSettings(): ToolSettings = ToolSettings(
        presetId = prefs.getString("voice.presetId", "system") ?: "system",
        baseUrl = prefs.getString("voice.baseUrl", "https://api.siliconflow.cn/v1") ?: "",
        model = prefs.getString("voice.model", "FunAudioLLM/SenseVoiceSmall") ?: "",
    )

    fun saveVoiceSettings(settings: ToolSettings, key: String?) {
        val editor = prefs.edit()
            .putString("voice.presetId", settings.presetId)
            .putString("voice.baseUrl", settings.baseUrl.trim())
            .putString("voice.model", settings.model.trim())
        if (key != null) {
            val trimmed = key.trim()
            if (trimmed.isEmpty()) editor.remove("voice.apiKeyEnc") else editor.putString("voice.apiKeyEnc", voiceSecretBox.encrypt(trimmed))
        }
        editor.apply()
    }

    fun loadVoiceApiKey(): String = voiceSecretBox.decrypt(prefs.getString("voice.apiKeyEnc", "") ?: "")

    fun saveVoiceApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) prefs.edit().remove("voice.apiKeyEnc").apply()
        else prefs.edit().putString("voice.apiKeyEnc", voiceSecretBox.encrypt(trimmed)).apply()
    }

    // ------------------------------------------- reusable provider profiles

    fun loadProviderProfiles(category: String): List<ProviderProfile> {
        val raw = prefs.getString("providers.$category.profiles", null) ?: return emptyList()
        return runCatching {
            AppJson.decodeFromString(ListSerializer(ProviderProfile.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    fun saveProviderProfiles(category: String, profiles: List<ProviderProfile>) {
        prefs.edit()
            .putString("providers.$category.profiles", AppJson.encodeToString(ListSerializer(ProviderProfile.serializer()), profiles))
            .putString(KEY_SETTINGS_UPDATED_AT, RecordEngine.nowIso())
            .apply()
    }

    fun loadActiveProviderId(category: String): String = prefs.getString("providers.$category.active", "") ?: ""

    fun saveActiveProviderId(category: String, id: String) {
        prefs.edit().putString("providers.$category.active", id).apply()
    }

    fun loadProviderKey(category: String, profileId: String): String =
        providerSecretBox.decrypt(prefs.getString("providers.$category.key.$profileId", "") ?: "")

    fun saveProviderKey(category: String, profileId: String, key: String) {
        val trimmed = key.trim()
        val editor = prefs.edit()
        if (trimmed.isEmpty()) editor.remove("providers.$category.key.$profileId")
        else {
            val enc = providerSecretBox.encrypt(trimmed)
            if (enc.isNotEmpty()) editor.putString("providers.$category.key.$profileId", enc)
        }
        editor.apply()
    }

    fun deleteProviderKey(category: String, profileId: String) {
        prefs.edit().remove("providers.$category.key.$profileId").apply()
    }

    // --------------------------------------------- record exam attachments

    private fun attachmentDir(recordId: String): File =
        File(File(dir, "attachments"), recordId.replace(Regex("[^A-Za-z0-9_.-]"), "_")).apply { mkdirs() }

    fun saveAttachmentFile(recordId: String, storedName: String, bytes: ByteArray): File {
        val safe = storedName.substringAfterLast('/').substringAfterLast(File.separatorChar)
        val file = File(attachmentDir(recordId), safe)
        file.writeBytes(bytes)
        return file
    }

    fun loadAttachmentFile(recordId: String, storedName: String): File? {
        val safe = storedName.substringAfterLast('/').substringAfterLast(File.separatorChar)
        if (safe.isBlank()) return null
        val file = File(attachmentDir(recordId), safe)
        return if (file.isFile && file.length() > 0) file else null
    }

    fun deleteAttachmentFile(recordId: String, storedName: String) {
        val safe = storedName.substringAfterLast('/').substringAfterLast(File.separatorChar)
        if (safe.isNotBlank()) runCatching { File(attachmentDir(recordId), safe).delete() }
    }

    fun deleteAttachmentDir(recordId: String) {
        runCatching { attachmentDir(recordId).deleteRecursively() }
    }

    fun loadUpdateChannel(): String = prefs.getString("update.channel", "stable") ?: "stable"

    fun saveUpdateChannel(channel: String) {
        prefs.edit()
            .putString("update.channel", if (channel == "beta") "beta" else "stable")
            .putString(KEY_SETTINGS_UPDATED_AT, RecordEngine.nowIso())
            .apply()
    }

    fun loadUpdateSource(): String {
        val v = prefs.getString("update.source", "auto") ?: "auto"
        return if (v == "s3" || v == "github") v else "auto"
    }

    fun saveUpdateSource(source: String) {
        val v = if (source == "s3" || source == "github") source else "auto"
        prefs.edit()
            .putString("update.source", v)
            .putString(KEY_SETTINGS_UPDATED_AT, RecordEngine.nowIso())
            .apply()
    }

    fun loadAutoCheck(): Boolean = prefs.getBoolean("update.autoCheck", true)

    fun saveAutoCheck(enabled: Boolean) {
        prefs.edit()
            .putBoolean("update.autoCheck", enabled)
            .putString(KEY_SETTINGS_UPDATED_AT, RecordEngine.nowIso())
            .apply()
    }

    // ----------------------------------------------------------- appearance

    fun loadThemeMode(): String {
        val value = prefs.getString("theme.mode", "system") ?: "system"
        return if (value == "light" || value == "dark") value else "system"
    }

    fun saveThemeMode(mode: String) {
        prefs.edit()
            .putString("theme.mode", if (mode == "light" || mode == "dark") mode else "system")
            .putString(KEY_SETTINGS_UPDATED_AT, RecordEngine.nowIso())
            .apply()
    }

    fun loadThemeColor(): String = prefs.getString("theme.color", "teal") ?: "teal"

    fun saveThemeColor(colorId: String) {
        prefs.edit()
            .putString("theme.color", colorId)
            .putString(KEY_SETTINGS_UPDATED_AT, RecordEngine.nowIso())
            .apply()
    }

    /** Collapsed/unselected record-page navigation opacity (Android local appearance setting). */
    fun loadNavRailOpacity(): Float = prefs.getFloat("nav.railOpacity", 0.55f).coerceIn(0.15f, 1f)

    fun saveNavRailOpacity(value: Float) {
        prefs.edit().putFloat("nav.railOpacity", value.coerceIn(0.15f, 1f)).apply()
    }

    fun loadNavRailStyle(): String = AppearanceOptions.normalizeNavStyle(prefs.getString("nav.style", AppearanceOptions.NAV_STYLE_STRIP))

    fun saveNavRailStyle(style: String) {
        prefs.edit().putString("nav.style", AppearanceOptions.normalizeNavStyle(style)).apply()
    }

    fun loadNavFloatX(): Float = prefs.getFloat("nav.floatX", 1f).coerceIn(0f, 1f)

    fun loadNavFloatY(): Float = prefs.getFloat("nav.floatY", 0.5f).coerceIn(0f, 1f)

    fun saveNavFloatingPosition(x: Float, y: Float) {
        prefs.edit()
            .putFloat("nav.floatX", x.coerceIn(0f, 1f))
            .putFloat("nav.floatY", y.coerceIn(0f, 1f))
            .apply()
    }

    fun loadPureBlackMode(): String = AppearanceOptions.normalizePureBlackMode(prefs.getString("appearance.pureBlack", AppearanceOptions.PURE_BLACK_AUTO))

    fun savePureBlackMode(mode: String) {
        prefs.edit().putString("appearance.pureBlack", AppearanceOptions.normalizePureBlackMode(mode)).apply()
    }

    fun loadGlassStyle(): String = AppearanceOptions.normalizeGlass(prefs.getString("appearance.glass", AppearanceOptions.GLASS_CLASSIC))

    fun saveGlassStyle(style: String) {
        prefs.edit().putString("appearance.glass", AppearanceOptions.normalizeGlass(style)).apply()
    }

    fun loadAnimationsEnabled(): Boolean = prefs.getBoolean("appearance.animations", true)

    fun saveAnimationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("appearance.animations", enabled).apply()
    }

    // ---------------------------------------------------------- developer mode

    fun loadDeveloperMode(): Boolean = prefs.getBoolean("dev.mode", false)

    fun saveDeveloperMode(enabled: Boolean) {
        prefs.edit().putBoolean("dev.mode", enabled).apply()
    }

    // ---------------------------------------------------------------- terms

    /** Version string of the terms the user accepted, or "" if not yet accepted. */
    fun loadAcceptedTermsVersion(): String = prefs.getString("terms.acceptedVersion", "") ?: ""

    fun saveAcceptedTermsVersion(version: String) {
        prefs.edit().putString("terms.acceptedVersion", version).apply()
    }

    // ----------------------------------------------------------------- sync

    fun loadSyncConfig(): SyncConfig = try {
        val raw = prefs.getString("sync.config", "") ?: ""
        if (raw.isBlank()) SyncConfig() else AppJson.decodeFromString(SyncConfig.serializer(), raw)
    } catch (_: Exception) {
        SyncConfig()
    }

    fun saveSyncConfig(config: SyncConfig) {
        prefs.edit().putString("sync.config", AppJson.encodeToString(SyncConfig.serializer(), config)).apply()
    }

    fun loadSyncSecrets(): SyncSecrets = try {
        val plain = syncSecretBox.decrypt(prefs.getString("sync.secretsEnc", "") ?: "")
        if (plain.isBlank()) SyncSecrets() else AppJson.decodeFromString(SyncSecrets.serializer(), plain)
    } catch (_: Exception) {
        SyncSecrets()
    }

    fun saveSyncSecrets(secrets: SyncSecrets) {
        val raw = AppJson.encodeToString(SyncSecrets.serializer(), secrets)
        prefs.edit().putString("sync.secretsEnc", syncSecretBox.encrypt(raw)).apply()
    }

    fun loadLastSyncAt(): String = prefs.getString("sync.lastSyncAt", "") ?: ""

    fun saveLastSync(at: String) {
        prefs.edit().putString("sync.lastSyncAt", at).apply()
    }

    fun loadSettingsUpdatedAt(): String = prefs.getString(KEY_SETTINGS_UPDATED_AT, "") ?: ""

    fun loadCustomModules(): Map<String, List<SectionDef>> = try {
        val raw = prefs.getString("catalog.customModules", "") ?: ""
        if (raw.isBlank()) emptyMap()
        else AppJson.decodeFromString(
            MapSerializer(String.serializer(), ListSerializer(SectionDef.serializer())),
            raw,
        )
    } catch (_: Exception) {
        emptyMap()
    }

    fun saveCustomModules(modules: Map<String, List<SectionDef>>) {
        val json = AppJson.encodeToString(
            MapSerializer(String.serializer(), ListSerializer(SectionDef.serializer())),
            modules,
        )
        prefs.edit().putString("catalog.customModules", json).apply()
    }

    /** Local deletion tombstones; synced as cloud deleted.json to prevent deleted records being downloaded back. */
    fun loadDeletedRecords(): List<DeletedRecord> = try {
        val raw = prefs.getString("sync.deletedRecords", "") ?: ""
        if (raw.isBlank()) emptyList()
        else AppJson.decodeFromString(ListSerializer(DeletedRecord.serializer()), raw)
    } catch (_: Exception) {
        emptyList()
    }

    fun saveDeletedRecords(list: List<DeletedRecord>) {
        val json = AppJson.encodeToString(ListSerializer(DeletedRecord.serializer()), list)
        prefs.edit().putString("sync.deletedRecords", json).apply()
    }

    /** Stable per-installation AI usage device id (random UUID, stored only on this device). */
    fun loadOrCreateAiDeviceId(): String {
        val existing = prefs.getString("ai.deviceId", "")?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val id = java.util.UUID.randomUUID().toString()
        prefs.edit().putString("ai.deviceId", id).apply()
        return id
    }

    fun loadAiUsage(): AiUsageDoc = try {
        val raw = prefs.getString("ai.usage", "") ?: ""
        if (raw.isBlank()) AiUsageDoc() else AppJson.decodeFromString(AiUsageDoc.serializer(), raw)
    } catch (_: Exception) {
        AiUsageDoc()
    }

    fun saveAiUsage(doc: AiUsageDoc) {
        val json = AppJson.encodeToString(AiUsageDoc.serializer(), doc)
        prefs.edit().putString("ai.usage", json).apply()
    }

    /** Applies settings pulled from a remote device without bumping the local change timestamp. */
    fun applySyncedSettings(s: SyncableSettings, remoteUpdatedAt: String) {
        val editor = prefs.edit()
            .putString("theme.mode", if (s.themeMode == "light" || s.themeMode == "dark") s.themeMode else "system")
            .putString("theme.color", s.themeColor)
            .putString("ai.presetId", s.aiPresetId)
            .putString("ai.baseUrl", s.aiBaseUrl.trim())
            .putString("ai.model", s.aiModel.trim())
            .putFloat("ai.temperature", s.aiTemperature.toFloat())
            .putString("update.channel", if (s.updateChannel == "beta") "beta" else "stable")
            .putBoolean("update.autoCheck", s.autoCheckUpdate)
            .putString(KEY_SETTINGS_UPDATED_AT, remoteUpdatedAt)
        editor.apply()
    }

    companion object {
        private const val KEY_SETTINGS_UPDATED_AT = "settings.updatedAt"
    }
}
