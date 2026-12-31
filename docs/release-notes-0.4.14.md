# 易病历 EasyCase 0.4.14(20261231006) — 正式版

版本号：0.4.14(20261231006)
更新内容：
【修复】病历页操作标签（「标记为已完成」「导出 / 复制」「拍照识病历」「AI 审核」等 ActionChip）底色改为渐变填满整个圆润胶囊液滴外轮廓，不再被限制在内部区域；点击涟漪与边框水波保持生效。
【优化】选择标签（界面材质、年龄单位、性别等）保留固定打钩位、主题色整块渐变填充与复选框同款弹簧打钩动画。
【优化】液态玻璃按钮/容器/标签点击涟漪与边框水波、深色模式纯黑背景与文字跟随主题、外观预览圆角卡片、主页导航去默认涟漪并暂停拖动隐藏。
说明：本正式版与 0.4.14 同版次（build 20261231006），主要界面改动在 Android，Windows 同步版本号。

## 详细说明
- 病历页操作标签（ActionChip，如「标记为已完成」「导出 / 复制」「拍照识病历」「AI 审核」「一键正常」「上标选中」等）改为按胶囊外轮廓裁剪并绘制整块 `secondaryContainer` 83% 左右的渐变底色，颜色完整贴合圆润液滴边缘，不再像被限制在内部小标签里。
- 点击仍有触点涟漪、边框水波小水滴动画与按压缩放；移除默认黑色 ripple。

## 测试与验证
- Android `:app:testDebugUnitTest`：**31 项全部通过**，`:app:assembleRelease` 构建成功。
- Windows `CoreCheck`：**27 项全部通过**；Windows Release x64 构建与自包含发布成功（529 个文件）。

## 下载

| 平台 | 文件 | 说明 |
| --- | --- | --- |
| Android 8.0+ | `easycase-0.4.14-android.zip` | ZIP 内含 `easycase-0.4.14.apk`（58,409,333 字节） |
| Windows 10/11 x64 | `easycase-0.4.14-windows-x64.zip` | 自包含运行时，解压后运行 `EasyCase.exe`（529 个文件） |
| 液态玻璃模板 | `docs/liquid-glass-template.html` | 独立 HTML/CSS/JS 模板 |

校验值：

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.14-android.zip` | 34,509,985 | `eefc9c2090bccfc6b0da2b8aed5ebd3a9e13682b7b87f7a9db1f743eb9dde0dd` | `ac371cbbd95f4ad65408c21a8416bb43` |
| `easycase-0.4.14-windows-x64.zip` | 95,719,004 | `20e00691492a7cbdd43cb94dbce7d7ec938d151d4cea444fad42a3d8a66f2cd7` | `ebda3369ab19cef87cb8be2a6060278c` |

说明：本版本为正式版（stable），版本号仍为 0.4.14，build 更新为 20261231006。
