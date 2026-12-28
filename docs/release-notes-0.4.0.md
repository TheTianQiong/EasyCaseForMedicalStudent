# 易病历 EasyCase 0.4.0(20261228011)

新增 AI 使用统计同步（按设备汇总）与「使用设备情况」图表/设备卡片，并在「关于」页展示项目信息与作者 GitHub 信息。

## 本次更新

### 1. AI 用量同步（`ai-usage.json`）

- **按设备快照同步**：云端新增 `ai-usage.json`（`AiUsageSyncEnvelope`：`kind="easycase.ai-usage"`、`schemaVersion=1`、`updatedAt`、`devices[]`），每台设备一条快照（设备 ID、名称、平台、更新时间与全部使用统计）。
  - 合并规则：**本机条目始终以本机统计为准**（不会被云端同 ID 旧数据覆盖）；其他设备条目保留本机缓存与云端中 `updatedAt` 较新者；合并后如与云端不同则上传完整设备列表。
  - 统计会跨设备汇总：总调用次数、成功率、输入/输出字符、耗时、建议采纳率、各 AI 功能占比、最近 14 天趋势与按病历模板统计均包含已同步的其他设备。
- **设备身份**：
  - 首次启动生成随机设备 UUID（Android `ai.deviceId`；Windows `%LOCALAPPDATA%\EasyCase\ai-device.id`），设备名称 Android 取「厂商 + 型号」、Windows 取计算机名，平台为 `android` / `windows`；不含硬件序列号，不发送给 AI。
  - 旧版本仅本机的 `ai-usage.json` / `ai.usage` 会在启动时自动迁移为本机设备快照，不丢失已有统计。
- **同步开关与入口**：
  - `SyncConfig` 新增「**同步 AI 使用统计**」（`syncAiUsage`，默认开启；旧同步配置缺省视为开启）；同步方式选择 WebDAV / S3 时可在「同步与备份」中开关。
  - 手动「立即同步」、启动自动同步均会同步 AI 用量；只勾选「同步 AI 使用统计」也可单独同步。
  - 同步结果提示追加「AI 用量：汇总 N 台设备（已写入云端 / 云端已是最新）」；同步设置保存/启动日志与扫码同步码（`ru` 字段）同步携带该开关。
  - 隐私：`ai-usage.json` 仅含调用次数、字符量、耗时、建议采纳数与设备名称/平台，**不含提问/回复正文、病历内容或任何 API Key**。

### 2. AI 使用情况统计新增「使用设备情况」

- 两端「设置 → AI 助手 → AI 使用情况统计」在模板统计后新增 **使用设备情况（按调用次数，圆饼图）**：
  - **圆饼图 + 图例**：按设备调用次数占比展示，图例标注设备名（本机带「本机」标记）、调用次数与百分比。
  - **设备卡片**：每台设备显示名称、本机/平台徽标（Windows / Android）、调用次数与占比、成功/失败次数、输入/输出字符、累计耗时、AI 建议生成与采纳率、最近使用日期与最近同步时间。
  - 设备按调用次数降序排列；即使暂无 AI 调用，也会显示当前设备信息并提示可在「同步与备份」开启 AI 用量同步。
  - 统计副标题与说明更新为可跨设备汇总，并注明设备数据随 `ai-usage.json` 同步的范围。

### 3. 「关于」页新增项目信息与作者信息（GitHub）

- 两端「设置 → 关于」新增：
  - **项目信息**：项目名称（易病历 EasyCase · Android / Windows）、项目仓库 `https://github.com/TheTianQiong/EasyCaseForMedicalStudent`、发布页 `https://release.878624.xyz/easycase`、问题反馈（GitHub Issues）。
  - **作者信息**：作者 TheTianQiong（天穹）、GitHub 主页 `https://github.com/TheTianQiong`。
  - **快捷按钮**：「GitHub 仓库」「发布页」「问题反馈」「作者 GitHub 主页」，点击用系统默认浏览器打开（Android `LocalUriHandler`；Windows 默认浏览器）；Windows 端链接文本可选中复制。

## 测试与验证

- Windows `CoreCheck`：**27 项全部通过**（新增 `aiUsageDeviceSyncAndSummarize`：设备初始化/记录更新本机快照/跨设备汇总统计与设备占比/本机条目优先/对等设备较新覆盖/较旧不回退/同步后继续记录/`ai-usage.json` 解析与 kind 校验）。
- Android `:app:testDebugUnitTest`：**25 项全部通过**（同名测试），`:app:assembleRelease` 构建成功。
- Windows 界面实测：
  - 使用两份设备数据（本机 Windows + 对等 Android 样本）验证 AI 统计页设备圆饼图、图例与两张设备卡片（名称、本机/平台徽标、次数、占比、字符、耗时、最近使用/同步时间）显示正确；总计 42 + 5 = 47 次与占比 89.4% / 10.6% 正确。
  - 「设置 → 关于」页面显示项目信息、GitHub 仓库/发布页/问题反馈/作者 GitHub 主页按钮与作者信息。
  - 「同步与备份」页显示「同步 AI 使用统计」开关及说明。
  - 验证使用本机临时测试数据，验证后已恢复原数据；未向真实云端写入示例 AI 用量（合并/解析/网络上传逻辑与既有同步流程一致，由单元测试覆盖）。
- Android 端通过编译、单元测试与 Release APK 构建验证；本环境无 Android 设备/模拟器，界面交互需安装后确认。

## 下载

| 平台 | 文件 | 说明 |
| --- | --- | --- |
| Android 8.0+ | `easycase-0.4.0-android.zip` | ZIP 内含 `easycase-0.4.0.apk`（58,212,661 字节），解压后安装 |
| Windows 10/11 x64 | `easycase-0.4.0-windows-x64.zip` | 自包含运行时（529 个文件），解压后运行 `EasyCase.exe` |

校验值（SHA-256 / MD5）：

- `easycase-0.4.0-android.zip`
  - SHA-256：`bc9f0fdbe29e6cb71aac746a9fcaad088550d69a936226fed284b8eebbdfddee`
  - MD5：`886394d70b31a38a2b557994b524f2ee`
  - 大小：33,408,315 字节
- `easycase-0.4.0-windows-x64.zip`
  - SHA-256：`453b8cfdc06668e25e815d2adebe2749f319e211b9ff386e0f894f84d3205090`
  - MD5：`ff0d70614d0f8cbbef4909c66198031a`
  - 大小：95,713,850 字节

## 兼容性

- 病历 JSON、备份、同步设置、扫码同步码、模板自定义兼容旧版本；旧 `sync.json` 缺失 `syncAiUsage` 时按默认开启处理。
- 旧版本 `ai-usage.json` / `ai.usage` 自动迁移为本机设备快照；旧版本客户端不读取云端 `ai-usage.json`，不影响其他同步文件。
- 云端 `settings.json` / `deleted.json` / `records.json` 格式不变；`ai-usage.json` 独立存放，仅含聚合统计与设备名称/平台。
