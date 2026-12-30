package app.easycase.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.easycase.data.AppJson
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

@Serializable
data class UpdateDownloadDto(
    val url: String = "",
    val sha256: String = "",
    val md5: String = "",
    val size: Long = 0,
    val label: String = "",
)

@Serializable
data class UpdateCheckDto(
    val ok: Boolean = false,
    val channel: String = "",
    val updateAvailable: Boolean = false,
    val latestVersion: String = "",
    val latestBuild: Long = 0,
    val forceUpdate: Boolean = false,
    val minSupportedVersion: String = "",
    val releaseDate: String = "",
    val notes: String = "",
    val download: UpdateDownloadDto? = null,
    val downloads: List<UpdateDownloadDto> = emptyList(),
) {
    val latestDisplay: String get() = if (latestBuild > 0) "$latestVersion($latestBuild)" else latestVersion
}

/** Release-Pages update check + download + verification + APK install. */
object UpdateClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Picks the download mirror for the user's source preference: auto | s3 | github. */
    fun selectDownload(info: UpdateCheckDto, source: String): UpdateDownloadDto? {
        val list = if (info.downloads.isNotEmpty()) info.downloads else listOfNotNull(info.download)
        if (list.isEmpty()) return info.download
        val preferred = when (source) {
            "s3" -> list.firstOrNull { it.url.contains("bitiful", ignoreCase = true) || it.url.contains("s3.", ignoreCase = true) }
            "github" -> list.firstOrNull { it.url.contains("github", ignoreCase = true) }
            else -> null
        }
        return preferred ?: info.download ?: list.firstOrNull()
    }

    fun check(channel: String, currentVersion: String = AppVersion.name, currentBuild: Long = AppVersion.buildNumber): UpdateCheckDto {
        val ch = if (channel == "beta") "beta" else "stable"
        val url = "${AppVersion.RELEASE_BASE}/api/v1/check?app=${AppVersion.APP_ID}&platform=android" +
            "&channel=$ch&currentVersion=${Uri.encode(currentVersion)}&currentBuild=$currentBuild"
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("更新服务返回 HTTP ${response.code}")
            return AppJson.decodeFromString(UpdateCheckDto.serializer(), text)
        }
    }

    fun download(
        url: String,
        expectedSha256: String,
        targetDir: File,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File {
        targetDir.mkdirs()
        val name = url.substringBefore('?').substringAfterLast('/').ifBlank { "easycase-update.zip" }
        val target = File(targetDir, name)
        val request = Request.Builder().url(url).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("下载失败：HTTP ${response.code}")
            val total = response.body?.contentLength() ?: 0L
            var downloaded = 0L
            var last = 0L
            response.body?.byteStream()?.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - last >= 512 * 1024 || (total > 0 && downloaded >= total)) {
                            last = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
            onProgress(downloaded, if (total > 0) total else downloaded)
        }
        if (expectedSha256.isNotBlank() && !expectedSha256.equals(sha256(target), ignoreCase = true)) {
            target.delete()
            throw IllegalStateException("安装包校验失败（SHA-256 不一致），已删除下载文件")
        }
        return target
    }

    /** Bitiful S3 forbids direct .apk downloads, so Android packages are published as ZIP containing the APK. */
    fun extractApk(downloaded: File, targetDir: File): File {
        if (downloaded.extension.equals("apk", ignoreCase = true)) return downloaded
        targetDir.mkdirs()
        ZipInputStream(downloaded.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                    val out = File(targetDir, File(entry.name).name)
                    FileOutputStream(out).use { output -> zip.copyTo(output) }
                    return out
                }
            }
        }
        throw IllegalStateException("更新包中没有找到 APK")
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
