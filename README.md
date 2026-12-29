# NoP

![NoP 图标](branding/nop-icon-preview.png)

NoP 是面向红果短剧的 LSPosed 模块，提供广告隐藏、剧集后台播放、播放控件管理、横屏铺满和诊断日志。安装后不添加桌面图标，可从 LSPosed 的 NoP 模块详情或红果应用内设置入口打开 NoP 设置。

[下载最新 APK](https://github.com/yyf7804/NoP/releases/latest) · [版本记录](https://github.com/yyf7804/NoP/releases)

源码采用 [MIT 许可证](LICENSE)，第三方构建组件见 [许可说明](THIRD_PARTY_NOTICES.md)。

## 当前功能

- 仅作用于红果短剧包 `com.phoenix.read`。
- 当前版本功能屏蔽广告、后台播放、隐藏控件
- 在红果 **我的 → 右上角菜单** 内打开 **NoP 设置**，控制后台播放、隐藏播放控件和日志功能。
- 开启隐藏播放控件后，剧集开始播放 1 秒后自动隐藏按钮、文字和进度条。横屏状态会临时铺满视频区域，暂停或退出剧集后恢复控件和系统栏。
- 剧集页右侧的日志按钮可截取最近 10 秒诊断记录。即使关闭剧集内日志按钮，也能从 NoP 设置导出日志。
- 设置页提供手动检查更新，下载前会校验包名、版本和签名。

后台播放默认开启，隐藏播放控件默认关闭。息屏播放可能增加耗电，系统省电策略仍可能中断播放。

剧集切到其他应用或锁屏后，模块对当前播放项启用纯音频模式，返回剧集时恢复。诊断日志按播放和页面事件记录，完整界面信息仅在手动导出时采集。后台播放仍需要音频解码、网络及必要的息屏 CPU 保活，实际耗电和温度受设备与目标应用影响。检查结果见 [耗电审查记录](docs/POWER.md)。

开启后台播放后，当前剧集正常申请音频焦点时会禁用系统自动压低音量，避免其他应用以短暂可压低模式播放声音时使剧集变小声。此处理也覆盖剧集前台播放，来电及完整、短暂的焦点中断仍由红果处理。模块不会调整系统媒体音量或主动抢回焦点。开关变更从下次正常申请焦点时生效。

## 构建与启用

构建需要 JDK 17、Android SDK Platform 37.0、Build Tools 37.0.0 和仓库 Gradle Wrapper。

Windows：

```powershell
.\gradlew.bat :app:assembleDebug
```

macOS / Linux：

```sh
sh gradlew :app:assembleDebug
```

安装 APK 后，在 LSPosed 中启用 NoP，并且只勾选 **红果短剧**。强制停止并重新打开红果后，模块功能生效。

## 导出诊断日志

进入 **红果 → 我的 → 右上角三杠 → NoP 设置 → 问题诊断**，点击 **导出最近 10 秒日志**。日志以 TXT 文件保存，不会自动上传。

## 发布与更新

源码和 APK 会在每次版本完成后同步至 [NoP GitHub 仓库](https://github.com/yyf7804/NoP)。APK、更新元数据和 SHA-256 校验文件发布到 [Releases](https://github.com/yyf7804/NoP/releases)。发布流程见 [发布说明](docs/RELEASING.md)。

当前目标应用为红果短剧 `com.phoenix.read`，模块使用现代 Xposed API 102，最低支持 Android 8.0。

`1.0.0` 是红果短剧模块的首个公开版本。`1.0.6` 减少诊断采样和后台视频解码开销，保留从已发布 NoP 版本直接覆盖升级的兼容性。后续普通更新按补丁号顺序发布，`versionCode` 同时加 1。
