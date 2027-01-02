# 发布 NoP

目标仓库固定为 `yyf7804/NoP`。用户已授权后续更新同步源码和 APK；完成实现与验证后继续提交、推送和发布，无需每次重新请求许可。仓库首发 `1.0.0` 按用户要求重置远程历史，后续版本继续保留当时建立的新历史。

## 发布前

1. 先独立检查 `git status`，保留用户已有变更，不擅自暂存未知文件。
2. 在 `app/build.gradle` 同时更新 `versionCode` 和稳定版 `versionName`（`X.Y.Z`）。按用户要求，普通更新从最新已发布稳定版的补丁号加 1，`versionCode` 加 1。例如 `1.0.5` 后发布 `1.0.6`，`1.0.9` 后发布 `1.0.10`。保留包名 `dev.nop.hongguolsp` 和现有签名。当前 minSdk 为 26，脚本读取 Gradle 中的正整数并与 APK 核对。
3. 使用 JDK 17、Android SDK Platform 37.0、Build Tools 37.0.0 和仓库 Wrapper 构建。执行 `:app:testDebugUnitTest :app:lintDebug :app:assembleRelease`，发布 APK 必须来自 `app/build/outputs/apk/release/app-release.apk`。检查 APK 内的 `META-INF/xposed/` 下包含 `java_init.list`、`scope.list` 和 `module.prop`，并确认不含 `assets/xposed_init`。明确记录未完成的真机验证。
4. 用 `aapt dump badging` 检查包名、版本和 minSdk，用 `apksigner verify --verbose --print-certs` 检查签名指纹。
5. 当前发布签名 SHA-256 为 `132af49b6ca7a7f79a589513ea973dadd68b855fa6570334f5f7feff5f7054d8`。Gradle 从本机忽略文件 `local.properties` 读取 `nop.signing.properties`，再加载本地签名属性。密钥保存在仓库外的 `.build-tools/signing/NoP-release.p12`，属性文件为 `NoP-release.properties`。妥善备份这两个文件，不得提交或发送密钥和密码。缺少签名配置时 Release 构建应停止。
6. 1.0.7 开始使用新的签名证书。旧证书签名的已安装版本不能覆盖升级，用户需要先卸载旧版再安装新版。签名迁移完成后，后续版本必须继续使用当前 keystore，不得重新生成。
7. 审查源码及版本说明，只暂存本次必要的源码、测试、文档和图标。不得纳入原始第三方 APK、反编译输出、SDK/JDK/Gradle 下载、缓存或签名文件。提交并正常推送至当前 NoP 仓库，保留远程历史，禁止 force push。

版本说明使用 UTF-8 Markdown 文件，可放在仓库外的临时路径。说明写明此次实际变更、验证结果和已知限制；不要放入令牌、账号信息、私有路径或诊断原始内容。为符合应用内更新校验，规范化换行后的说明不得超过 4000 个字符，APK 必须非空且不超过 50 MiB。

## 发布命令

需要已登录的官方 GitHub CLI、Git、JDK，以及 Android Build Tools 中的 `aapt` 和 `apksigner`。脚本会自动检查 PATH、SDK 环境变量和工作区 `.build-tools`；也可指定工具路径。

```powershell
.\scripts\publish-release.ps1 `
    -ApkPath .\app\build\outputs\apk\release\app-release.apk `
    -NotesPath C:\Temp\NoP-release-notes.md `
    -GhPath gh
```

工具不在 PATH 时，加上 `-AaptPath <aapt.exe>` 和 `-ApksignerPath <apksigner.bat>`。`JAVA_HOME` 应指向构建所用 JDK。网络代理沿用当前环境，不向仓库写入代理凭据。

脚本不执行暂存、提交、推送或重新签名。它要求工作树干净、origin 指向 NoP，且 HEAD 提交已存在于 GitHub。签名与固定基线不符时会停止；`ExpectedSignerSha256` 仅在明确迁移签名后更新为新证书指纹。

发布脚本读取 GitHub 最新已发布稳定版标签中的 `app/build.gradle`，在创建或继续草稿以及正式发布前核对补丁号和 `versionCode` 均连续加 1。草稿和失败构建不消耗版本号。若用户明确要求升级次版本或主版本，分别指定 `-VersionIncrement Minor` 或 `-VersionIncrement Major`，脚本仅接受对应位加 1 并将后续位归零，`versionCode` 仍加 1。没有这类明确要求时保持默认的 `Patch`。

可运行 `./scripts/test-release-version.ps1` 执行无需联网的版本顺序和发布检查模拟测试。

## 发布顺序与重试

1. 以 HEAD 的完整提交号创建 `v<versionName>` 草稿：`gh release create --draft --target <commit> --notes-file <file>`。
2. 从 1.0.8 起上传 `NoP-<versionName>-release.apk`、`update.json`、`SHA256SUMS.txt`。1.0.7 仍沿用历史文件名，但已使用正式签名。
3. 使用 `gh release view --json assets` 核对资产名称、大小和 digest。旧版 CLI 不返回 digest 时补查 REST 资产信息；服务端仍无 digest 时下载后校验 SHA-256。
4. 全部验证通过才执行 `gh release edit --draft=false --latest`，再复查公开状态、标签提交和资产。

网络中断后可用相同源码提交、APK 和版本说明再次运行。相同的部分草稿只补缺失资产，不使用 `--clobber`。已公开版本的相同内容重试不再要求版本递增，但必须通过标签提交、说明、资产集合及字节内容全部一致的核对。核对不通过时停止，并在后续变更中使用下一个连续版本号。不得覆盖已公开 APK、更新元数据或校验文件。草稿内容不匹配时先人工审查原因，不要盲目删除或替换。

## 更新元数据契约

`update.json` 为 UTF-8，无 BOM，字段如下：

```json
{
  "schemaVersion": 1,
  "versionCode": 34,
  "versionName": "1.0.8",
  "minSdk": 26,
  "apkUrl": "https://github.com/yyf7804/NoP/releases/download/v1.0.8/NoP-1.0.8-release.apk",
  "sha256": "<APK 的 64 位小写 SHA-256>",
  "size": 12345,
  "notes": "<本次版本说明 Markdown>"
}
```

示例数字仅说明结构，真实值由脚本读取源码和 APK 生成。`SHA256SUMS.txt` 包含 APK 与 `update.json` 的 SHA-256；它不包含自身校验值。稳定版更新入口为 `https://github.com/yyf7804/NoP/releases/latest/download/update.json`。

发布后在回复中提供仓库、版本 Release 和 APK 链接，说明构建/测试结果及实际验证边界。仅命令发起成功不算完成，必须确认远程可见的结果。
