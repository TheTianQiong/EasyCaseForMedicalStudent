# 易病历 EasyCase 0.4.5(20261230001) — 测试版（beta）

版本号：0.4.5(20261230001)
更新内容：
【修复】图片与PDF读取：修复在线文字识别“无法读取图片，请重新选择或拍摄”，改为一次性读取所选文件字节，支持 PNG/JPG/PDF（PDF 自动渲染前 10 页）并修正照片方向。
【修复】OLED 检测：扩展屏幕面板信息与主流品牌机型判断，修复 OLED 手机显示“未检测到 OLED”的问题，仍可在设置中手动开启/关闭纯黑模式。
【优化】毛玻璃与液态玻璃：重做彩色柔光背景、更通透的半透明卡片/导航与白色玻璃边线；液态玻璃增加流动高光、描边与光带，效果更明显。
【新增】实验室检查与影像学检查附件：在“辅助检查”中保存化验单/影像报告 PNG/JPG/PDF 到本机病历存档，按实验室/影像分类，支持离线/在线 OCR 解析、校对、填入辅助检查结果或交给 AI 整理。
【新增】DeepSeek-OCR 加强：新增官方模型 deepseek-ai/DeepSeek-OCR 预设（硅基流动/魔搭/官方 vLLM 自建），按官方提示词 Free OCR / Convert the document to markdown 调用，自动清理 grounding 标记，支持 PDF 逐页识别，本地 vLLM 可不填 Key。
【新增】AI/OCR/语音多供应商配置：每类均可保存多个供应商配置（名称、接口、模型、独立加密 API Key），点击切换，支持另存为新供应商与删除。
【新增】正文上下标：支持 Unicode 上下标输入与显示（如 ×10⁹/L、SpO₂、m²），长文本编辑新增上标/下标与常用符号按钮，输入 10^9、SpO_2 等保存时自动转换；Windows 同步支持转换。
说明：本版本为测试版（beta），仅建议测试体验；稳定版保持 0.4.4。附件文件仅保存在本机病历存档，不上传云端；Windows 本测试版主要同步版本号与上下标转换，其余新增功能以 Android 为主。

## 详细说明

### 1. 实验室检查 / 影像学检查报告附件（Android）
- 病历「辅助检查」章节新增「辅助检查报告附件」卡片：选择 **实验室检查** 或 **影像学检查** 后，可添加 PNG / JPG / PDF 报告。
- 文件会完整复制到本机病历存档 `attachments/<病历ID>/`，列表显示分类、文件名、类型、大小、日期和是否已解析；删除附件或病历会清除对应存档文件。附件仅保存在本机，不上传云端。
- 解析引擎可选 **离线 OCR（印刷体）** 或 **在线 AI OCR（手写/DeepSeek-OCR）**；PDF 自动渲染前 10 页逐页识别并加页码标记。
- 识别结果可校对、保存回附件；可一键「填入辅助检查」追加到 `aux.results`（自动带分类和文件名标题）或「AI 整理病历」交给 AI 助手按当前模板整理。

### 2. 图片/PDF 读取与 OCR 修复（Android + Windows 版本同步）
- 修复从相册/文件选择器选择图片后在线 OCR 报「无法读取图片，请重新选择或拍摄」的问题：改为一次性读取 URI 字节到内存，避免 content provider 无法二次打开或授权过期；支持 PNG、JPG、PDF，并依据 EXIF 修正拍照方向。
- 拍照识病历 / 附件解析的错误提示区分「在线文字识别失败：…」与「离线文字识别失败：…」。

### 3. DeepSeek-OCR 功能加强
- 新增多组预设：`DeepSeek-OCR · 硅基流动`、`DeepSeek-OCR · 魔搭 ModelScope`、`DeepSeek-OCR · 官方 vLLM / 自建`，模型统一为官方开源模型 `deepseek-ai/DeepSeek-OCR`。
- 按官方模型卡使用提示词：`\n<|grounding|>Convert the document to markdown. `（默认/版面 Markdown）或 `\nFree OCR. `（纯文本），`temperature=0.0`，`max_tokens=8192`；自动清除 grounding 的 `<|ref|>`/`<|det|>` 等标签。
- 支持 PDF 逐页调用；本地 `127.0.0.1` / `localhost` / 局域网 vLLM 服务可不填 API Key。
- 设置页「OCR 与语音输入」可选择 DeepSeek-OCR 提示词模式并查看官方配置说明。

### 4. AI / OCR / 语音多供应商配置
- AI 助手、在线 OCR、语音输入分别支持保存多个供应商配置：每个配置包含名称、服务商预设、Base URL、模型（以及 AI temperature / OCR 提示词模式），API Key 按配置独立使用 Android Keystore 加密保存。
- 设置页顶部显示已保存的供应商标签，点击即可切换并自动带出对应 Key；支持「保存当前配置」「另存为新供应商」「删除当前供应商配置」。旧版本单配置会自动迁移为默认配置。

### 5. OLED 检测修复与纯黑模式
- 扩展面板信息读取路径与主流品牌/机型判断（Google、Samsung、OnePlus、OPPO、vivo、iQOO、Xiaomi、Redmi、Huawei、Honor、Nothing、Sony、Asus、Motorola、Lenovo、Meizu、ZTE、Nubia、Realme 等），修复 OLED 手机显示「未检测到 OLED」。
- 仍可在「设置 → 外观 → 纯黑模式（OLED）」手动选择自动 / 开启 / 关闭。

### 6. 毛玻璃 / 液态玻璃外观重做
- 背景改为 Canvas 绘制的多彩径向柔光光球 + 渐变底色；卡片、面板、导航栏使用更低透明度的半透明表层与白色玻璃边线。
- 液态玻璃增加流动光带、双高光圆环、扫光带与随时间移动的光球；毛玻璃采用柔和静态光斑与磨砂半透明层，差异明显。

### 7. 正文上下标与科学记数法
- 正文与导出支持 Unicode 上下标字符：如 `4.5×10⁹/L`、`10⁻⁹`、`SpO₂`、`m²`、`PaCO₂`。
- 长文本窗口编辑新增工具栏：「上标选中」「下标选中」「×10⁹」「×10⁻⁹」「²」「₂」「转换 ^/_」。
- 输入 `10^9`、`10^-9`、`m^2`、`m^2`、`SpO_2`、`H_2O` 保存时自动转换为 `10⁹`、`10⁻⁹`、`m²`、`SpO₂`、`H₂O`；Windows 字段失焦/弹窗保存同步转换。

## 测试与验证
- Android `:app:testDebugUnitTest`：**29 项全部通过**（新增 DeepSeek-OCR 提示词/清理、文档类型识别、上下标转换、OLED 检测用例），`:app:assembleRelease` 构建成功。
- Windows `CoreCheck`：**27 项全部通过**；Windows Release x64 构建与自包含发布成功（529 个文件）。
- Windows 本测试版主要变更：版本号同步、上下标自动转换。
- Android 无真机/模拟器，附件解析、玻璃材质、OLED 检测、DeepSeek-OCR 实际调用需在真机测试确认。

## 下载

| 平台 | 文件 | 说明 |
| --- | --- | --- |
| Android 8.0+ | `easycase-0.4.5-android.zip` | ZIP 内含 `easycase-0.4.5.apk`（58,310,965 字节），解压后安装 |
| Windows 10/11 x64 | `easycase-0.4.5-windows-x64.zip` | 自包含运行时，解压后运行 `EasyCase.exe`（529 个文件） |

校验值：

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.5-android.zip` | 34,408,127 | `9c47259a25c87d0dba42ff3924557c37ba0775116fe064fd74f83dc7fd51c4ab` | `6ca69147a76edc7b6a3ea49f20d30bf2` |
| `easycase-0.4.5-windows-x64.zip` | 95,718,920 | `433db596c2f1f103437e6447a422fad3915ebd0289a9eba3314f915aab1ce2ab` | `ba7f10bd70b4c2a400389600aa79f6d0` |

下载地址：
- 缤纷云主源：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.5-android.zip`、`https://software-release.s3.bitiful.net/easycase/easycase-0.4.5-windows-x64.zip`
- GitHub Release（预发布）：`https://github.com/TheTianQiong/EasyCaseForMedicalStudent/releases/tag/v0.4.5`
- 发布页测试版：`https://release.878624.xyz/easycase`（正式版仍为 0.4.4）
