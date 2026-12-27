package app.easycase.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.easycase.data.AiSettings
import app.easycase.data.AppJson
import app.easycase.data.CaseRecord
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts the AI API key with an Android Keystore AES-GCM key (never stored in plain text). */
class SecretBox {
    private val alias = "easycase_ai_key_v1"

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

    fun saveSettings(settings: AiSettings) {
        prefs.edit()
            .putString("ai.presetId", settings.presetId)
            .putString("ai.baseUrl", settings.baseUrl.trim())
            .putString("ai.model", settings.model.trim())
            .putFloat("ai.temperature", settings.temperature.toFloat())
            .apply()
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

    fun loadUpdateChannel(): String = prefs.getString("update.channel", "stable") ?: "stable"

    fun saveUpdateChannel(channel: String) {
        prefs.edit().putString("update.channel", if (channel == "beta") "beta" else "stable").apply()
    }

    fun loadAutoCheck(): Boolean = prefs.getBoolean("update.autoCheck", true)

    fun saveAutoCheck(enabled: Boolean) {
        prefs.edit().putBoolean("update.autoCheck", enabled).apply()
    }
}
