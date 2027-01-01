# BetterMiWatch

面向圆屏 Android 手表的独立优化项目，目前由 **BetterMiWatch 管理器** 统一进入各项功能，快捷启动器仍可独立使用。面向小米 Watch 5 的原生设置接入和桌面过滤属于实验性适配，不代表设备厂商的支持或授权。

> **当前源码状态：** 管理器 0.1.24-experimental（版本码 10）、快捷启动 0.3.9（版本码 13）。实验源码不是正式稳定版；本次整理不发布未经实表验收的新 APK。最近已公开的快启安装包仍为 [0.3.8-beta](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.8-beta)，原有 release/tag 保留。

## 模块

| 目录 | 用途及当前状态 |
| --- | --- |
| [`manager/`](manager/README.md) | 主管理器：系统设置入口、统一桌面显示过滤、多选隐藏及独立总开关、本地管理、作用域重载、三列快捷入口、亮度/Wi-Fi 只读诊断及官方固件下载/实验性原生更新。隐藏功能为默认关闭的实验功能。 |
| [`quicklaunch/`](quicklaunch/README.md) | 独立快启：表冠选择/弧形托盘、普通 A/Q 及可选 LSPosed 接入；0.3.9 增加面板长按开关和 API102 接入。 |
| `domain/` | 快启共用的纯 Kotlin 配置和流程。 |
| `qlhost/`、`manager/fixture/`、`manager/hostfixture/` | 本项目自有 SDK 模拟宿主及测试夹具，不是设备厂商的应用。 |
| [`manager/docs/`](manager/docs/ARCHITECTURE.md) | 实验功能架构、安全边界、构建与验收。 |

腕返由 [@valorubk](https://github.com/valorubk/WristBack) 独立维护；本项目只提供现有已安装应用的入口，不捆绑或修改其代码。自动亮度与 5 GHz Wi-Fi 目前仅可读取诊断结果，不实际修改亮度曲线或 Wi-Fi 频段。融合设备中心恢复仍待验证；上述控制功能不作为可用功能发布。

## 构建与验收

使用 JDK 21、Android SDK 35、Gradle Wrapper 8.9、Android Gradle Plugin 8.7.2、Kotlin 2.1.21（目标 Java 17）。源码和自有资源已提供；第三方公开依赖由 Gradle 安装。先设置 `JAVA_HOME` 与 `ANDROID_HOME`；首次解析依赖需要网络。详细说明见 [BUILD.md](docs/BUILD.md)。

管理器是独立 Gradle 子工程，避免与快启的构建变体互相覆盖：

```powershell
.\manager\Prepare-Native.ps1
.\gradlew.bat -p manager :contract:test :app:testDebugUnitTest :app:assembleBeta :app:lintBeta
.\gradlew.bat :domain:test :quicklaunch:testStandaloneDebugUnitTest :quicklaunch:testProbeDebugUnitTest
```

可选 API102 接入与桌面实验包需分别准备原编译接口和固定 SHA 的自有 Root helper。公库不附签名密钥、原厂系统包、API JAR、生成的 Root 二进制、设备数据或实机日志。完整命令与签名限制见构建文档。

## 安全与反馈

- 管理器设置入口、快启授权路径、隐藏配置及重载均按运行时身份、权限、组件与能力检测；校验失败不强行执行。离线测试不足以证明不同固件的行为一致。
- 桌面过滤不禁用应用组件、不伪造安装包事件、不改变真实应用安装/启动状态，也不写 Android 原生排序或 VELA/CPC 隐藏标记。过滤期间禁止原生桌面排序编辑/卸载入口；关闭隐藏总开关并重载后再编辑（保留所选名单，无需清空）。详见 [桌面过滤安全边界](manager/docs/DESKTOP_PROJECTION.md)。
- Root 重载是可选的精确主进程重载，需显式确认和 Root 授权；不会按 UID 杀进程或强停系统包。未知条件拒绝而非回退到粗暴命令。
- 固件工具新增实验性原生安装流程，仅接受本应用通过官方 HTTPS 下载的完整原包并明确确认；保留适用性、签名元数据、系统更新状态和 MCU/后安装核查，不重复预先计算完整载荷 SHA-256。不自动重试、不切换槽位或重启系统。安装流程尚未在实表运行，外部 ZIP 仍仅供只读预检。Wi-Fi 可显式授权 Root 查询系统报告的信道，但不修改频段、驱动或监管域，没有 5 GHz 虚假开关。

[Issues](https://github.com/Ghz114514/BetterMiWatch/issues) · [历史快启技术记录](TECHNICAL.md) · [第三方组件与许可](THIRD_PARTY_NOTICES.md) · [Apache License 2.0](LICENSE)

本项目仅发布自有代码和资源，不包括设备厂商系统软件或未经许可的第三方实现。
