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
版本号：0.4.14(20261231005)
更新内容：
【优化】选择标签（界面材质、年龄单位「岁」、性别等）预留固定打钩位置，选中/取消时标签宽度不再变化，不会再出现文字位置跳动；主题色渐变整块填充胶囊外轮廓并带过渡动画，对勾弹簧缩放与复选框一致。
【优化】液态玻璃按钮、容器与次要标签改为圆润胶囊形，点击时触点涟漪与边框水波小水滴动画配合；未点击时边框平静。
【修复】深色/黑色模式背景改为纯黑，文字颜色跟随应用内主题不再出现黑字看不清；外观预览恢复圆角卡片。
【修复】主页底部导航点击不再出现安卓默认黑色涟漪，按住或拖动液珠期间不会自动隐藏。
【新增】版本与更新下载源选择（自动/缤纷云 S3/GitHub）、查看当前版本更新内容；同平台 API Key 共用提醒；配置教程与快速跳转；液态玻璃模板 docs/liquid-glass-template.html。
说明：本正式版由 0.4.14-beta 测试内容与收尾修改合并发布；Windows 同步版本号，主要界面改动在 Android。
    """.trimIndent()
}
