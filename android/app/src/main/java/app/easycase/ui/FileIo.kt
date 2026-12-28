package app.easycase.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import app.easycase.core.AppLog
import java.io.File

/** SAF/clipboard/share/downloads helpers. Files are only written where the user explicitly chooses. */
object FileIo {
    const val MAX_IMPORT_BYTES = 8 * 1024 * 1024

    /**
     * Saves an exported PDF/PNG without any storage permission:
     * Android 10+ uses MediaStore Downloads/EasyCase; older versions use the app's external Downloads folder.
     */
    fun saveToDownloads(context: Context, displayName: String, mimeType: String, bytes: ByteArray): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/EasyCase")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法在“下载”中创建文件")
            try {
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: throw IllegalStateException("无法写入下载文件")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                AppLog.action("file_save_downloads", "mime=$mimeType bytes=${bytes.size} target=Downloads/EasyCase")
                return "下载/EasyCase/$displayName"
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "EasyCase").apply { mkdirs() }
        val file = File(dir, displayName)
        file.writeBytes(bytes)
        AppLog.action("file_save_downloads", "mime=$mimeType bytes=${bytes.size} target=app-external-downloads")
        return file.absolutePath
    }

    fun readText(context: Context, uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("无法读取所选文件")
        if (bytes.size > MAX_IMPORT_BYTES) throw IllegalArgumentException("文件过大（超过 8 MB），请确认是否为备份文件")
        AppLog.info("FileIo", "read text bytes=${bytes.size}")
        return String(bytes, Charsets.UTF_8).removePrefix("﻿")
    }

    fun writeText(context: Context, uri: Uri, text: String): Boolean = try {
        val bytes = text.toByteArray(Charsets.UTF_8)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
        AppLog.info("FileIo", "write text bytes=${bytes.size}")
        true
    } catch (e: Exception) {
        AppLog.error("FileIo", "write text failed chars=${text.length}", e)
        false
    }

    fun copyText(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun shareText(context: Context, title: String, text: String) {
        AppLog.action("share_text", "chars=${text.length}")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, title))
    }

    /** Writes the image into app-private files/share and opens the system share sheet. */
    fun shareImage(context: Context, title: String, fileName: String, bytes: ByteArray) {
        AppLog.action("share_image", "bytes=${bytes.size}")
        val dir = File(context.filesDir, "share").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "标准病历", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
