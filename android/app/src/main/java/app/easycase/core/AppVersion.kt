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
版本号：0.4.14-beta(20261231003)
更新内容：
【修复】外观预览区域被过大的胶囊/椭圆包裹：预览容器恢复为 18dp 圆角卡片，主要按钮/标签保持圆润胶囊形。
【优化】选中标签（如界面材质「液态玻璃」、年龄单位「岁」）颜色更完整地覆盖整个胶囊外轮廓，与外层液滴形状贴合。
【修复】主页底部导航点击时出现安卓默认黑色涟漪/点击动画：已移除默认 ripple，仅保留液态玻璃液珠弹簧与触点涟漪动画。
【修复】主页底部导航按住或拖动液珠不松手时导航栏仍会自动隐藏：现在触摸/拖动期间暂停自动隐藏计时，松手后重新计时。
    """.trimIndent()
}
