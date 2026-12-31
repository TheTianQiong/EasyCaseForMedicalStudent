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
版本号：0.4.14-beta(20261231002)
更新内容：
【优化】液态玻璃按钮、容器与次要标签边缘改为圆润胶囊形（与主页导航栏形状一致），未点击时边框保持平静；点击/按下时触点涟漪扩散，同时水波与小水滴沿圆润边框动画扩散。
【修复】黑色/深色模式下部分文字未跟随应用内主题而显示为黑色看不清：主题根节点显式提供 onBackground 文字色，首页卡片深色判断改用应用内主题而非系统主题。
【优化】黑色/深色模式背景保持纯黑，无彩色光斑（承接上一测试版）。
【新增】液态玻璃模板 docs/liquid-glass-template.html 同步更新为胶囊形与点击触发边框水波。
【优化】年龄单位「岁」等选择标签：选中颜色覆盖整个胶囊组件，并支持点击涟漪与边框水波效果。
    """.trimIndent()
}
