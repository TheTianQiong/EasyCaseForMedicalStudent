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
版本号：0.4.14-beta(20261231004)
更新内容：
【优化】选择标签（界面材质、年龄单位「岁」、性别等）选中状态重做：主题色渐变填充覆盖整个圆润胶囊外轮廓，不再受限于标签内部区域，颜色与液态边缘完全贴合；选中/取消有渐变过渡动画。
【优化】选择标签中的打钩动画与复选框一致：选中时对勾以弹簧缩放弹出，取消时缩放消失。
【优化】包含 0.4.14-beta 前序内容：液态玻璃按钮/容器/标签点击涟漪与边框水波、深色模式纯黑背景与文字跟随主题、外观预览恢复圆角卡片、主页导航去默认涟漪并暂停拖动自动隐藏。
    """.trimIndent()
}
