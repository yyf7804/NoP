# NoP

![NoP 图标](branding/nop-icon-preview.png)

NoP 是面向红果短剧的 LSPosed 模块，提供广告隐藏、剧集后台播放、播放控件管理、横屏铺满和诊断日志。安装后不添加桌面图标，可从 LSPosed 的 NoP 模块详情或红果应用内设置入口打开 NoP 设置。

[下载最新 APK](https://github.com/yyf7804/NoP/releases/latest) · [版本记录](https://github.com/yyf7804/NoP/releases)

源码采用 [MIT 许可证](LICENSE)，第三方构建组件见 [许可说明](THIRD_PARTY_NOTICES.md)。

## 当前功能

- 仅作用于红果短剧包 `com.phoenix.read`。
- 隐藏红果应用和 ByteDance 广告 SDK 的原生广告视图，并按广告相关资源 ID 隐藏广告容器。
- 在竖屏和横屏剧集列表中拦截 OneStop 广告卡，避免翻页或连播时启动广告播放器。
- 仅在剧集播放页面启用后台播放。首页预览、详情介绍和“我的”等页面不启用后台播放。
- 在红果 **我的 → 右上角三杠菜单 → 设置** 下打开 **NoP 设置**，控制后台播放、隐藏播放控件和日志功能。
- 开启隐藏播放控件后，剧集开始播放 1 秒后自动隐藏按钮、文字和进度条。横屏状态会临时铺满视频区域，暂停或退出剧集后恢复控件和系统栏。
- 剧集页右侧的日志按钮可截取最近 10 秒诊断记录。即使关闭剧集内日志按钮，也能从 NoP 设置导出日志。
- 设置页提供手动检查更新，下载前会校验包名、版本和签名。

后台播放默认开启，隐藏播放控件默认关闭。息屏播放可能增加耗电，系统省电策略仍可能中断播放。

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

`1.0.0` 是红果短剧模块的首个公开版本。`1.0.1` 更新了 NoP 图标，保留从已发布 NoP 版本直接覆盖升级的兼容性。
