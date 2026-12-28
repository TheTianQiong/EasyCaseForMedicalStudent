# 易病历 EasyCase 0.3.6(20261228007)

新增两端统一的运行日志与用户操作记录，便于出现问题时排查，并对敏感信息自动脱敏。

## 日志记录功能

- **标准日志格式**：`yyyy-MM-dd HH:mm:ss.SSS 时区 [级别] [线程] [标签] 内容`，支持 `DEBUG / INFO / WARN / ERROR`，用户操作统一以 `[UserAction] action=…` 记录。
- **设备与运行信息**：
  - Android：厂商/型号/设备代号/产品/主板/硬件、Android 版本与 SDK、安全补丁、CPU ABI、语言与时区、屏幕分辨率与密度、CPU 核心数、内存总量与可用量、低内存标记、存储总量/可用量、应用私有目录可用空间、电池电量与充电状态、应用版本与包名。
  - Windows：操作系统版本/架构、进程架构、.NET 版本、CPU 核心数、区域与时区、屏幕分辨率、进程工作集内存、系统可用内存、应用版本与可执行文件名。
- **用户操作与关键节点**：
  - 启动/前后台生命周期、页面导航、返回；
  - 病历新建/打开/复制/删除/关闭、状态切换、一键正常/清空章节/生成现病史、智能问诊开始/提交/重试/重新开始/写入草稿（只记录题目数、字数、草稿长度，不记录问答与病历正文）；
  - AI 审核/补全/润色/问答/连接测试（记录模式、模型、耗时、回复长度与建议条数，不记录 Prompt 与病历内容）；
  - 拍照 OCR 与在线 OCR、系统/在线语音转写（记录引擎、图片/音频字节数、识别字数、耗时，不记录图片、音频与识别正文）；
  - 同步/测试连接、扫码同步设置、检查更新/下载/安装启动（记录渠道、来源数、耗时、合并数量，不记录 URL 中的签名参数与凭证）；
  - 标准病历预览、分享、导出 PDF/PNG/JSON/备份、导入结果、复制全文；
  - 设置保存（AI/OCR/语音模型与是否提供 Key，不记录 Key 本身）、主题、条款同意、自定义模块、二维码显示。
- **文件位置与轮转**：
  - Android：`filesDir/logs/easycase-YYYYMMDD.log`（应用私有目录 `logs/`）。
  - Windows：`%LOCALAPPDATA%\EasyCase\logs\easycase-YYYYMMDD.log`。
  - 按天写入；单文件达到 2 MB 自动切分；最多保留最新 7 个日志文件；日志写入失败不会影响应用运行。
- **崩溃记录**：Android 全局未捕获异常处理与 Windows `UnhandledException` / `AppDomain.UnhandledException` / `TaskScheduler.UnobservedTaskException` 均写入 `[ERROR] [Crash]`，包含异常类型、消息与堆栈（已脱敏）。
- **日志查看与管理**：
  - Android：`设置 → 运行日志`，查看最近约 60 KB 日志；支持刷新、复制、分享、导出 txt 到 `下载/EasyCase`、清空（二次确认）。
  - Windows：`设置 → 运行日志`，查看最近约 80 KB 日志；支持刷新、复制、导出 txt（另存为对话框）、打开日志文件夹、清空（二次确认）。

## 敏感信息脱敏

写入磁盘与界面展示前统一经过 `LogRedactor`（Android Kotlin / Windows C# 镜像实现，均有单元测试）：

- 密钥/凭证键值：`password / passwd / pwd / token / secret / apiKey / accessKey / secretKey / authorization / cookie / session / username / account` 等，及其带前缀形式（如 `apiKey=…`、`patientName=…`）统一替换为 `***`；
- 中文敏感键：`姓名、手机号、电话、身份证号、账号、密码、密钥、主诉、现病史、既往史、个人史、婚育史、家族史、体格检查、辅助检查、初步诊断、诊断依据、诊疗计划、病历内容、患者` 等对应值替换为 `***`；
- 请求头与令牌：`Bearer / Basic / Token xxx`、`AWS4-HMAC-SHA256 Credential=…`、JWT、`sk-… / ak-… / pk-… / rk-…`、`AKIA…`、`ghp_… / github_pat_…`；
- URL：`https://user:pass@host` 中的密码、敏感查询参数（`token / password / secret / api_key / key / sign / signature / X-Amz-Signature / X-Amz-Credential / X-Amz-Security-Token` 等）；
- 个人隐私：18 位身份证号、11 位手机号、邮箱用户名部分、JSON 中 `patientName / phone / idCard` 等字段；
- 单条日志最长 2000 字符（错误日志 6000 字符），超长截断并标注原长度；换行合并为 `⏎`，保持标准单行结构。

日志系统**不会记录**：API Key / 密码 / 同步密钥明文、患者姓名与联系方式、病历正文、AI 对话内容与现病史草稿正文、识别出的图片文字、录音内容；病历 ID 仅保留前后各 4 位（`abcd…wxyz`）用于关联排查。

## 下载

| 平台 | 文件 | 说明 |
| --- | --- | --- |
| Android 8.0+ | `easycase-0.3.6-android.zip` | ZIP 内含 `easycase-0.3.6.apk`（58,072,901 字节），解压后安装 |
| Windows 10/11 x64 | `easycase-0.3.6-windows-x64.zip` | 自包含运行时（530 个文件），解压后运行 `EasyCase.exe` |

校验值（SHA-256 / MD5）：

- `easycase-0.3.6-android.zip`
  - SHA-256：`cf7a98c7a6b24f4a8224f09df267a65d76bf2425982ec3f2c428ec0f3556d7a6`
  - MD5：`d2436a055d83e6d288da99f2714bd783`
  - 大小：33,286,364 字节
- `easycase-0.3.6-windows-x64.zip`
  - SHA-256：`6628aa7c6a86a9858db4890bed041e49c10532119a5d5a0715e4a1085534404b`
  - MD5：`05959cc32f9d85979e5ed310c8f86531`
  - 大小：95,760,813 字节

## 测试

- Windows `CoreCheck`：20 项全部通过（新增 `logRedactorMasksSensitiveValues`，并验证日志写入与日志页 UI）。
- Android `:app:testDebugUnitTest`：全部通过（新增 `logRedactorMasksSensitiveValues`），`:app:assembleRelease` 构建成功。

## 兼容性

- 仅新增日志记录与查看功能，不改变病历 JSON、备份、同步文件、扫码同步码、AI 协议与标准病历导出格式，与 0.3.5 及更早版本数据完全兼容。
