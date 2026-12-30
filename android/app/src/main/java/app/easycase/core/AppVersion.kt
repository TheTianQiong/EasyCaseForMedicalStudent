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
版本号：0.4.12(20261230020)
更新内容：
【新增】问诊清单删除线动画：勾选问诊项时删除线从左往右逐渐划过文字（约 0.32 秒），取消勾选时反向收回；关闭动画效果时即时显示/隐藏。
【修复】开发者模式只能在「关于」页面连续点击版本号开启，「版本与更新」页面点击版本号不再触发开启；开启后仅以版本号后的扳手图标标识。
【新增】复选框液态玻璃动画：液态玻璃材质下复选框为透明玻璃圆角方框，勾选/取消时对勾弹簧缩放、外框水波扩散并带轻微拉伸动画。
【修复】导出页面标准病历预览弹窗底部说明文字显示不全：调整预览区域高度并支持弹窗内容滚动，底部文字可完整查看。
【优化】更新版本类型提示：自动检查更新与已是最新版本提示按最新版本号判断，显示「最新版本：正式版 / 测试版」，不再显示「正式版渠道 / 测试版渠道」。
    """.trimIndent()
}
