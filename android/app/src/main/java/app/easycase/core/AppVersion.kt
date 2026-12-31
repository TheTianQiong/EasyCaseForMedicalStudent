package app.easycase.core

import app.easycase.BuildConfig

/** Unified version format: <major>.<minor>.<patch>(<YYYYMMDD><daily sequence>), e.g. 0.1.0(20261227001). */
object AppVersion {
    const val RELEASE_BASE = "https://release.878624.xyz"
    const val APP_ID = "easycase"

    val name: String = BuildConfig.VERSION_NAME
    /** Numeric semantic version sent to the update API (strips a -beta suffix). */
    val numericName: String = name.substringBefore("-")
    val buildNumber: Long = BuildConfig.BUILD_NUMBER.toLongOrNull() ?: 0L
    val display: String get() = "$name($buildNumber)"

    /** Release notes for the currently installed version, shown in Settings → 版本与更新. */
    val currentReleaseNotes: String = """
版本号：0.4.14-beta(20261231001)
更新内容：
【新增】液态玻璃按钮、容器与次要标签效果：点击/按下时涟漪从触点位置扩散，边框出现水滴波纹（边缘折射波纹随滑动与时间流动）；经典纯色与毛玻璃保持原样式。
【新增】外观预览区升级为液态玻璃模板预览：主要按钮、标签容器、次要标签均可点击体验涟漪与边框水波。
【新增】导出液态玻璃模板 docs/liquid-glass-template.html：包含按钮、容器、次要标签的独立 HTML/CSS/JS 液态玻璃样式模板（触点涟漪 + SVG 水滴波纹边框）。
【优化】共用的操作标签、选择标签与状态徽标在液态玻璃下改为透明边缘玻璃样式并支持点击涟漪。
【优化】黑色/深色模式背景改为纯黑色：去掉深色背景中的彩色光斑与渐变，不再色彩斑斓。
    """.trimIndent()
}
