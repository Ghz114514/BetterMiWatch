# BetterMiWatch 快捷启动 0.3.8

快启 0.3.7 的下键兼容性修复，版本码 12，包名 `com.ghzzz.bmw.ql`。托盘、玻璃、设置和配置格式沿用 0.3.7。普通 A 对应 probeBeta，点按版 Q 对应 standaloneBeta。可选的 probeLsposed 和 standaloneLsposed 仅额外包含上一版的独立设置接入。每块表安装一种即可。

[下载 0.3.8 测试版](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.8-beta) · [上一公开版 0.3.4](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.4-beta) · [反馈问题](https://github.com/Ghz114514/BetterMiWatch/issues) · [第三方组件](THIRD_PARTY_NOTICES.md)

为圆屏 Android 手表设计的快捷启动器。把下键的单击动作绑定到「快捷启动」，打开右下角的弧形托盘，转动表冠选应用。

| 安装包 | 用途 |
| --- | --- |
| 普通 A | 本次小米 Watch 5 eSIM 202 实测通过版本，支持通过验证的下键二次确认 |
| 普通 Q | 通用触控版，点按确认，不依赖专用按键验证 |
| A / Q LSPosed | 可选独立系统设置接入；本次未实机验证该接入，不需要时不要安装 |

同名 APK 只选一种。已有统一管理器时优先普通 A / Q，避免重复设置入口。所有包名与发行签名一致，覆盖安装保留配置。回退到 0.3.7 请用同渠道、版本码 12 的回退包；不需要卸载。

## 使用说明

1. 安装后进入「快捷启动」，添加应用（最多 12 项）。
2. 在系统按键设置中将下键的单击动作绑定到「快捷启动」；亮屏并解锁后按一下下键。
3. 转动表冠或沿弧滑动，选择应用；点按任意可见图标打开。普通 A 在通过来源、映射及前台会话校验时还可在选中状态稳定后，再按一次下键确认。
4. 点空白处、返回或等待超时收起。长按面板空白处进入设置，调整图标顺序、首选策略、材质和操作方式。

快捷启动可能因设备的按键策略、平台签名和权限不同而降级为点按模式；异常时请使用 Q 版或回退包。A 版不会拦截系统双击、长按、锁屏的安全边界。基础功能不需要联网、无障碍或常驻服务。

## 本次修复

在小米 Watch 5 eSIM（grasslte，API 35）上，196 与 202 的预装桌面版本码分别是 601003 和 601008。旧版精确比较 601003 会拒绝后者。现在使用当前桌面的系统身份、启用状态、平台签名、权限归属与授予状态。全名和系统修复时写入的短名须严格指向 QuickEntryActivity，另核对单击包名。保留系统强制的入口签名权限、投递字段校验、会话和回焦规则、稳定选中、锁屏及提交前复核。Q 始终点按确认。未新增系统权限或静默服务。

PowerKeyCompatibilityTest 只在本地模拟已安装的包、权限和映射。配合 GateAndCacheTest、WatchFlowTest、PanelSessionTest 检查输入、生命周期、二次确认和失败关闭。没有在设备上添加系统身份、伪造按键来源或授权。196/202 的发送路径由用户本地系统镜像离线核验，用户于 2026-12-31 在 OS4.0.202.0.VOFAECNXM 实表覆盖安装普通 A 后确认下键问题已修复；其他设备、固件和独立 LSPosed 接入不在这次实测范围。本次 242 项自动化测试通过，模拟器 14 次覆盖安装保留配置；离线验证不能替代实体按键测试。

## 本地构建

使用 JDK 21、Gradle 8.9、Android SDK 35、PowerShell 7。设置 JAVA_HOME 和 ANDROID_HOME。验包脚本使用 Build Tools 34.0.0 和 36.0.0。首次准备环境需要具备 Gradle、Maven 和 Robolectric 依赖。本地交付时所有依赖已缓存。

~~~powershell
.\gradlew.bat --no-parallel :domain:test :quicklaunch:testStandaloneDebugUnitTest :quicklaunch:testProbeDebugUnitTest
.\gradlew.bat --no-parallel :quicklaunch:assembleStandaloneBeta :quicklaunch:assembleProbeBeta :quicklaunch:lintStandaloneBeta :quicklaunch:lintProbeBeta
.\Verify-Beta.ps1
~~~

可选模块另外使用原版 Xposed API 82 的编译接口。请将已核实来源的编译依赖放在工程下 `.buildenv/native014/api-82.jar`，SHA-256 必须为 `F48C635F1C7469FDEC0E00AD2EA0B7A6B2F5B55065784A35B7CA3A84615E8E25`。该依赖仅编译时使用，源码包和 Android 安装包中均不包含它。

~~~powershell
.\gradlew.bat --no-parallel :quicklaunch:assembleStandaloneLsposed :quicklaunch:assembleProbeLsposed :quicklaunch:lintStandaloneLsposed :quicklaunch:lintProbeLsposed
.\Verify-Beta.ps1 -Lsposed
~~~

构建产物在 quicklaunch/build/outputs/apk。源码包不含私钥。本地测试用调试证书，覆盖已交付安装包和跨应用设置调用需要原证书。需要保留配置回退时，使用随附的同渠道 0.3.7（版本码 12）回退包，它由上次已交付源码只修改 versionCode 后签名。

## 历史测试材料

quicklaunch/NATIVE_SETTINGS.md 记录 0.3.7 当时的独立设置接入。文中旧版的桌面版本判断、版本码和回退方法仅适用于当时的版本。0.3.8 使用上面的下键条件。

源码归档保留上次发布的 qlhost 和它引用的三份管理器测试依赖，仍对应 0.3.7 的设置实验。它们不参与本次四个快启 APK 构建，不用于本次下键验证。没有绑定其他项目的工作副本、实机日志或固件文件。

## 许可

原创代码采用 [Apache License 2.0](LICENSE)，第三方声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。本项目为独立开发，与设备厂商无隶属关系。旧版本技术说明见 [历史技术记录](TECHNICAL.md)。
