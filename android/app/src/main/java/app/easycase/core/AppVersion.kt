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
版本号：0.4.9-beta(20261230013)
更新内容：
【优化】DeepSeek-OCR 官方预设与 DeepSeek API 合并：官方 DeepSeek-OCR 与 DeepSeek API 共用模型名称与接口，现与 AI 助手共用同一 DeepSeek 预设与 API Key，本地 vLLM 预设单独保留。
【优化】液态玻璃开关：开关轨道与滑块改为透明玻璃边缘，开启状态主色更明显，切换时滑块弹簧拉伸为小液珠并伴随水波扩散动画。
【优化】主页底部导航条与病历导航条后方增加轻微阴影；主页液态胶囊与页面卡片左右边距对齐，选中液珠与图标精确居中对齐。
【优化】病历导航条加宽：单字导航条与完整导航栏更宽；悬浮图标、单字导航、完整导航在液态玻璃下均为透明边缘玻璃样式，选中位置带小液珠高亮。
【新增】版本与更新中可查看当前版本的更新内容。
【新增】隐藏的开发者模式：提供诊断信息复制/分享、重新检测 OLED、写入测试日志、恢复默认外观、强制检查更新等排查工具。
""".trimIndent()
}
