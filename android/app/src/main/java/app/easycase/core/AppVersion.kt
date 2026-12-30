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
版本号：0.4.10(20261230018)
更新内容：
【修复】系统语音输入为内置语音配置，编辑弹窗不再显示删除按钮，删除逻辑也会拒绝删除，避免误删后无法在常见语音服务商列表中重新添加；其他语音供应商配置仍可正常删除。
说明：本补丁版本基于 0.4.9 正式版，仅修复系统语音配置误删问题。
    """.trimIndent()
}
