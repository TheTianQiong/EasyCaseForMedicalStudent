package app.easycase.core

import android.os.Build
import java.io.File

/** Pure helpers backing Android appearance options (unit-testable without Android framework). */
object NavLabels {
    /**
     * Single-character label for the vertical "信、主、现、专…" navigation strip.
     * Unknown/custom sections fall back to the first meaningful character of their title.
     */
    fun shortLabel(sectionId: String, title: String): String {
        val id = sectionId.trim()
        return when {
            id == "patient" -> "信"
            id == "chief" -> "主"
            id == "hpi" -> "现"
            id.endsWith("_focus") -> "专"
            id == "past" -> "既"
            id == "personal" -> "个"
            id == "repro" -> "婚"
            id == "family" || id.endsWith("_family") -> "家"
            id == "vitals" -> "生"
            id == "pe" -> "体"
            id.startsWith("em_") -> "急"
            id.endsWith("_exam") -> "专"
            id == "aux" -> "辅"
            id == "diagnosis" -> "诊"
            id == "plan" -> "治"
            id == "peds_birth" -> "出"
            id == "peds_feed" -> "喂"
            id == "peds_growth" -> "长"
            title.contains("专科") -> "专"
            title.contains("家族") -> "家"
            title.contains("婚育") -> "婚"
            title.contains("出生") -> "出"
            title.contains("喂养") -> "喂"
            title.contains("生长") -> "长"
            title.contains("急诊") -> "急"
            else -> title.trim().firstOrNull { it.isLetterOrDigit() && it.code > 0x2E80 }?.toString()
                ?: title.trim().firstOrNull()?.toString()
                ?: "·"
        }
    }
}

/**
 * Best-effort OLED detection. Android exposes no public "is OLED" API, so this checks readable
 * display-panel sysfs/device-tree hints first and then falls back to conservative flagship heuristics.
 */
object OledSupport {
    private val panelCandidates = listOf(
        "/sys/class/graphics/fb0/panel_type",
        "/sys/class/graphics/fb0/msm_fb_panel_type",
        "/sys/class/graphics/fb0/device/panel_type",
        "/sys/class/graphics/fb0/device/msm_fb_panel_type",
        "/sys/class/graphics/fb0/device/panel_name",
        "/sys/class/graphics/fb0/device/dsi_panel_type",
        "/sys/class/graphics/fb0/oled_type",
        "/sys/class/graphics/fb0/name",
        "/sys/class/graphics/fb1/name",
        "/sys/class/leds/lcd-backlight/device/panel_type",
        "/sys/class/leds/lcd-backlight/device/panel_name",
        "/sys/kernel/oled/oled_type",
        "/sys/firmware/devicetree/base/panel-name",
        "/proc/device-tree/panel-name",
        "/proc/device-tree/panel_type",
        "/proc/device-tree/qcom,mdss_dsi_panel_type",
    )

    private val oledBrands = listOf(
        "google", "samsung", "oneplus", "oppo", "vivo", "iqoo", "xiaomi", "redmi",
        "huawei", "honor", "nothing", "sony", "asus", "motorola", "lenovo", "meizu",
        "zte", "nubia", "realme", "sharp", "essential", "transsion", "tecno", "infinix",
    )

    fun detectOled(): Boolean {
        val texts = panelCandidates.mapNotNull { path ->
            runCatching {
                val file = File(path)
                if (file.isFile && file.canRead()) file.readText().take(512) else null
            }.getOrNull()
        }
        return detectOledFrom(
            texts,
            Build.MANUFACTURER.orEmpty(),
            Build.MODEL.orEmpty(),
            Build.BRAND.orEmpty(),
            Build.DEVICE.orEmpty(),
            Build.HARDWARE.orEmpty(),
            Build.BOARD.orEmpty(),
        )
    }

    fun detectOledFrom(
        panelTexts: List<String>,
        manufacturer: String,
        model: String,
        brand: String = "",
        device: String = "",
        hardware: String = "",
        board: String = "",
    ): Boolean {
        for (raw in panelTexts) {
            val text = raw.lowercase()
            if (text.contains("amoled") || text.contains("oled") || text.contains("poled")) return true
            if (text.contains("lcd") || text.contains("ips") || text.contains("tft") || text.contains("ltps")) return false
        }
        val maker = "$manufacturer $brand".lowercase()
        val deviceName = "$model $device $hardware $board".lowercase()
        // Most current mainstream phone brands ship OLED panels across their recent lineup;
        // without a public Android API this conservative brand/model heuristic is the best fallback.
        if (oledBrands.any { maker.contains(it) }) return true
        if (deviceName.contains("pixel") || deviceName.contains("galaxy") || deviceName.contains("sm-")) return true
        return false
    }
}

object AppearanceOptions {
    const val GLASS_CLASSIC = "classic"
    const val GLASS_FROSTED = "frosted"
    const val GLASS_LIQUID = "liquid"
    const val PURE_BLACK_AUTO = "auto"
    const val PURE_BLACK_ON = "on"
    const val PURE_BLACK_OFF = "off"
    const val NAV_STYLE_STRIP = "strip"
    const val NAV_STYLE_FLOATING = "floating"

    fun normalizeGlass(value: String?): String = when (value) {
        GLASS_FROSTED, GLASS_LIQUID -> value!!
        else -> GLASS_CLASSIC
    }

    fun normalizePureBlackMode(value: String?): String = when (value) {
        PURE_BLACK_ON, PURE_BLACK_OFF -> value!!
        else -> PURE_BLACK_AUTO
    }

    fun normalizeNavStyle(value: String?): String = when (value) {
        NAV_STYLE_FLOATING -> NAV_STYLE_FLOATING
        else -> NAV_STYLE_STRIP
    }

    fun effectivePureBlack(mode: String, oledDetected: Boolean): Boolean = when (normalizePureBlackMode(mode)) {
        PURE_BLACK_ON -> true
        PURE_BLACK_OFF -> false
        else -> oledDetected
    }
}
