# BetterMiWatch 管理器

面向圆屏 Android 手表的独立管理器。适配小米 Watch 5 的系统设置入口与桌面过滤是实验功能，不代表设备厂商支持或授权。当前公开源码为 0.1.24-experimental（版本码 10，`com.ghzzz.bmw.m`）。

## 独立快启

**快捷启动已迁移至 [BetterMiWatch-QuickLaunch](https://github.com/Ghz114514/BetterMiWatch-QuickLaunch)。** 快启仍可单独运行，管理器可在同签名身份检查通过时打开其设置；两个仓库各自构建，不需要并排克隆。

原仓库保留全部 Git 历史与旧发行页。[快启 v0.3.8-beta](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.8-beta)、[v0.3.4-beta](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.4-beta) 及 [v0.3.0-beta](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.0-beta) 的安装包和链接不迁移、不删除；新仓暂不发布未经实表验证的 APK。

## 管理器功能

- [管理器使用说明](manager/README.md)：原生设置入口、桌面应用隐藏总开关、作用域重载、快启和腕返入口。
- [桌面过滤安全边界](manager/docs/DESKTOP_PROJECTION.md)：不禁用真实组件、不修改原生排序或 VELA/CPC 隐藏标记；关闭总开关并重载后可恢复正常桌面编辑，保留已选名单。
- [系统功能](manager/docs/ARCHITECTURE.md)：亮度和 Wi-Fi 为只读诊断；原生 OTA 安装仍是未完成实表验收的实验流程。融合设备中心的独立连接未恢复，不提供不实状态。

腕返由 [@valorubk](https://github.com/valorubk/WristBack) 维护。本仓库只提供已安装应用的入口，不捆绑其实现。

## 构建

使用 JDK 21、Android SDK 35、Gradle Wrapper 8.9。首次解析依赖需要网络，不需要连接手表。普通版、仅设置接入版和桌面实验版的命令见 [构建文档](docs/BUILD.md)。

```powershell
.\manager\Prepare-Native.ps1
.\gradlew.bat -p manager :contract:test :app:testDebugUnitTest :app:assembleBeta :app:lintBeta
```

本仓库不附签名密钥、厂商固件、框架实现、试验日志或发布二进制。自行构建的测试签名不等同原发行签名，不要移除身份检查或为覆盖安装而清除数据。

[问题反馈](https://github.com/Ghz114514/BetterMiWatch/issues) · [第三方许可](THIRD_PARTY_NOTICES.md) · [Apache License 2.0](LICENSE)
