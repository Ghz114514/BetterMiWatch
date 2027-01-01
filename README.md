# BetterMiWatch

给小米手表做的一套小工具。希望把一些日常使用中不太顺手的地方改得更方便一点，同时尽量保持系统原有的交互体验。

目前以小米 Watch 5 为主要适配目标，界面针对圆形屏幕与表冠操作设计。项目仍在开发中。

## 有哪些功能

- **统一管理**：从手表的系统设置或独立管理器进入各项功能。
- **桌面整理**：管理应用在桌面上的显示，保留选择名单，支持恢复。
- **快捷启动**：配合独立的 [BetterMiWatch-QuickLaunch](https://github.com/Ghz114514/BetterMiWatch-QuickLaunch) 使用。
- **系统工具**：自动亮度和 Wi-Fi 诊断，以及正在完善的系统手动更新。
- **腕返**：提供已安装的 [WristBack](https://github.com/valorubk/WristBack) 入口。

## 安装与版本

[下载 1.0.1（公开测试版）](https://github.com/Ghz114514/BetterMiWatch/releases)。各功能的适配进度与使用方式见 [管理器说明](manager/README.md)。

快启已经独立成仓库，可以单独运行。此前的 [v0.3.8-beta](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.8-beta)、[v0.3.4-beta](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.4-beta) 等发行版仍保留原链接。

### 使用前

本项目不是小米官方软件。系统设置接入需要兼容的 LSPosed 环境；桌面整理目前是实验功能，开启后可能影响原生排序编辑，关闭并重载即可恢复正常显示。自动亮度和 Wi-Fi 目前仅提供诊断，手动更新尚未完成实表验收。自行构建的 APK 与发行版签名可能不同，覆盖安装前请保留配置和恢复入口。

## 自行构建

JDK 21 · Android SDK 35 · Gradle 8.9

各版本的构建和测试命令见 [构建指南](docs/BUILD.md)，系统与桌面相关实现说明见 [架构](manager/docs/ARCHITECTURE.md) 和 [桌面整理](manager/docs/DESKTOP_PROJECTION.md)。

## 感谢

BetterMiWatch 的开发离不开以下项目与开发者：

- [WristBack（腕返）](https://github.com/valorubk/WristBack) — 感谢 @valorubk，手表返回手势项目及管理器独立应用入口。
- [BakaSU](https://github.com/Baka-SU/BakaSU)、[WearDirtyFrag](https://github.com/Star-ZER0/WearDirtyFrag) — 手表工具与快捷入口。
- [Whizuku](https://github.com/PianoEthan/Whizuku)、[Shizuku](https://github.com/RikkaApps/Shizuku) — Wear OS 版本的权限管理应用及其上游项目。
- [InstallerX Revived](https://github.com/wxxsfxyzm/installerx-revived) — 独立安装器项目及管理器快捷入口。
- [LSPosed](https://github.com/LSPosed/LSPosed)、[libxposed API](https://github.com/libxposed/api) — 系统设置接入的框架与编译接口。
- HyperWear v2.1 — 原生设置入口与交互设计的参考。
- [MT 管理器](https://mt.cc/) — 应用入口兼容性测试中的参考工具。
- [Termux](https://github.com/termux/termux-app) — 早期设备调试与本地更新流程的开发环境。
- [Android 开源项目](https://source.android.com/)、[Wear OS 设计指南](https://developer.android.com/design/ui/wear) — Android 开发与圆屏交互设计参考。
- [Miuix](https://github.com/compose-miuix-ui/miuix) 与 Wear Compose — 早期界面技术选型及设计讨论参考，当前不作为应用运行时依赖。

这些项目有的是独立应用、工具或实现参考，并不意味着其源码被打包到 BetterMiWatch。各项目及作者拥有相应权利；实际依赖及许可见 [第三方许可](THIRD_PARTY_NOTICES.md)。

## 关于

作者：一千兆赫（Vibe Coding / AI 辅助开发）

欢迎通过 [Issues](https://github.com/Ghz114514/BetterMiWatch/issues) 提出问题、想法或机型适配反馈。

[第三方许可](THIRD_PARTY_NOTICES.md) · [Apache License 2.0](LICENSE)
