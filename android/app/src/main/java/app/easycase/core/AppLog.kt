package app.easycase.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.Log
import app.easycase.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * On-device standard logger. Writes timestamped, desensitized lines to
 * `filesDir/logs/easycase-YYYYMMDD.log`, rotates by size and keeps the newest files.
 * Logging must never crash or block the app; every file/Log call is guarded.
 */
object AppLog {
    private const val MAX_FILE_BYTES = 2L * 1024 * 1024
    private const val MAX_FILES = 7
    private const val MAX_READ_CHARS = 300_000
    private const val MAX_ERROR_CHARS = 6000

    private val lock = Any()
    @Volatile private var appContext: Context? = null
    @Volatile private var initialized = false
    @Volatile private var crashHandlerInstalled = false

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            initialized = true
            if (!crashHandlerInstalled) {
                crashHandlerInstalled = true
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                    try {
                        error(
                            "Crash",
                            "uncaught thread=${thread.name} type=${throwable.javaClass.name} msg=${throwable.message}",
                            throwable,
                        )
                    } catch (_: Throwable) {
                    }
                    previous?.uncaughtException(thread, throwable)
                }
            }
        }
        info("App", "===== EasyCase 启动 =====")
        info("App", "device ${deviceInfo(app)}")
        info("App", "app version=${AppVersion.display} versionName=${BuildConfig.VERSION_NAME} versionCode=${BuildConfig.VERSION_CODE} package=${app.packageName} debug=${BuildConfig.DEBUG}")
    }

    fun debug(tag: String, message: String) = write("DEBUG", tag, message, null, 40)
    fun info(tag: String, message: String) = write("INFO", tag, message, null, 4)
    fun warn(tag: String, message: String, throwable: Throwable? = null) = write("WARN", tag, message, throwable, 5)
    fun error(tag: String, message: String, throwable: Throwable? = null) = write("ERROR", tag, message, throwable, 6)

    /** Records a user-visible operation in a uniform `action=...` shape. */
    fun action(action: String, detail: String = "") {
        val msg = if (detail.isBlank()) "action=$action" else "action=$action $detail"
        write("INFO", "UserAction", msg, null, 4)
    }

    private fun write(level: String, tag: String, message: String, throwable: Throwable?, priority: Int) {
        try {
            var text = message
            if (throwable != null) {
                val stack = runCatching { throwable.stackTraceToString() }.getOrDefault("")
                val head = "${throwable.javaClass.name}: ${throwable.message.orEmpty()}"
                text = "$text | $head${if (stack.isNotBlank()) " | $stack" else ""}"
            }
            val safe = LogRedactor.sanitize(text, if (level == "ERROR" || level == "WARN") MAX_ERROR_CHARS else 2000)
            val now = Date()
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(now)
            val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(now)
            val thread = Thread.currentThread().name
            val line = "$stamp [$level] [$thread] [$tag] $safe"
            val ctx = appContext
            synchronized(lock) {
                if (ctx != null) {
                    val dir = File(ctx.filesDir, "logs")
                    if (!dir.exists()) dir.mkdirs()
                    var file = File(dir, "easycase-$day.log")
                    if (file.exists() && file.length() >= MAX_FILE_BYTES) {
                        val rotated = File(dir, "easycase-$day-${System.currentTimeMillis()}.log")
                        if (file.renameTo(rotated)) file = File(dir, "easycase-$day.log")
                    }
                    file.appendText(line + "\n", Charsets.UTF_8)
                    cleanup(dir)
                }
            }
            runCatching { Log.println(priority, "EasyCase/$tag", safe) }
        } catch (_: Throwable) {
            // Logging must never crash the app.
        }
    }

    private fun cleanup(dir: File) {
        try {
            val files = dir.listFiles { f -> f.isFile && f.name.startsWith("easycase-") && f.name.endsWith(".log") }
                ?.sortedByDescending { it.lastModified() } ?: return
            files.drop(MAX_FILES).forEach { runCatching { it.delete() } }
        } catch (_: Throwable) {
        }
    }

    fun logDir(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, "logs")
    }

    /** Returns the most recent log text in chronological order, capped to a safe display size. */
    fun readRecent(maxChars: Int = MAX_READ_CHARS): String {
        val dir = logDir() ?: return ""
        return try {
            val files = dir.listFiles { f -> f.isFile && f.name.startsWith("easycase-") && f.name.endsWith(".log") }
                ?.sortedBy { it.lastModified() }.orEmpty()
            val sb = StringBuilder()
            files.forEach { file ->
                runCatching { sb.append(file.readText(Charsets.UTF_8)) }
            }
            val text = sb.toString()
            if (text.length > maxChars) "…(仅显示最近 ${maxChars / 1024} KB 日志)\n" + text.takeLast(maxChars) else text
        } catch (_: Throwable) {
            ""
        }
    }

    fun exportText(): String {
        val header = buildString {
            appendLine("# EasyCase Android 运行日志")
            appendLine("# 导出时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
            appendLine("# 设备：${deviceInfo(appContext ?: return "")}")
            appendLine()
        }
        return header + readRecent()
    }

    fun clear() {
        val dir = logDir() ?: return
        try {
            dir.listFiles { f -> f.isFile && f.name.startsWith("easycase-") && f.name.endsWith(".log") }
                ?.forEach { runCatching { it.delete() } }
        } catch (_: Throwable) {
        }
        info("AppLog", "日志已清空")
    }

    /** Basic non-identifying device/runtime information useful for troubleshooting. */
    fun deviceInfo(context: Context): String {
        return try {
            val dm = context.resources.displayMetrics
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val mi = ActivityManager.MemoryInfo()
            runCatching { am?.getMemoryInfo(mi) }
            val stat = runCatching { StatFs(Environment.getDataDirectory().absolutePath) }.getOrNull()
            val dataTotal = stat?.let { it.blockCountLong * it.blockSizeLong } ?: 0L
            val dataFree = stat?.let { it.availableBlocksLong * it.blockSizeLong } ?: 0L
            val battery = batteryStatus(context)
            "manufacturer=${Build.MANUFACTURER}, model=${Build.MODEL}, device=${Build.DEVICE}, product=${Build.PRODUCT}, " +
                "board=${Build.BOARD}, hardware=${Build.HARDWARE}, android=${Build.VERSION.RELEASE}, sdk=${Build.VERSION.SDK_INT}, " +
                "securityPatch=${Build.VERSION.SECURITY_PATCH}, abis=${Build.SUPPORTED_ABIS.joinToString(",")}, " +
                "locale=${Locale.getDefault()}, timezone=${TimeZone.getDefault().id}, " +
                "screen=${dm.widthPixels}x${dm.heightPixels}@${dm.densityDpi}dpi, density=${dm.density}, " +
                "cpuCores=${Runtime.getRuntime().availableProcessors()}, " +
                "ramTotalMb=${mi.totalMem / 1024 / 1024}, ramAvailMb=${mi.availMem / 1024 / 1024}, lowRam=${mi.lowMemory}, " +
                "dataTotalMb=${dataTotal / 1024 / 1024}, dataFreeMb=${dataFree / 1024 / 1024}, " +
                "battery=$battery, filesDirFreeMb=${context.filesDir.usableSpace / 1024 / 1024}"
        } catch (e: Throwable) {
            "unknown (${e.javaClass.simpleName}: ${e.message})"
        }
    }

    private fun batteryStatus(context: Context): String {
        return runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            "level=${if (pct >= 0) "$pct%" else "unknown"},charging=$charging"
        }.getOrDefault("unknown")
    }
}
