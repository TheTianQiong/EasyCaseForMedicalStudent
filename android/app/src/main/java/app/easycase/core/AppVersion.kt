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
版本号：0.4.14(20261231006)
更新内容：
【修复】病历页操作标签（「标记为已完成」「导出 / 复制」「拍照识病历」「AI 审核」等 ActionChip）选中/底色改为渐变填满整个圆润胶囊液滴外轮廓，不再被限制在内部区域；点击涟漪与边框水波保持生效。
【优化】选择标签（界面材质、年龄单位、性别等）继续保留固定打钩位、主题色整块渐变填充与复选框同款弹簧打钩动画。
【优化】液态玻璃按钮/容器/标签点击涟漪与边框水波、深色模式纯黑背景与文字跟随主题、外观预览圆角卡片、主页导航去默认涟漪并暂停拖动隐藏。
    """.trimIndent()
}
