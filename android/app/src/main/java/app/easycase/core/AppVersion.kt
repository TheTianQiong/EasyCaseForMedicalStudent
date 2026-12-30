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
版本号：0.4.13(20261230021)
更新内容：
【修复】问诊清单删除线动画支持多行文字：文字换行时每一行都会绘制各自的删除线，并整体从左往右逐行划过，不再只画一条横线被误认为下划线；取消勾选时反向收回。
【优化】复选框液态玻璃动画、开发者模式仅关于页连点开启且只显示扳手图标、导出预览弹窗文字完整显示、更新提示按最新版本显示正式版/测试版等 0.4.11/0.4.12 内容保持不变。
    """.trimIndent()
}
