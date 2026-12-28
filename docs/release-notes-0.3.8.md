# 易病历 EasyCase 0.3.8(20261228009)

修复 Android 版底部遮挡条与 AI 助手底部滚动抖动，新增两端 AI 使用情况统计（柱状/折线/圆饼图），并为同步增加云端删除墓碑（tombstone）避免已删除病历被重新下载回本地。

## Android 界面修复

- **病历内容页底部黑色遮挡条**：
  - 根因：编辑页与 AI 问诊页隐藏底部导航栏后，底部系统导航栏区域没有与应用主题背景一致的绘制层；透明系统栏在部分设备/系统上露出黑色窗口底色，形成与首页底部导航栏等高的黑色条带。
  - 修复：根容器增加与应用主题背景一致的全屏背景层；`SystemBarsEffect` 将 DecorView 背景与导航栏颜色统一设置为当前主题 `background` 色（并保持浅/深色图标对比与对比度遮罩关闭）。首页/模板/设置/病历编辑/智能问诊页底部颜色保持一致，不再出现黑色遮挡条。
- **AI 助手滚动到底部抖动**：
  - 根因：AI 助手内容（`ReportPane` / `ChatPane`）是较复杂的 `LazyColumn`，放在 `ModalBottomSheet` 内；滚动到列表底部后，剩余滚动手势与底部弹窗嵌套滚动/回弹相互争抢，出现持续抖动，直到触摸屏幕打断惯性滚动。
  - 修复：AI 助手改为底部对齐的 `Dialog`（高度约 92% 屏幕、顶部圆角、原有关闭按钮/返回键关闭），彻底移除底部弹窗嵌套滚动连接；并补充状态栏/导航栏/输入法 insets 处理（`statusBarsPadding` + `navigationBarsPadding` + `imePadding`），列表滑到底部不再抖动，输入区不被系统栏遮挡。

## AI 使用情况统计

两端「设置 → AI 助手」新增 **AI 使用情况统计** 区域（仅本机保存，不保存任何提问/回复正文/病历内容/API Key）：

- **统计指标**：
  - AI 使用总量（总调用次数）、成功/失败次数；
  - 请求命中率（成功请求 / 总调用次数）；
  - 输入字符总量、输出字符总量与输出/输入比；
  - 建议采纳率（已应用 AI 修改建议 / AI 生成建议总数）及已应用/生成条数；
  - 平均耗时与累计耗时。
- **图表（三种样式）**：
  - **柱状图**：各 AI 使用项目调用次数（审核病历、补全空白、润色文字、病历问答、拍照识病整理、智能问诊、连接测试、在线 AI OCR、在线语音转写）；
  - **折线图**：最近 14 天每日调用次数趋势；
  - **圆饼图**：各 AI 使用项目占比与百分比图例；
  - 另提供「按病历模板使用统计」进度条列表（如内科通用/心血管内科等）。
- **记录范围**：AI 审核/补全/润色/病历问答/拍照识病整理/智能问诊/连接测试、在线 AI OCR、在线语音转写；AI 生成的修改建议条数与被用户应用的条数分别累计。
- **存储位置**：Android SharedPreferences `ai.usage`；Windows `%LOCALAPPDATA%\EasyCase\ai-usage.json`。不随同步/备份上传，不包含敏感信息。

## 同步删除墓碑（防止已删除病历被重新下载）

- **本地删除记录状态**：Android/Windows 删除病历时除移除本地病历外，还保存删除墓碑 `{id, deletedAt}`（Android `sync.deletedRecords`；Windows `deleted-records.json`），并记录操作日志 `tombstone=true`。
- **云端删除状态**：同步病历（`syncRecords=true`）时新增远端文件 **`deleted.json`**（`DeletedEnvelope`：`{kind:"easycase.deleted",schemaVersion:1,updatedAt,deleted:[{id,deletedAt}]}`）：
  - 本地墓碑上传云端，同时把该病历从云端 `records.json` 移除；
  - 其他设备同步时先读取云端 `deleted.json`，若本地仍保留旧副本且其 `updatedAt <= 删除时间`，则自动清理本地旧病历，并把墓碑保存在本地，之后不会再被云端 `records.json` 下载回来；
  - 自动同步与手动同步均生效，同步结果提示新增「删除状态：清理本地 X、清理云端 Y（删除记录已写入云端）」；
  - 兼容旧版本：远端没有 `deleted.json` 时视为空墓碑列表；允许云端 `records.json` 为空病历数组（全部删除场景）。
- **冲突规则**：若某病历在删除之后又被创建/编辑/导入且 `updatedAt > deletedAt`（更新版本优先），则保留该病历并清除对应墓碑，避免误删新数据；删除墓碑仅保存病历 ID 与删除时间，不保存病历正文。

## 测试与验证

- Windows `CoreCheck`：23 项全部通过（新增 `aiUsageRecordingAndSummary`、`syncDeletionTombstones`）。
- Android `:app:testDebugUnitTest`：21 项全部通过（新增同名测试），`:app:assembleRelease` 构建成功。
- 已实测 Windows「设置 → AI 助手」渲染柱状图、折线图、圆饼图、指标卡与按病历模板统计（使用示例统计数据验证）。
- Android 端通过编译与单元测试验证界面修复代码；本环境无 Android 设备/模拟器，底部遮挡条与 AI 助手抖动的真机表现需安装后确认。

## 下载

| 平台 | 文件 | 说明 |
| --- | --- | --- |
| Android 8.0+ | `easycase-0.3.8-android.zip` | ZIP 内含 `easycase-0.3.8.apk`（58,147,121 字节），解压后安装 |
| Windows 10/11 x64 | `easycase-0.3.8-windows-x64.zip` | 自包含运行时（529 个文件），解压后运行 `EasyCase.exe` |

校验值（SHA-256 / MD5）：

- `easycase-0.3.8-android.zip`
  - SHA-256：`f3668e53c0e2827fc7a3cd721701d875b9ac74eab9a10193702260652dea2c8e`
  - MD5：`b1e13112dc5f60dca98c0a488f8d8dc7`
  - 大小：33,356,717 字节
- `easycase-0.3.8-windows-x64.zip`
  - SHA-256：`7251df3f49560afa41efcaa155697bacfa3723a0169382c462974fd3381c3059`
  - MD5：`64ce823fa3f9646926fe5f4c17eec544`
  - 大小：95,679,651 字节

## 兼容性

- 病历 JSON、备份、同步设置、扫码同步码与标准病历导出格式保持兼容；旧版本客户端仍可读取 `records.json`/`settings.json`（旧版本不识别 `deleted.json`，升级后新版本按墓碑规则处理）。与 0.3.7 及更早版本数据兼容。
