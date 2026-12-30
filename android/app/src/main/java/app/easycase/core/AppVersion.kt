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
版本号：0.4.9-beta(20261230015)
更新内容：
【优化】服务商配置流程：点击常用服务商后不再重复显示「服务商预设」选择，平台固定；只有新增自定义配置时才选择服务商。
【优化】模型名称不再自动预设：各平台模型仅作为「推荐模型」供点击填入，用户可自行填写账号可用的其他模型。
【新增】模型配置页新增「获取 API Key」「平台文档」快速跳转与分步图文式配置教程，方便初次使用的用户。
【优化】液态玻璃病历导航条阴影减淡，主页底部导航条阴影增强。
【优化】主页底部导航条向下滚动或暂停约 3.5 秒自动隐藏，向上滚动重新显示；底部导航选中液珠与开关滑块支持手势拖动及弹簧/水波/拉伸动画。
【新增】版本与更新中新增下载源选择：自动选择（默认）、缤纷云 S3、GitHub。
    """.trimIndent()
}
