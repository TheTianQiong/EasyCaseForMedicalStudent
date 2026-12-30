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
版本号：0.4.9-beta(20261230014)
更新内容：
【优化】DeepSeek-OCR 官方预设与 DeepSeek API 合并：与 AI 助手共用同一 DeepSeek 预设与 API Key，本地 vLLM 预设单独保留。
【优化】液态玻璃开关：开启状态主色更明显；滑块支持手指左右拖动，拖动与切换时呈小液珠拉伸并带水波扩散动画。
【优化】主页底部导航条阴影增强，更可见；液态玻璃病历导航条阴影减淡，不再过重。
【优化】主页底部导航条自动显隐：向下滚动页面或暂停约 3.5 秒后自动隐藏，向上滚动页面重新显示；点击导航或切换页面后短暂显示。
【优化】小液珠手势拖动：主页底部导航选中液珠可按住横向拖动，随手指移动并拉伸，松手后弹簧动画吸附到目标页面；病历导航保持按压/拖动切换与液珠动画。
【新增】版本与更新中新增下载源选择：自动选择（默认）、缤纷云 S3、GitHub。
【新增】版本与更新中可查看当前版本的更新内容；隐藏的开发者模式提供诊断与排查工具。
    """.trimIndent()
}
