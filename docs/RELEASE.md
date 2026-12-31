# 发布、校验与自动更新

本文档说明易病历 EasyCase 的版本号规则、构建打包、S3 与 GitHub 双源上传、Release-Pages 配置以及客户端自动更新流程。**所有密钥（S3 AK/SK、发布页管理口令）只通过环境变量或交互方式提供，不写入仓库与文档。**

## 1. 版本号规则

统一展示格式：`主版本.次版本.修订(YYYYMMDD当日序号)`，例如 `0.1.0(20261227001)`。

| 位置 | 字段 | 当前值 | 说明 |
| --- | --- | --- | --- |
| `version.properties` | `versionName` | `0.4.14` | 语义化版本 |
| `version.properties` | `buildNumber` | `20261231006` | 12 位：日期 + 当日序号（001 起） |
| `android/app/build.gradle.kts` | `versionName` | 读取 `versionName` | 展示版本 |
| `android/app/build.gradle.kts` | `versionCode` | `2026123101` | 由 buildNumber 计算：`(buildNumber/1000)*100 + (buildNumber%1000)`，满足 Android 上限 2,100,000,000 |
| `android/app/build.gradle.kts` | `BuildConfig.BUILD_NUMBER` | `20261231006` | 传给更新检查的 `currentBuild` |
| `windows/EasyCase/EasyCase.csproj` | `Version` / `InformationalVersion` | `0.4.14` / `0.4.14(20261231006)` | 关于页与安装信息 |
| `windows/EasyCase/Core/UpdateService.cs` | `CurrentVersion` / `CurrentBuild` | `"0.4.14"` / `20261231006L` | 传给更新检查 |

发新版时需要同步修改以上位置（`version.properties`、Gradle 中的 versionName 默认值无需改，脚本读取 properties；Windows 两处需手改），并在发布页与 GitHub Release 中使用同一个版本号。

## 2. 构建与打包

### Android

```bash
cd android
./gradlew :app:testDebugUnitTest :app:assembleRelease
# 产物：android/app/build/outputs/apk/release/app-release.apk
```

将 APK 重命名并压缩为 ZIP（缤纷云禁止 `.apk` 直链下载，自动更新下载的也是 ZIP，由客户端解压出 APK）：

```bash
cp android/app/build/outputs/apk/release/app-release.apk /tmp/easycase-0.1.0.apk
python - <<'PY'
import zipfile
with zipfile.ZipFile('release/easycase-0.1.0-android.zip', 'w', zipfile.ZIP_DEFLATED) as z:
    z.write('/tmp/easycase-0.1.0.apk', 'easycase-0.1.0.apk')
PY
```

### Windows（x64，非打包，自包含）

```bash
cd windows/tools/CoreCheck && dotnet run -c Release        # 核心规则 + 标准病历 PDF/PNG 渲染测试
cd ../../EasyCase
dotnet build EasyCase.csproj -c Release -p:Platform=x64
dotnet publish EasyCase.csproj -c Release -p:Platform=x64 -r win-x64 --self-contained true -o publish/win-x64
# 关键：publish 不会带上编译后的 XAML 资源，需从 build 输出复制，否则启动崩溃
BIN=bin/x64/Release/net9.0-windows10.0.26100.0
cp $BIN/{App,MainWindow,Styles}.xbf $BIN/EasyCase.pri publish/win-x64/
mkdir -p publish/win-x64/Pages && cp $BIN/Pages/*.xbf publish/win-x64/Pages/
rm -f publish/win-x64/EasyCase.pdb
```

压缩为 `release/easycase-0.1.0-windows-x64.zip`（ZIP 根目录直接包含 `EasyCase.exe` 与运行时文件，解压即用）。

### 校验值

打包后生成/更新 `release/checksums.json`（SHA-256、MD5、字节数）：

```bash
sha256sum release/easycase-0.1.0-*.zip
md5sum release/easycase-0.1.0-*.zip
```

0.1.0(20261227001) 产物：

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.1.0-android.zip` | 33,672,339 | `63bd7e670cdb87cd39f07548d4d0dea42bf73ecb45c8f19ac9fbec1de7a8f541` | `0781906c4d3992dd711556b3040a03f0` |
| `easycase-0.1.0-windows-x64.zip` | 95,473,955 | `f2ab80a98b8b8093e83f0e8ff3fa3f342113172d9337b2204c4874b5a882ab67` | `dc3b64642edb35884c47fb8f2038c60f` |

> `release/*.zip`、`*.apk` 在 `.gitignore` 中忽略，不提交到 Git 仓库；只提交 `release/checksums.json`、`docs/release-notes-*.md` 等文本。

## 3. 缤纷云 S3（主下载源）

- 桶：`software-release`，端点：`s3.bitiful.net`，区域：`cn-east-1`
- 项目前缀：`easycase/`，公网访问地址：`https://software-release.s3.bitiful.net/easycase/<文件名>`
- 上传脚本 `tools/upload_s3.py` 使用 AWS Signature V4，凭证只从环境变量读取：

```bash
export S3_AK='...'   # 子用户 release 的 Access Key
export S3_SK='...'   # Secret Key（不要写入脚本/文档/命令历史）
# 注意：脚本内部已固定 PREFIX="easycase/"，remote 参数只写文件名，不要再加 easycase/ 前缀，
# 否则会上传到 easycase/easycase/<文件名> 导致正式地址 404。
python tools/upload_s3.py \
  release/easycase-0.2.0-android.zip easycase-0.2.0-android.zip \
  release/easycase-0.2.0-windows-x64.zip easycase-0.2.0-windows-x64.zip
```

脚本连接超时为 900 秒（大文件上传较慢）；上传后**必须**用 `curl -I` 核对正式地址 `https://software-release.s3.bitiful.net/easycase/<文件名>` 返回 `200` 以及 `Content-Length` 与 `ETag`（等于 MD5），不要只看脚本打印的 HTTP 200。

## 4. GitHub 仓库与 Release（镜像源）

- 仓库：<https://github.com/TheTianQiong/EasyCaseForMedicalStudent>（公开，`main` 分支）
- 本机推送：`github.com:443` 可能被重置，`origin` 使用 SSH 443：

```bash
git remote set-url origin ssh://git@ssh.github.com:443/TheTianQiong/EasyCaseForMedicalStudent.git
git push origin main
```

- 推荐先创建**草稿** Release，再逐个上传 ZIP（`gh` 已登录 TheTianQiong）。95 MB 的 Windows 包直传 `uploads.github.com` 可能因网络中断报 `HTTP 408: Upload body timed out due to inactivity`；若直接用一条 `gh release create` 带两个资产，失败时 gh 会**连同已上传的资产一起删除草稿**，因此分步执行并重试：

```bash
gh release create v0.1.0 --draft \
  --repo TheTianQiong/EasyCaseForMedicalStudent --target main \
  --title "易病历 EasyCase 0.1.0(20261227001)" \
  --notes-file docs/release-notes-0.1.0.md

gh release upload v0.1.0 release/easycase-0.1.0-android.zip --repo TheTianQiong/EasyCaseForMedicalStudent --clobber
# 失败（408/超时）就重试；可重复执行
gh release upload v0.1.0 release/easycase-0.1.0-windows-x64.zip --repo TheTianQiong/EasyCaseForMedicalStudent --clobber

# 两个资产都上传完成后再发布
gh release edit v0.1.0 --draft=false --repo TheTianQiong/EasyCaseForMedicalStudent
gh release view v0.1.0 --repo TheTianQiong/EasyCaseForMedicalStudent --json isDraft,assets
```

- 资产地址：`https://github.com/TheTianQiong/EasyCaseForMedicalStudent/releases/download/v0.1.0/<文件名>`。
- 如 GitHub 直传反复失败，主源缤纷云 S3 不受影响；可稍后重试或通过代理上传，最后用 `gh release view` 核对 `size` 与 `digest`（`sha256:...`）。

## 5. Release-Pages 发布页配置

- 站点：<https://release.878624.xyz>，应用页：<https://release.878624.xyz/easycase>
- 源码项目：`C:\Users\Tian_Qiong\Desktop\Projects\Release-Pages`（结构：`config → apps[] → channels[] → platforms[] → downloads[]`）
- 管理接口：`GET/PUT https://release.878624.xyz/api/admin/config`，请求头 `Authorization: Bearer <发布页管理口令>`；PUT 体为 `{"config": {...}}`。口令由用户提供，不写入仓库；用 `curl --data-binary @file` 提交避免中文编码问题，修改前先 GET 备份现有配置。
- 0.1.0 的应用条目要点（`C:\tmp\easycase_app.json` 为生成结果示例，不提交）：
  - `id: "easycase"`，`name: "易病历 EasyCase"`，`accentColor: "#0F766E"`，`homepage/repoUrl` 指向 GitHub 仓库，`enabled: true`
  - 渠道：`stable`（正式版）、`beta`（测试版），均 `enabled`，版本 `0.1.0` / build `20261227001` / `releaseDate: 2026-12-27`，`forceUpdate: false`，`minSupportedVersion: "0.1.0"`（低于 0.1.0 的版本会被强制更新）
  - 平台：`android` 与 `windows`
    - Android 下载：`s3-android-zip`（primary，`https://software-release.s3.bitiful.net/easycase/easycase-0.1.0-android.zip`）+ `github-android-zip`（备用）
    - Windows 下载：`s3-win-zip`（primary，`https://software-release.s3.bitiful.net/easycase/easycase-0.1.0-windows-x64.zip`）+ `github-win-zip`（备用）
    - 每个下载项均带 `sha256` / `md5` / `size`，与 `release/checksums.json` 一致

### 更新检查接口

```
GET https://release.878624.xyz/api/v1/check?app=easycase&platform=android|windows&channel=stable|beta&currentVersion=0.1.0&currentBuild=20261227001
GET https://release.878624.xyz/api/v1/latest?app=easycase
```

返回关键字段：

| 字段 | 说明 |
| --- | --- |
| `latestVersion` / `latestBuild` | 渠道最新版本与构建号 |
| `updateAvailable` | 将 `(latestVersion, latestBuild)` 与 `(currentVersion, currentBuild)` 比较 |
| `forceUpdate` | 渠道 `forceUpdate` 为真，或 `currentVersion` 低于 `minSupportedVersion`（仅当有更新时生效） |
| `download` | 主下载项（primary）：`url`、`sha256`、`md5`、`size` |
| `downloads` | 该平台全部下载项，客户端按顺序尝试下载，失败自动切换镜像 |
| `channels` | 该应用所有启用的渠道（用于设置页展示） |
| `notes` / `releaseDate` | 更新说明与发布日期（更新弹窗展示） |

验证示例（0.1.0 已发布时）：

- `currentVersion=0.1.0&currentBuild=20261227001` → `updateAvailable=false`
- `currentVersion=0.0.9&currentBuild=20261226001` → `updateAvailable=true`，`download.url` 为主源 S3 地址且哈希、大小正确
- `channel=beta` 返回 `channelLabel=测试版`

### 发新版本时更新发布页

1. 准备好新 ZIP 并上传 S3 与 GitHub Release（tag `v<versionName>`）；
2. `GET /api/admin/config` 获取配置并备份；
3. 修改 `easycase` 渠道下的 `version`、`build`、`releaseDate`、`notes` 与各平台的 `url`/`sha256`/`md5`/`size`（测试版先更新 `beta` 渠道，稳定后同步到 `stable`）；
4. `PUT /api/admin/config`，确认响应 `ok: true` 且 `warnings` 为空；
5. 用 `/api/v1/check` 分别验证“同版本无更新 / 旧版本有更新 / beta 渠道”。

## 6. 客户端更新行为

- **Android**（`core/UpdateClient.kt`）：启动 1.5 秒后自动检查（可在设置关闭）→ 下载 ZIP（失败依次尝试 `downloads` 中的镜像）→ 校验 SHA-256 → 解压出 APK → 通过 FileProvider 调起系统安装器。首次需在系统里允许 EasyCase“安装未知应用”；旧版本也会被新版本覆盖升级，病历数据保留。
- **Windows**（`Core/UpdateService.cs`、`UpdateDialog.cs`）：启动 2.5 秒后静默检查 → 弹窗显示版本与更新说明 → 下载 ZIP → 校验 SHA-256 → 解压到临时目录 → 生成 PowerShell 脚本（等待进程退出、`robocopy` 覆盖安装目录、重启 `EasyCase.exe`）并退出当前进程。若安装目录不可写，需要用户将程序放在可写目录或手动解压覆盖；病历数据位于 `%LOCALAPPDATA%\EasyCase`，不受更新影响。
- 渠道与自动检查：Android 在 `设置 → 版本与更新`，Windows 在 `设置 → 版本与更新`，默认 `stable`、自动检查开启。

## 7. 发布检查清单

- [ ] `python tools/build_catalog.py` 通过并提交 catalog 变更
- [ ] Android `:app:testDebugUnitTest :app:assembleRelease` 通过
- [ ] Windows `CoreCheck` 测试通过，自包含 publish 已复制 `.xbf`/`.pri` 并实测启动
- [ ] 版本号四处一致（`version.properties`、`.csproj`、`UpdateService.cs`、发布页）
- [ ] `release/checksums.json` 与 `docs/release-notes-<version>.md` 更新并提交
- [ ] ZIP 上传 S3 + GitHub Release，`curl -I`/资产列表核对大小与哈希
- [ ] Release-Pages 配置 PUT 成功，`/api/v1/check` 三组验证通过
- [ ] 仓库中无密钥（`git grep -iE "S3_AK|S3_SK|Bearer|secret"` 人工复核）

## 8. 0.2.0(20261227002) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.2.0-android.zip`（内含 `easycase-0.2.0.apk`，57,974,341 字节） | 34,066,829 | `1508acc05f0e483440217938c887f416967117468c94342a0d683ef7a309880e` | `80d77d201757b269b894a5870cdb6776` |
| `easycase-0.2.0-windows-x64.zip`（528 个文件，自包含 x64） | 95,610,139 | `da2feb07ae86abfa1a4a8dd679ac49ab89d67735ca063df4d01b3c9c91f423f4` | `5182e088948d2ff0bf4ba19af52f879b` |

- 版本号：`0.2.0(20261227002)`；Android `versionCode=2026122702`；构建日期 2026-12-27（当日第 2 个版本）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.2.0-android.zip`、`.../easycase-0.2.0-windows-x64.zip`。
- GitHub Release：`v0.2.0`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.2.0` / build `20261227002`，`releaseDate: 2026-12-27`，`minSupportedVersion: "0.1.0"`（0.1.0 用户会收到可选更新，不会被强制），下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- Windows 发布包新增 `QRCoder.dll`（二维码生成）；publish 后仍需复制 `App.xbf`、`MainWindow.xbf`、`Styles.xbf`、`EasyCase.pri` 与 `Pages/*.xbf`，并确认 `Assets/terms.json`、`Assets/catalog.json` 已随包发布。
- 校验命令示例：`curl -sSI https://software-release.s3.bitiful.net/easycase/easycase-0.2.0-android.zip | grep -iE "HTTP|content-length|etag"`。

## 9. 0.3.0(20261228001) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.0-android.zip`（内含 `easycase-0.3.0.apk`，58,007,365 字节） | 34,101,235 | `fd9b69a45d128665a2b7e238ea3360ad2fecdd75c11c05b1fe78c6c04090476c` | `dbc40287dc3c88fc7463f818ba66be06` |
| `easycase-0.3.0-windows-x64.zip`（528 个文件，自包含 x64） | 95,624,125 | `d4da326abdcd226b1fe3bed3b67b808fc266485f147ec98c754828bea8e77f87` | `1c79f21b6f8c60df6e22e53b56f0dacd` |

- 版本号：`0.3.0(20261228001)`；Android `versionCode=2026122801`；构建日期 2026-12-28（当日第 1 个版本）。
- 主要变更：标准入院记录版式重做与 300 DPI 高清导出、模板自定义模块（案例摘要等）、现病史示例 `{{num}}` 数字占位与数字键盘快捷输入、AI 智能问诊 `choice` 选项直接下一步（详见 `docs/release-notes-0.3.0.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.0-android.zip`、`.../easycase-0.3.0-windows-x64.zip`。
- GitHub Release：`v0.3.0`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.0` / build `20261228001`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.3.0.json`。

## 10. 0.3.1(20261228002) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.1-android.zip`（内含 `easycase-0.3.1.apk`，58,023,749 字节） | 34,108,727 | `9e279162163f4852315387c78142060f909a344790f4a3042e87255b4146cd33` | `152361f51f9a84d9c1aea6f6935243af` |
| `easycase-0.3.1-windows-x64.zip`（528 个文件，自包含 x64） | 95,627,302 | `39598ae143eff4a721cad4b1a833e947336a666e7268a7813a6b5d39d8bbb4ea` | `61254bbf83e74f763f7feb85b8663290` |

- 版本号：`0.3.1(20261228002)`；Android `versionCode=2026122802`；构建日期 2026-12-28（当日第 2 个版本）。
- 主要变更：标准入院记录版式调整——基本信息两栏表格、正文单栏「标题：内容」行内加粗、体格检查/专科情况/辅助检查居中、生命体征 4 栏表格、初步诊断与签名整体靠右（详见 `docs/release-notes-0.3.1.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.1-android.zip`、`.../easycase-0.3.1-windows-x64.zip`。
- GitHub Release：`v0.3.1`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.1` / build `20261228002`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.3.1.json`。


## 11. 0.3.2(20261228003) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.2-android.zip`（内含 `easycase-0.3.2.apk`，58,040,133 字节） | 34,136,104 | `5361756706e68805798ed512e43ce7c3b3db558ef5c206953de29a78efcbe810` | `fc1a331a3e4f5be409f784df8e52bb2e` |
| `easycase-0.3.2-windows-x64.zip`（529 个文件，自包含 x64） | 95,636,423 | `4a78af0ead9766804f99bf6fb4952c0e4cdf9ccb530c90897ba8ecd7f4256114` | `dafec4264eb2588c00bf770f166be2fc` |

- 版本号：`0.3.2(20261228003)`；Android `versionCode=2026122803`；构建日期 2026-12-28（当日第 3 个版本）。
- 主要变更：AI 引导式问诊改为独立页面（Windows `Pages/ConsultPage`，Android `ConsultScreen`），一问一答、严格限定现病史范围、避免重复提问（本地 `ConsultRules` 检测并自动重试一次），实时可编辑现病史草稿每轮更新并保存到 `_consult.draft`（详见 `docs/release-notes-0.3.2.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.2-android.zip`、`.../easycase-0.3.2-windows-x64.zip`。
- GitHub Release：`v0.3.2`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.2` / build `20261228003`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- Windows 发布包新增 `Pages/ConsultPage.xbf`（529 个文件）；校验值同时保存在 `release/checksums-0.3.2.json`。


## 12. 0.3.3(20261228004) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.3-android.zip`（内含 `easycase-0.3.3.apk`，58,040,133 字节） | 34,140,616 | `c7df16b7fe908cf474961b9fe7b9e53a5808c9ce9fc3b72bb7df099a2a7298f3` | `3588f55eeb3a561a0dcc9f167683dcb1` |
| `easycase-0.3.3-windows-x64.zip`（529 个文件，自包含 x64） | 95,638,897 | `2ac67d9e9fcc9ba9c6a7ba8b74a980c704eaab254e2165a198d606235550cb35` | `3a283a983f152a1ff0c833d0c798c906` |

- 版本号：`0.3.3(20261228004)`；Android `versionCode=2026122804`；构建日期 2026-12-28（当日第 5 个版本）。
- 主要变更：修复 AI 引导式问诊后期重复提问循环——`ConsultRules` 新增现病史维度识别与二元组相似度、重试后仍重复时本地改用未覆盖维度问题或自动结束、最多 8 问强制结束（详见 `docs/release-notes-0.3.3.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.3-android.zip`、`.../easycase-0.3.3-windows-x64.zip`。
- GitHub Release：`v0.3.3`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.3` / build `20261228004`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.3.3.json`。

## 13. 0.3.5(20261228006) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.5-android.zip`（内含 `easycase-0.3.5.apk`，58,056,517 字节） | 33,262,673 | `e5103a3ede8723e7a55d52ba5bf4ca08076651bc3f20fb8dd38bfe4e463657ce` | `a6577cd8d91149961fb94de5806aea28` |
| `easycase-0.3.5-windows-x64.zip`（529 个文件，自包含 x64） | 95,640,464 | `e8cc6fbf8e11f6868f39b25ac11fff1a2264a7b893f51990b27f3c7843b0a465` | `ddb2b28bff15ce6fd66e5801a0a2552e` |

- 版本号：`0.3.5(20261228006)`；Android `versionCode=2026122806`；构建日期 2026-12-28（当日第 10 个版本）。
- 主要变更：去除基本信息中间与下方分割线；生命体征表格改为内外均无框；上方「初步诊断」改为与诊断依据左对齐，并在诊疗计划后新增整体靠右的「初步诊断」与医师签名左平齐；点击分享/导出可先预览标准病历图片（Android 预览并分享 300 DPI 图片，Windows 预览并保存 PNG/PDF 或进入更多导出）；修复 Android 设置内查看使用条款因嵌套滚动约束导致的闪退（`TermsBody` 支持 `scrollable = false`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.5-android.zip`、`.../easycase-0.3.5-windows-x64.zip`。
- GitHub Release：`v0.3.5`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.5` / build `20261228006`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.3.5.json`。

## 14. 0.3.6(20261228007) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.6-android.zip`（内含 `easycase-0.3.6.apk`，58,072,901 字节） | 33,286,364 | `cf7a98c7a6b24f4a8224f09df267a65d76bf2425982ec3f2c428ec0f3556d7a6` | `d2436a055d83e6d288da99f2714bd783` |
| `easycase-0.3.6-windows-x64.zip`（530 个文件，自包含 x64） | 95,760,813 | `6628aa7c6a86a9858db4890bed041e49c10532119a5d5a0715e4a1085534404b` | `05959cc32f9d85979e5ed310c8f86531` |

- 版本号：`0.3.6(20261228007)`；Android `versionCode=2026122807`；构建日期 2026-12-28（当日第 10 个版本）。
- 主要变更：新增两端统一运行日志与用户操作记录（设备/版本/内存/存储/屏幕/电池等运行信息、生命周期与页面导航、病历操作、AI/OCR/语音/同步/更新/导出关键节点、崩溃堆栈），`LogRedactor` 对密钥、Token、手机号、身份证号、邮箱及病历正文等自动脱敏；Android 与 Windows 设置新增「运行日志」页，支持查看、复制、分享/导出 txt、清空（Windows 另支持打开日志文件夹）；日志按天写入、2 MB 轮转、最多保留 7 个文件（详见 `docs/release-notes-0.3.6.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.6-android.zip`、`.../easycase-0.3.6-windows-x64.zip`。
- GitHub Release：`v0.3.6`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.6` / build `20261228007`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.3.6.json`。

## 15. 0.3.7(20261228008) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.7-android.zip`（内含 `easycase-0.3.7.apk`，58,114,353 字节） | 33,312,835 | `83ce637d070f41a7f7869b590a929e19ff19811d27964506c6c3f55bb1223775` | `7afb741fa690cfd97b4c17ae9c440396` |
| `easycase-0.3.7-windows-x64.zip`（529 个文件，自包含 x64） | 95,666,810 | `e4e399fb9ac76495e608cd55da5acfd4b80f4999abbf35db88226477e8d7e565` | `ec0593cd4b9ae78c964a5b8901bf19bb` |

- 版本号：`0.3.7(20261228008)`；Android `versionCode=2026122808`；构建日期 2026-12-28（当日第 10 个版本）。
- 主要变更：标准病历生命体征 4 栏无框分栏改为行内加粗「**体温（T）：**36.5℃」格式（全角括号与加粗标签）；全面补全体格检查字段（一般情况、皮肤黏膜、浅表淋巴结、头部（头颅/眼/耳/鼻/口腔）、颈部、胸廓、肺脏、心脏、腹部、腹部器官、肛门直肠、外生殖器、脊柱四肢、神经系统），带正常描述与快捷异常短语；科室模板页新增「定制体格检查」编辑器，可按本院格式自定义章节标题、字段增删/排序/名称/必填/类型/一键正常默认值/快捷短语，本机保存并支持恢复默认（详见 `docs/release-notes-0.3.7.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.7-android.zip`、`.../easycase-0.3.7-windows-x64.zip`。
- GitHub Release：`v0.3.7`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.7` / build `20261228008`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.3.7.json`。

## 16. 0.3.8(20261228009) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.8-android.zip`（内含 `easycase-0.3.8.apk`，58,147,121 字节） | 33,356,717 | `f3668e53c0e2827fc7a3cd721701d875b9ac74eab9a10193702260652dea2c8e` | `b1e13112dc5f60dca98c0a488f8d8dc7` |
| `easycase-0.3.8-windows-x64.zip`（529 个文件，自包含 x64） | 95,679,651 | `7251df3f49560afa41efcaa155697bacfa3723a0169382c462974fd3381c3059` | `64ce823fa3f9646926fe5f4c17eec544` |

- 版本号：`0.3.8(20261228009)`；Android `versionCode=2026122809`；构建日期 2026-12-28（当日第 10 个版本）。
- 主要变更：修复 Android 病历内容页底部黑色遮挡条（全窗口主题背景 + 导航栏颜色统一）与 AI 助手滑到底部持续抖动（改为底部对齐 Dialog，移除 ModalBottomSheet 嵌套滚动）；两端 AI 设置新增 AI 使用情况统计（总量/命中率/输入输出字符/采纳率/耗时 + 柱状/折线/圆饼图 + 按模板统计）；同步新增云端删除墓碑 `deleted.json` 与本地墓碑，删除病历后不再被同步重新下载（详见 `docs/release-notes-0.3.8.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.8-android.zip`、`.../easycase-0.3.8-windows-x64.zip`。
- GitHub Release：`v0.3.8`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.8` / build `20261228009`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.3.8.json`。


## 17. 0.3.9(20261228010) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.3.9-android.zip`（内含 `easycase-0.3.9.apk`，58,179,889 字节） | 33,388,138 | `3d8d326fe6dc57541e8bd4e1a84ca64ddfb57d74cc69458d63088f4ec3f47096` | `173dbb0f48fa1effffdefeb0185b0781` |
| `easycase-0.3.9-windows-x64.zip`（529 个文件，自包含 x64） | 95,705,645 | `90261dbedf875654e7bc2a4be5a72d1c3171fec88b0d8bb1c33a0ecbeecb8940` | `f0ff4e4c4ce14ac3435b0f1c0050f665` |

- 版本号：`0.3.9(20261228010)`；Android `versionCode=2026122810`；构建日期 2026-12-28（当日第 10 个版本）。
- 主要变更：修复 Windows「检查更新」点击无反应（移除启动静默检查阻塞、手动检查进度弹窗/可取消/失败原因、10 秒超时 + GitHub Releases 备用源）；两端 AI 智能问诊入口移至主诉与现病史之间并扩展为一次会话采集现病史/专科问诊/既往史/个人史/婚育史/家族史等，分章节草稿一次性写入；现病史引导式采集默认收起；模板定制从体格检查扩展到任意内置章节（`override.<sectionId>`）；同步与备份新增在线病历管理（图表区分仅本地/仅云端/一致/不一致，显示本地与云端修改时间，支持上传/拉取/删除）（详见 `docs/release-notes-0.3.9.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.3.9-android.zip`、`.../easycase-0.3.9-windows-x64.zip`。
- GitHub Release：`v0.3.9`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.3.9` / build `20261228010`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.3.9.json`。


## 18. 0.4.0(20261228011) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.0-android.zip`（内含 `easycase-0.4.0.apk`，58,212,661 字节） | 33,408,315 | `bc9f0fdbe29e6cb71aac746a9fcaad088550d69a936226fed284b8eebbdfddee` | `886394d70b31a38a2b557994b524f2ee` |
| `easycase-0.4.0-windows-x64.zip`（529 个文件，自包含 x64） | 95,713,850 | `453b8cfdc06668e25e815d2adebe2749f319e211b9ff386e0f894f84d3205090` | `ff0d70614d0f8cbbef4909c66198031a` |

- 版本号：`0.4.0(20261228011)`；Android `versionCode=2026122811`；构建日期 2026-12-28（当日第 11 个版本）。
- 主要变更：新增 AI 用量同步（云端 `ai-usage.json`，按设备快照合并，各设备仅更新自身条目并跨设备汇总）；AI 使用情况统计新增「使用设备情况」（按设备调用量圆饼图 + 设备卡片：名称/平台/本机标识/调用次数/占比/成功失败/输入输出字符/耗时/最近使用与同步时间）；「设置 → 关于」新增项目信息（GitHub 仓库、发布页、问题反馈）与作者信息（TheTianQiong / GitHub 主页）；同步与备份新增「同步 AI 使用统计」开关（默认开启），扫码同步码附带该开关（详见 `docs/release-notes-0.4.0.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.0-android.zip`、`.../easycase-0.4.0-windows-x64.zip`。
- GitHub Release：`v0.4.0`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.0` / build `20261228011`，`releaseDate: 2026-12-28`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.4.0.json`。


## 19. 0.4.1(20261229001) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.1-android.zip`（内含 `easycase-0.4.1.apk`，58,229,045 字节） | 34,323,659 | `c808247db95824335e5c34e7021abd8c058b657928aabf2873543b65cc3824c7` | `f75fc0c608ab68fd1489c44e7e4f2f70` |
| `easycase-0.4.1-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,869 | `a8860dc6f16979bc619660c006796f3e2b3d75031858e91b61ef7b72a111d85a` | `44cc70a2f69564786125fccceef7df5a` |

- 版本号：`0.4.1(20261229001)`；Android `versionCode=2026122901`；构建日期 2026-12-29（当日第 1 个版本）。
- 主要变更：病历填写页新增右侧一级/二级滑动导航条（点按/上下滑动跳转大项，按住向左滑或长按展开小项面板并点击定位字段）；章节、字段、常用预填项支持多层收起/展开（预填项默认收起），快捷操作区新增「收起全部/展开全部」；长文本字段新增「窗口编辑」弹窗（大文本输入、字数统计、Windows 语音输入），同步更新字段摘要（详见 `docs/release-notes-0.4.1.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.1-android.zip`、`.../easycase-0.4.1-windows-x64.zip`。
- GitHub Release：`v0.4.1`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.1` / build `20261229001`，`releaseDate: 2026-12-29`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.4.1.json`。


## 20. 0.4.2(20261229002) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.2-android.zip`（内含 `easycase-0.4.2.apk`，58,229,045 字节） | 34,325,184 | `132dbaa1e940b556ea178e93a2085b5f89d58b4868e3617e7967cb09e9eabbf5` | `dd08d03a775f749cd5f567c94e502ac5` |
| `easycase-0.4.2-windows-x64.zip`（529 个文件，自包含 x64） | 95,718,015 | `7a24fa56a9a93398bdf23610fe563eeb71821a353156e1d0c6b5e6a488502b08` | `bd0e0887892a0ee15bd80a69a7bb77dc` |

- 版本号：`0.4.2(20261229002)`；Android `versionCode=2026122902`；构建日期 2026-12-29（当日第 2 个版本）。
- 主要变更：字段标题移除「预填 X」标记；Android 右侧滑动条默认隐藏且不占用表单宽度，仅在滑动页面时临时显示并自动收起；Windows 删除右侧滑动导航条，保留并完善左侧病历目录（章节箭头展开字段小项、已填 ✓、点击字段展开并定位、当前章节高亮）（详见 `docs/release-notes-0.4.2.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.2-android.zip`、`.../easycase-0.4.2-windows-x64.zip`。
- GitHub Release：`v0.4.2`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.2` / build `20261229002`，`releaseDate: 2026-12-29`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.4.2.json`。


## 21. 0.4.3(20261229003) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.3-android.zip`（内含 `easycase-0.4.3.apk`，58,245,429 字节） | 34,334,049 | `06559b8ec3c0ddeb785d209c6a6f2b89f5821e9dd3f9243398d41f18bf9187b8` | `0361fee66891478ee8c71a557f432f55` |
| `easycase-0.4.3-windows-x64.zip`（529 个文件，自包含 x64） | 95,718,083 | `67ee60b049073179c71e3b26e3edec99769b3bdbca7305dac790253f070a4132` | `745d804e0f7dc342f6c33683dbf81663` |

- 版本号：`0.4.3(20261229003)`；Android `versionCode=2026122903`；构建日期 2026-12-29（当日第 3 个版本）。
- 主要变更：Android 病历导航收起为「索」字窄入口（30dp，悬浮不占宽度），点击后动画展开并支持二级小项；未选中导航栏透明度可在「设置 → 外观」调节（15%–100%，本机保存）；页面切换/底部导航栏/导航显隐/章节字段预填折叠/按钮按压缩放等动画；Windows 页面切换与目录/表单布局过渡（详见 `docs/release-notes-0.4.3.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.3-android.zip`、`.../easycase-0.4.3-windows-x64.zip`。
- GitHub Release：`v0.4.3`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.3` / build `20261229003`，`releaseDate: 2026-12-29`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.4.3.json`。


## 22. 0.4.4(20261229004) 发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.4-android.zip`（内含 `easycase-0.4.4.apk`，58,261,813 字节） | 34,351,716 | `c82aef481c44f276d82abf5fa81e5f34eb831d559dde59b51700b368c7eb11bd` | `e9b06567544d94062c0f1c83854edc2d` |
| `easycase-0.4.4-windows-x64.zip`（529 个文件，自包含 x64） | 95,718,051 | `af04eb27c90e1c0a1d1a75ca72cd8d1160f1a4e826869e662cbdd362fd8c8cf5` | `aa0ea7ba1d487751fb61a26cf247c25d` |

- 版本号：`0.4.4(20261229004)`；Android `versionCode=2026122904`；构建日期 2026-12-29（当日第 5 个版本）。
- 主要变更：Android 病历导航移除「索」字，改为可选「单字导航条」（信/主/现/专/既/个/婚/家/生/体/专/辅/诊/治…，默认）与「可拖动悬浮图标」两种样式；「设置 → 外观」新增界面材质（经典纯色/毛玻璃/液态玻璃）、OLED 尽力检测与纯黑模式（自动/开启/关闭）、病历导航栏样式选择；透明度对单字导航条空闲状态与悬浮图标生效；Windows 版本同步升级（无本次外观变更，仅版本号与发布产物更新）（详见 `docs/release-notes-0.4.4.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.4-android.zip`、`.../easycase-0.4.4-windows-x64.zip`。
- GitHub Release：`v0.4.4`（资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.4` / build `20261229004`，`releaseDate: 2026-12-29`，`minSupportedVersion: "0.1.0"`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.4.4.json`。


## 23. 0.4.5(20261230001) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.5-android.zip`（内含 `easycase-0.4.5.apk`，58,310,965 字节） | 34,408,127 | `9c47259a25c87d0dba42ff3924557c37ba0775116fe064fd74f83dc7fd51c4ab` | `6ca69147a76edc7b6a3ea49f20d30bf2` |
| `easycase-0.4.5-windows-x64.zip`（529 个文件，自包含 x64） | 95,718,920 | `433db596c2f1f103437e6447a422fad3915ebd0289a9eba3314f915aab1ce2ab` | `ba7f10bd70b4c2a400389600aa79f6d0` |

- 版本号：`0.4.5(20261230001)`；Android `versionCode=2026123001`；构建日期 2026-12-30（当日第 1 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版（stable）保持 `0.4.4(20261229004)`。主要变更：照片/PDF 实验室与影像学检查附件存档及解析、DeepSeek-OCR 官方配置加强、图片读取修复、OLED 检测修复、毛玻璃/液态玻璃视觉重做、AI/OCR/语音多供应商配置、正文上下标与科学记数法支持（详见 `docs/release-notes-0.4.5.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.5-android.zip`、`.../easycase-0.4.5-windows-x64.zip`。
- GitHub Release：`v0.4.5`（预发布 prerelease，资产同名，tag 目标 `main`）。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.5` / build `20261230001`，`releaseDate: 2026-12-30`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致；`stable` 保持 `0.4.4`。
- 校验值同时保存在 `release/checksums-0.4.5.json`。


## 24. 0.4.6-beta(20261230002) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.6-beta-android.zip`（内含 `easycase-0.4.6-beta.apk`，58,327,417 字节） | 34,414,258 | `0a0f8e150873e1afb554509cc0f45e22729f040ce161e33293324daf86b9a2cf` | `c750626f1a62e884018dbc661d17f201` |
| `easycase-0.4.6-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,045 | `f50361ec4d91a73d6a7c0cc38b07035b6985ad91e6612cf94dab0a474163985d` | `0843f6cdcd06149b89f0e62f028b45dc` |

- 版本号：`0.4.6-beta(20261230002)`；Android `versionName=0.4.6-beta`、`versionCode=2026123002`；构建日期 2026-12-30（当日第 2 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版（stable）保持 `0.4.4(20261229004)`。主要变更：AI/OCR/语音供应商改为常见服务商列表（已配置置顶、点击弹窗修改/删除、末尾新增配置）；毛玻璃/液态玻璃重做为仿 iOS 系统材质；新增动画效果开关；测试版版本号/文件名明确带 beta 标识（详见 `docs/release-notes-0.4.6-beta.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.6-beta-android.zip`、`.../easycase-0.4.6-beta-windows-x64.zip`。
- GitHub Release：`v0.4.6-beta`（预发布 prerelease，资产同名，tag 目标 `main`）。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.6-beta` / build `20261230002`，`releaseDate: 2026-12-30`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致；`stable` 保持 `0.4.4`。
- 校验值同时保存在 `release/checksums-0.4.6-beta.json`。


## 25. 0.4.6(20261230003) 正式版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.6-android.zip`（内含 `easycase-0.4.6.apk`，58,327,413 字节） | 34,423,793 | `0790f8159a6e2a61d8f962edef363ec92a6ad004b606f435d7abb82aeb3792bb` | `0d0876259fbe6395e21e0d0d26ca8c38` |
| `easycase-0.4.6-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,004 | `8e4d89a7b4041472b1872c80831acc1cba90959ceaca983e33eb8d72f0f81c12` | `273859aa4b9bdc60ecbef3bb12c2f45d` |

- 版本号：`0.4.6(20261230003)`；Android `versionCode=2026123003`；构建日期 2026-12-30（当日第 3 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.6(20261230003)`**。主要变更：毛玻璃/液态玻璃弹窗、底部面板与全屏上层窗口改为近不透明磨砂遮挡；单字导航条滚动出现、停止 3 秒自动隐藏，点击展开完整导航栏，选择或 3.5 秒无操作后自动收起；合并 0.4.6-beta 的供应商常见列表、弹窗编辑、iOS 风格材质、动画开关、实验室/影像附件、DeepSeek-OCR、OLED 检测、上下标等（详见 `docs/release-notes-0.4.6.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.6-android.zip`、`.../easycase-0.4.6-windows-x64.zip`。
- GitHub Release：`v0.4.6`（正式发布，资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.6` / build `20261230003`，`releaseDate: 2026-12-30`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.4.6.json`。


## 26. 0.4.7-beta(20261230005) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.7-beta-android.zip`（内含 `easycase-0.4.7-beta.apk`，58,343,801 字节） | 34,434,712 | `c48d32ea272cdc19b9fb651d171d7ec17ab9b154afa34a69942b738e2fa8c8de` | `5a073c7ceb03ca6038584dcd647bf8d7` |
| `easycase-0.4.7-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,049 | `428b14936d40af88e75f3c3ce439aa7ad163528b1e608152ea20b44f86ee1c68` | `34ccb302489f72604face44c8f7ddeaf` |

- 版本号：`0.4.7-beta(20261230005)`；Android `versionName=0.4.7-beta`、`versionCode=2026123005`；构建日期 2026-12-30（当日第 5 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版（stable）保持 `0.4.6(20261230003)`。主要变更：液态玻璃胶囊形底部导航栏（圆形/椭圆选中位、切换弹簧拉伸+水滴波纹、滑动页面边缘实时折射变化）、毛玻璃半透明底部导航栏、上层背景稍暗与页面微透（详见 `docs/release-notes-0.4.7-beta.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.7-beta-android.zip`、`.../easycase-0.4.7-beta-windows-x64.zip`。
- GitHub Release：`v0.4.7-beta`（预发布 prerelease，资产同名，tag 目标 `main`）。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.7-beta` / build `20261230005`，`releaseDate: 2026-12-30`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致；`stable` 保持 `0.4.6`。
- 校验值同时保存在 `release/checksums-0.4.7-beta.json`。


## 27. 0.4.8-beta(20261230010) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.8-beta-android.zip`（内含 `easycase-0.4.8-beta.apk`，58,343,801 字节） | 34,434,998 | `8414e12547e15be61f996fafc32ed982dd57f9b77cef3d2be26cc0510dd38b6d` | `44d1eefcdd70270c9b4faa0b1b1c301a` |
| `easycase-0.4.8-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,049 | `0215591c16cd9500f44a278ba202703a681cfacafbf0e42129b98f039f51fe83` | `076e4abae4bf89e0b5dd6e09d6713b24` |

- 版本号：`0.4.8-beta(20261230010)`；Android `versionName=0.4.8-beta`、`versionCode=2026123010`；构建日期 2026-12-30（当日第 10 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版（stable）保持 `0.4.6(20261230003)`。主要变更：液态玻璃组件内部透明、只在边缘绘制折射/高光并随滑动实时变化；主页仅保留悬浮胶囊导航栏、周边透明；选中液珠调大至 84×48dp 透明椭圆；修复测试版更新检查发送数字版本号导致 0.4.7->0.4.8-beta 不提示更新（改为发送带 `-beta` 的版本号）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.8-beta-android.zip`、`.../easycase-0.4.8-beta-windows-x64.zip`。
- GitHub Release：`v0.4.8-beta`（预发布 prerelease，资产同名，tag 目标 `main`）。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.8-beta` / build `20261230010`，`releaseDate: 2026-12-30`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致；`stable` 保持 `0.4.6`。
- 校验值同时保存在 `release/checksums-0.4.8-beta.json`。


## 28. 0.4.8(20261230011) 正式版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.8-android.zip`（内含 `easycase-0.4.8.apk`，58,343,797 字节） | 34,433,612 | `f1583960c2a957a412d9f5eac0c81becb11c5bfe27e5eed586dabe04b7c805b9` | `5f5d21d512e73c3233072b05eeebd3d2` |
| `easycase-0.4.8-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,012 | `3b60d783232cea35d58cac3ca01d57079cca4908fd201ebae63c4d70ebc97ee1` | `888c875c43270c8a0fac763298436d44` |

- 版本号：`0.4.8(20261230011)`；Android `versionCode=2026123011`；构建日期 2026-12-30（当日第 11 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.8(20261230011)`**。主要变更：合并 0.4.7-beta / 0.4.8-beta 全部测试内容（液态玻璃悬浮胶囊导航、透明边框折射与液珠水滴动画、毛玻璃底部导航、iOS 风格材质、动画开关、供应商常见列表等），并修复底部导航背后多余空背景层、增强液态玻璃边框可见度、主页支持左右滑动切换、主页面列表底部留白 120dp（详见 `docs/release-notes-0.4.8.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.8-android.zip`、`.../easycase-0.4.8-windows-x64.zip`。
- GitHub Release：`v0.4.8`（正式发布，资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.8` / build `20261230011`，`releaseDate: 2026-12-30`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.4.8.json`。


## 29. 0.4.9-beta(20261230016) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.9-beta-android.zip`（内含 `easycase-0.4.9-beta.apk`，58,360,185 字节） | 34,479,254 | `c9bbe34c3369312162bd582499b4f0a282991a22dd021e3383933f059ec3ba71` | `5f33dadc6c05958c2d0fa81f76b87020` |
| `easycase-0.4.9-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,048 | `d5aecd611f6c851f38fa8d43feca5795a02d429a6cfead60d66a77eeb2a4522c` | `0adc0a9fc8162d7009d054087ca7cfc2` |

- 版本号：`0.4.9-beta(20261230016)`；Android `versionName=0.4.9-beta`、`versionCode=2026123016`；构建日期 2026-12-30（当日第 12 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版（stable）保持 `0.4.8(20261230011)`。主要变更：DeepSeek-OCR 官方预设与 DeepSeek API 合并；液态玻璃开关水滴动画；病历导航栏液态玻璃样式与悬浮图标去阴影；版本与更新查看当前版本更新内容；开发者模式（连续点击版本号 5 次）与诊断工具（详见 `docs/release-notes-0.4.9-beta.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.9-beta-android.zip`、`.../easycase-0.4.9-beta-windows-x64.zip`。
- GitHub Release：`v0.4.9-beta`（预发布 prerelease，资产同名，tag 目标 `main`）。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.9-beta` / build `20261230016`，`releaseDate: 2026-12-30`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致；`stable` 保持 `0.4.8(20261230011)`。
- 校验值同时保存在 `release/checksums-0.4.9-beta.json`。


## 30. 0.4.9-beta(20261230016) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.9-beta-android.zip`（内含 `easycase-0.4.9-beta.apk`，58,360,185 字节） | 34,479,254 | `c9bbe34c3369312162bd582499b4f0a282991a22dd021e3383933f059ec3ba71` | `5f33dadc6c05958c2d0fa81f76b87020` |
| `easycase-0.4.9-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,048 | `d5aecd611f6c851f38fa8d43feca5795a02d429a6cfead60d66a77eeb2a4522c` | `0adc0a9fc8162d7009d054087ca7cfc2` |

- 版本号：`0.4.9-beta(20261230016)`；Android `versionCode=2026123016`；构建日期 2026-12-30（当日第 13 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版保持 `0.4.8(20261230011)`。主要变更：主页底部导航条与病历导航条加轻微阴影；病历导航条加宽；主页液态胶囊与页面卡片边距对齐并修正选中液珠居中偏移；开关开启状态主色增强；界面不再显示开发者模式入口提示（详见 `docs/release-notes-0.4.9-beta.md`）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.9-beta-android.zip`、`.../easycase-0.4.9-beta-windows-x64.zip`。
- GitHub Release：`v0.4.9-beta`（预发布 prerelease，资产同名，tag 目标 `main`）。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.9-beta` / build `20261230016`；`stable` 保持 `0.4.8(20261230011)`。


## 31. 0.4.9-beta(20261230016) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.9-beta-android.zip`（内含 `easycase-0.4.9-beta.apk`，58,376,569 字节） | 34,479,254 | `c9bbe34c3369312162bd582499b4f0a282991a22dd021e3383933f059ec3ba71` | `5f33dadc6c05958c2d0fa81f76b87020` |
| `easycase-0.4.9-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,048 | `d5aecd611f6c851f38fa8d43feca5795a02d429a6cfead60d66a77eeb2a4522c` | `0adc0a9fc8162d7009d054087ca7cfc2` |

- 版本号：`0.4.9-beta(20261230016)`；Android `versionCode=2026123016`；构建日期 2026-12-30（当日第 14 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版保持 `0.4.8(20261230011)`。主要变更：液态玻璃病历导航阴影减淡、主页底部导航阴影加深；主页底部导航向下滚动/暂停自动隐藏、向上滚动显示；底部导航液珠与开关滑块支持手势拖动；新增更新下载源选择（自动/缤纷云 S3/GitHub）。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.9-beta-android.zip`、`.../easycase-0.4.9-beta-windows-x64.zip`。
- GitHub Release：`v0.4.9-beta`（预发布 prerelease，资产同名，tag 目标 `main`）。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.9-beta` / build `20261230016`；`stable` 保持 `0.4.8(20261230011)`。


## 32. 0.4.9-beta(20261230016) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.9-beta-android.zip`（内含 `easycase-0.4.9-beta.apk`，58,376,569 字节） | 34,479,254 | `c9bbe34c3369312162bd582499b4f0a282991a22dd021e3383933f059ec3ba71` | `5f33dadc6c05958c2d0fa81f76b87020` |
| `easycase-0.4.9-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,048 | `d5aecd611f6c851f38fa8d43feca5795a02d429a6cfead60d66a77eeb2a4522c` | `0adc0a9fc8162d7009d054087ca7cfc2` |

- 版本号：`0.4.9-beta(20261230016)`；Android `versionCode=2026123016`；构建日期 2026-12-30（当日第 15 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版保持 `0.4.8(20261230011)`。主要变更：常用服务商不再重复选择预设，模型仅推荐不预填，模型配置页新增 API Key/文档快速跳转与分步教程；同时包含 build 14 的导航阴影/自动显隐/液珠拖动与下载源选择。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.9-beta` / build `20261230016`；`stable` 保持 `0.4.8(20261230011)`。


## 33. 0.4.9-beta(20261230016) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.9-beta-android.zip`（内含 `easycase-0.4.9-beta.apk`，58,392,953 字节） | 34,479,254 | `c9bbe34c3369312162bd582499b4f0a282991a22dd021e3383933f059ec3ba71` | `5f33dadc6c05958c2d0fa81f76b87020` |
| `easycase-0.4.9-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,048 | `d5aecd611f6c851f38fa8d43feca5795a02d429a6cfead60d66a77eeb2a4522c` | `0adc0a9fc8162d7009d054087ca7cfc2` |

- 版本号：`0.4.9-beta(20261230016)`；Android `versionCode=2026123016`；构建日期 2026-12-30（当日第 16 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版保持 `0.4.8(20261230011)`。主要变更：跨 AI/OCR/语音配置检测同平台已保存 API Key 并提示可一键粘贴；包含 build 15 的服务商预设简化、模型仅推荐、快速跳转与配置教程，以及 build 14 的导航优化。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.9-beta` / build `20261230016`；`stable` 保持 `0.4.8(20261230011)`。


## 34. 0.4.9(20261230017) 正式版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.9-android.zip`（内含 `easycase-0.4.9.apk`，58,392,949 字节） | 34,485,133 | `818d273e55ef83c96a061762b57f84817be1315a990e3042165b0353bb3e2d06` | `bbe43b4ea837803d28df264b19b92cb2` |
| `easycase-0.4.9-windows-x64.zip`（529 个文件，自包含 x64） | 95,718,995 | `a1d98e2d5d69b872e773048ccc1ba5c3df5cc6c80b6276b90d75c17b513ee778` | `6c953730b4b657c4574795894046c858` |

- 版本号：`0.4.9(20261230017)`；Android `versionCode=2026123017`；构建日期 2026-12-30（当日第 17 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.9(20261230017)`**。主要变更：合并 0.4.9-beta 全部内容（同平台 API Key 共用提醒与一键粘贴、配置教程与快速跳转、服务商预设简化、模型仅推荐、下载源选择、导航阴影/自动显隐/液珠手势拖动、开发者模式扳手标识等）；新增供应商配置可醒目删除（含最后一个配置可删除并重置）、病历导航液珠手势拖动、开发者模式仅显示扳手图标。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.9-android.zip`、`.../easycase-0.4.9-windows-x64.zip`。
- GitHub Release：`v0.4.9`（正式发布，资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.9` / build `20261230017`，`releaseDate: 2026-12-30`，下载源为缤纷云主源 + GitHub 备用源，`sha256/md5/size` 与上表一致。
- 校验值同时保存在 `release/checksums-0.4.9.json`。


## 35. 0.4.10(20261230018) 正式版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.10-android.zip`（内含 `easycase-0.4.10.apk`，58,392,949 字节） | 34,484,683 | `d8120bd574cfc8dc020fc045881d3e991fa163b711e47a17417f20818922c59f` | `6925d3e364e453278489da038df186d1` |
| `easycase-0.4.10-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,024 | `cacc1ae421514c1c632fa1774c6056188c76985bcd083da3bcbe3bf5060f8745` | `4cbad988445d3fb488f588b3bdf14228` |

- 版本号：`0.4.10(20261230018)`；Android `versionCode=2026123018`；构建日期 2026-12-30（当日第 18 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.10(20261230018)`**。主要变更：系统语音输入（内置配置）编辑弹窗隐藏删除按钮，删除逻辑拒绝删除系统语音配置，避免误删后无法重新添加；其他语音供应商仍可正常删除。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.10-android.zip`、`.../easycase-0.4.10-windows-x64.zip`。
- GitHub Release：`v0.4.10`（正式发布，资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.10` / build `20261230018`，`releaseDate: 2026-12-30`。
- 校验值同时保存在 `release/checksums-0.4.10.json`。


## 36. 0.4.11(20261230019) 正式版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.11-android.zip`（内含 `easycase-0.4.11.apk`，58,392,949 字节） | 34,489,151 | `c2822ecd8989f4890bd9d8b194bda04f020419418950bbc37fe64d54371e123a` | `344dfc26defe893ada8bb2882ebfaef6` |
| `easycase-0.4.11-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,015 | `ba0cb327ac92ae63b45be54583cb61c582f043f2636c338f0b365916a9cd1cf2` | `d1439ed890fc9bfc3f03d74144eea5d7` |

- 版本号：`0.4.11(20261230019)`；Android `versionCode=2026123019`；构建日期 2026-12-30（当日第 19 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.11(20261230019)`**。主要变更：开发者模式仅可在关于页连续点击版本号开启；新增液态玻璃复选框动画；修复标准病历预览弹窗底部文字显示不全；更新检查版本类型提示改为「最新版本：正式版/测试版」。
- S3 正式地址：`https://software-release.s3.bitiful.net/easycase/easycase-0.4.11-android.zip`、`.../easycase-0.4.11-windows-x64.zip`。
- GitHub Release：`v0.4.11`（正式发布，资产同名，tag 目标 `main`）。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.11` / build `20261230019`，`releaseDate: 2026-12-30`。
- 校验值同时保存在 `release/checksums-0.4.11.json`。


## 37. 0.4.12(20261230020) 正式版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.12-android.zip`（内含 `easycase-0.4.12.apk`，58,392,949 字节） | 34,485,561 | `ad3a1741b3546d01e7ac3fbd38fc17adcd4576bb9d2cb1b8d114a6ca0b70b9fe` | `96a9ecd0247415a6a47e1938e962fbfb` |
| `easycase-0.4.12-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,013 | `27edd9d2a3f570320ac71e5ee6826cd9c91e82538394c523f39bd1bbf8a152d2` | `a38abe3c4020f3298200084e74aea19d` |

- 版本号：`0.4.12(20261230020)`；Android `versionCode=2026123020`；构建日期 2026-12-30（当日第 20 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.12(20261230020)`**。主要变更：问诊清单删除线从左往右动画；并包含 0.4.11 的开发者模式入口限制、液态玻璃复选框动画、预览弹窗文字滚动修复与更新版本类型提示。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.12` / build `20261230020`；`stable` 保持 `0.4.12(20261230020)`。


## 38. 0.4.13(20261230021) 正式版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.13-android.zip`（内含 `easycase-0.4.13.apk`，58,392,949 字节） | 34,488,657 | `52f40709b75e39e04aeeaea4905999192c1847eebdbd7692896759cb6f5fea31` | `0c2eda6f519416580ffe76233e16bd3f` |
| `easycase-0.4.13-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,014 | `3d178e56b70cde75d02cfebf0dd3c4b2015d10222d5c0ae64e116f946d39a7f2` | `f94264a88c7088bf75310900d7f8fc80` |

- 版本号：`0.4.13(20261230021)`；Android `versionCode=2026123021`；构建日期 2026-12-30（当日第 21 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.13(20261230021)`**。主要变更：问诊清单删除线动画支持多行文字，每一行独立绘制删除线并逐行从左向右划过。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.13` / build `20261230021`。


## 39. 0.4.14-beta(20261231004) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.14-beta-android.zip`（内含 `easycase-0.4.14-beta.apk`，58,409,341 字节） | 34,509,242 | `8fa842f02b20bdbafcb722061dbf3dcd5505cb183d22cf09207b22ed6fd090bb` | `6a1c4fb0ddb5858c2938c3ddb96329b1` |
| `easycase-0.4.14-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,026 | `85f813442875ed2abffb14a9acc51e2183829230b95efd45393379b9d33f8605` | `412ab4669becd724b121e52af70c6682` |

- 版本号：`0.4.14-beta(20261231004)`；Android `versionName=0.4.14-beta`、`versionCode=2026123101`；构建日期 2026-12-31（当日第 1 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版保持 `0.4.13(20261230021)`。主要变更：液态玻璃按钮/容器/次要标签触点涟漪与水滴波纹边框；外观模板预览与 `docs/liquid-glass-template.html` 模板；深色/黑色模式背景纯黑。
- GitHub Release：`v0.4.14-beta`（预发布 prerelease，资产同名，tag 目标 `main`）。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.14-beta` / build `20261231004`；`stable` 保持 `0.4.13(20261230021)`。


## 40. 0.4.14-beta(20261231004) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.14-beta-android.zip`（内含 `easycase-0.4.14-beta.apk`，58,409,341 字节） | 34,509,242 | `8fa842f02b20bdbafcb722061dbf3dcd5505cb183d22cf09207b22ed6fd090bb` | `6a1c4fb0ddb5858c2938c3ddb96329b1` |
| `easycase-0.4.14-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,026 | `85f813442875ed2abffb14a9acc51e2183829230b95efd45393379b9d33f8605` | `412ab4669becd724b121e52af70c6682` |

- 版本号：`0.4.14-beta(20261231004)`；Android `versionCode=2026123104`；构建日期 2026-12-31（当日第 2 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版保持 `0.4.13(20261230021)`。主要变更：按钮/容器/标签改为胶囊形，点击时触点涟漪 + 边框水波小水滴动画（未点击无持续波纹）；修复深色/黑色模式部分文字变黑；选中标签颜色覆盖整个胶囊；模板 HTML 同步更新。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.14-beta` / build `20261231004`；`stable` 保持 `0.4.13(20261230021)`。


## 41. 0.4.14-beta(20261231004) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.14-beta-android.zip`（内含 `easycase-0.4.14-beta.apk`，58,409,341 字节） | 34,509,242 | `8fa842f02b20bdbafcb722061dbf3dcd5505cb183d22cf09207b22ed6fd090bb` | `6a1c4fb0ddb5858c2938c3ddb96329b1` |
| `easycase-0.4.14-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,026 | `85f813442875ed2abffb14a9acc51e2183829230b95efd45393379b9d33f8605` | `412ab4669becd724b121e52af70c6682` |

- 版本号：`0.4.14-beta(20261231004)`；Android `versionCode=2026123104`；构建日期 2026-12-31（当日第 3 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版保持 `0.4.13(20261230021)`。主要变更：外观预览恢复圆角卡片；选中标签颜色覆盖整个胶囊；主页底部导航移除默认黑色涟漪并暂停拖动期间自动隐藏。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.14-beta` / build `20261231004`；`stable` 保持 `0.4.13(20261230021)`。


## 42. 0.4.14-beta(20261231004) 测试版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.14-beta-android.zip`（内含 `easycase-0.4.14-beta.apk`，58,409,341 字节） | 34,509,242 | `8fa842f02b20bdbafcb722061dbf3dcd5505cb183d22cf09207b22ed6fd090bb` | `6a1c4fb0ddb5858c2938c3ddb96329b1` |
| `easycase-0.4.14-beta-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,026 | `85f813442875ed2abffb14a9acc51e2183829230b95efd45393379b9d33f8605` | `412ab4669becd724b121e52af70c6682` |

- 版本号：`0.4.14-beta(20261231004)`；Android `versionCode=2026123104`；构建日期 2026-12-31（当日第 4 个版本）。
- 发布渠道：**仅更新测试版（beta）**；正式版保持 `0.4.13(20261230021)`。主要变更：选择标签主题色渐变整块填充胶囊外轮廓并带选中过渡动画；对勾改为弹簧缩放动画。
- Release-Pages：仅 `beta` 渠道更新为 `0.4.14-beta` / build `20261231004`；`stable` 保持 `0.4.13(20261230021)`。


## 43. 0.4.14(20261231006) 正式版发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.14-android.zip`（内含 `easycase-0.4.14.apk`，58,409,333 字节） | 34,509,985 | `eefc9c2090bccfc6b0da2b8aed5ebd3a9e13682b7b87f7a9db1f743eb9dde0dd` | `ac371cbbd95f4ad65408c21a8416bb43` |
| `easycase-0.4.14-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,004 | `20e00691492a7cbdd43cb94dbce7d7ec938d151d4cea444fad42a3d8a66f2cd7` | `ebda3369ab19cef87cb8be2a6060278c` |

- 版本号：`0.4.14(20261231006)`；Android `versionCode=2026123106`；构建日期 2026-12-31（当日第 5 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.14(20261231006)`**。主要变更：合并 0.4.14-beta 全部内容（液态玻璃按钮/容器/标签点击涟漪与边框水波、胶囊形状、深色纯黑背景与文字跟随主题、主页导航去默认涟漪与暂停自动隐藏、外观预览恢复圆角卡片、下载源选择、配置教程、API Key 共用提醒等）；选择标签新增固定打钩位置避免宽度跳动。
- Release-Pages：`stable` 与 `beta` 渠道均更新为 `0.4.14` / build `20261231006`；`stable` 为 `0.4.14(20261231006)`。


## 44. 0.4.14(20261231006) 正式版重新发布记录

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.14-android.zip`（内含 `easycase-0.4.14.apk`，58,409,333 字节） | 34,509,985 | `eefc9c2090bccfc6b0da2b8aed5ebd3a9e13682b7b87f7a9db1f743eb9dde0dd` | `ac371cbbd95f4ad65408c21a8416bb43` |
| `easycase-0.4.14-windows-x64.zip`（529 个文件，自包含 x64） | 95,719,004 | `20e00691492a7cbdd43cb94dbce7d7ec938d151d4cea444fad42a3d8a66f2cd7` | `ebda3369ab19cef87cb8be2a6060278c` |

- 版本号：`0.4.14(20261231006)`；Android `versionCode=2026123106`；构建日期 2026-12-31（当日第 6 个版本）。
- 发布渠道：**正式版（stable）与测试版（beta）均更新为 `0.4.14(20261231006)`**（与 0.4.14 同版次重新发布）。主要变更：病历页操作标签 ActionChip 底色渐变填满整个圆润胶囊液滴外轮廓；其余内容同 0.4.14(20261231005)。
