package app.easycase.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** Prepared local document (image or PDF) ready for preview/OCR/AI processing. */
data class PreparedDocument(
    val kind: String, // image | pdf
    val mime: String,
    val name: String,
    val bytes: ByteArray,
    val jpegPages: List<ByteArray>,
    val pageCount: Int,
    val renderedPages: Int,
)

/**
 * Reads picked files once into memory so provider/content URIs never expire mid-request,
 * and converts PNG/JPG/PDF pages into compact JPEGs for offline/online OCR.
 */
object DocumentSupport {
    const val MAX_FILE_BYTES = 50 * 1024 * 1024
    const val MAX_PDF_PAGES = 10
    const val MAX_IMAGE_SIDE = 1600

    fun fileName(context: Context, uri: Uri): String {
        val fromQuery = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
        if (!fromQuery.isNullOrBlank()) return fromQuery
        val last = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        return last.ifBlank { "document" }
    }

    fun readBytes(context: Context, uri: Uri, maxBytes: Int = MAX_FILE_BYTES): ByteArray {
        val resolver = context.contentResolver
        val stream = try {
            resolver.openInputStream(uri)
        } catch (e: Exception) {
            throw AiException("无法读取图片或文件：${e.message ?: "系统未返回可读取的数据"}，请重新选择或拍摄。")
        } ?: throw AiException("无法读取图片或文件：未获得可读取的数据，请重新选择或拍摄。")
        return try {
            stream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        throw AiException("文件过大（超过 ${maxBytes / 1024 / 1024} MB），请压缩图片或拆分 PDF 后重试。")
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (e: AiException) {
            throw e
        } catch (e: Exception) {
            throw AiException("无法读取图片或文件：${e.message ?: e.javaClass.simpleName}，请重新选择或拍摄。")
        }
    }

    fun detectKind(bytes: ByteArray, name: String, mime: String): String {
        if (bytes.size >= 4 && bytes[0] == 0x25.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x44.toByte() && bytes[3] == 0x46.toByte()) {
            return "pdf"
        }
        if (bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) {
            return "image"
        }
        if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
            return "image"
        }
        val lowerName = name.lowercase()
        val lowerMime = mime.lowercase()
        if (lowerMime == "application/pdf" || lowerName.endsWith(".pdf")) return "pdf"
        if (lowerMime.startsWith("image/") || lowerName.endsWith(".png") || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) return "image"
        throw AiException("不支持的文件类型：仅支持 PNG、JPG 图片或 PDF 文件。")
    }

    fun mimeFor(kind: String, bytes: ByteArray): String = when {
        kind == "pdf" -> "application/pdf"
        bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
        else -> "image/jpeg"
    }

    fun prepare(context: Context, uri: Uri, maxSide: Int = MAX_IMAGE_SIDE, maxPdfPages: Int = MAX_PDF_PAGES): PreparedDocument {
        val name = fileName(context, uri)
        val mimeHint = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        val bytes = readBytes(context, uri)
        return prepareBytes(context, name, mimeHint, bytes, maxSide, maxPdfPages)
    }

    fun prepareBytes(
        context: Context,
        name: String,
        mimeHint: String,
        bytes: ByteArray,
        maxSide: Int = MAX_IMAGE_SIDE,
        maxPdfPages: Int = MAX_PDF_PAGES,
    ): PreparedDocument {
        val kind = detectKind(bytes, name, mimeHint)
        val mime = mimeFor(kind, bytes)
        return if (kind == "pdf") {
            val (pages, total) = pdfJpegPages(context, bytes, maxSide, maxPdfPages)
            if (pages.isEmpty()) throw AiException("PDF 没有可解析的页面，请确认文件完整。")
            PreparedDocument(kind, mime, name, bytes, pages, total, pages.size)
        } else {
            val jpeg = imageJpeg(bytes, maxSide)
            PreparedDocument(kind, mime, name, bytes, listOf(jpeg), 1, 1)
        }
    }

    /** Decodes a PNG/JPG (bytes already read) and re-encodes it as a compact white-backed JPEG. */
    fun imageJpeg(bytes: ByteArray, maxSide: Int = MAX_IMAGE_SIDE): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw AiException("无法解析图片格式，请选择有效的 PNG / JPG 图片。")
        }
        var sample = 1
        while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) sample *= 2
        val rawDecoded = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull() ?: throw AiException("无法读取图片，请重新选择或拍摄。")
        // Respect JPEG/PNG EXIF orientation (gallery/camera photos are often stored rotated).
        val decoded = try {
            val orientation = ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (degrees == 0f) rawDecoded else {
                val matrix = Matrix().apply { postRotate(degrees) }
                val rotated = Bitmap.createBitmap(rawDecoded, 0, 0, rawDecoded.width, rawDecoded.height, matrix, true)
                if (rotated !== rawDecoded) rawDecoded.recycle()
                rotated
            }
        } catch (_: Exception) {
            rawDecoded
        }
        val maxDim = maxOf(decoded.width, decoded.height)
        val scaled = if (maxDim > maxSide) {
            val scale = maxSide.toFloat() / maxDim
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else decoded
        val whiteBacked = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(whiteBacked)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(scaled, 0f, 0f, null)
        if (scaled !== decoded) scaled.recycle()
        if (whiteBacked !== decoded) decoded.recycle()
        val out = ByteArrayOutputStream()
        whiteBacked.compress(Bitmap.CompressFormat.JPEG, 88, out)
        whiteBacked.recycle()
        return out.toByteArray()
    }

    /** Renders PDF pages to JPEGs using Android's built-in PdfRenderer (blocking; call on IO). */
    fun pdfJpegPages(context: Context, bytes: ByteArray, maxSide: Int = MAX_IMAGE_SIDE, maxPages: Int = MAX_PDF_PAGES): Pair<List<ByteArray>, Int> {
        val file = File(context.cacheDir, "doc_${System.currentTimeMillis()}.pdf")
        try {
            file.writeBytes(bytes)
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                val renderer = try { PdfRenderer(pfd) } catch (e: Exception) {
                    throw AiException("无法打开 PDF 文件（可能已加密或格式损坏），请重新选择。")
                }
                try {
                    val total = renderer.pageCount
                    if (total <= 0) throw AiException("PDF 没有页面，请确认文件完整。")
                    val count = minOf(total, maxPages)
                    val pages = ArrayList<ByteArray>(count)
                    for (index in 0 until count) {
                        val page = renderer.openPage(index)
                        try {
                            val scale = minOf(maxSide.toFloat() / page.width.coerceAtLeast(1), maxSide.toFloat() / page.height.coerceAtLeast(1))
                                .coerceIn(0.2f, 3.0f)
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)
                            val matrix = Matrix().apply { setScale(scale, scale) }
                            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val out = ByteArrayOutputStream()
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                            bitmap.recycle()
                            pages.add(out.toByteArray())
                        } finally {
                            page.close()
                        }
                    }
                    return pages to total
                } finally {
                    runCatching { renderer.close() }
                }
            } finally {
                runCatching { pfd.close() }
            }
        } catch (e: AiException) {
            throw e
        } catch (e: Exception) {
            throw AiException("解析 PDF 失败：${e.message ?: e.javaClass.simpleName}，请重新选择。")
        } finally {
            runCatching { file.delete() }
        }
    }
}
