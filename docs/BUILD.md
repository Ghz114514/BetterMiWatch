# 本地构建

本仓库包含两个 Gradle 工程：根工程构建 `quicklaunch`、`domain`、`qlhost`；管理器工程在 `manager/`，使用同一 Wrapper `-p manager`。此划分避免把测试宿主打进应用 APK。

## 先决条件

- JDK 21，Android SDK Platform 35；Gradle Wrapper 8.9（Android Gradle Plugin 8.7.2、Kotlin 2.1.21，Java 字节码 17）。
- PowerShell 7（Windows 下示例）。首次构建需要官方 Maven/Google 依赖、Robolectric Android 平台包；无需连接手表。建议自行设置 `JAVA_HOME`、`ANDROID_HOME`，并保持自己的 `ANDROID_USER_HOME`、`GRADLE_USER_HOME`。
- API102 变体及相关单元测试需要原版 compile-only `io.github.libxposed:api:102.0.0`。运行 `manager/Prepare-Native.ps1` 从 Maven Central 获取原 AAR，先校验固定 SHA-256，再取其中的 `classes.jar` 至被 Git 忽略的 `.buildenv/native016/api-102.jar`。不将其打入 APK 或提交。不要替换未校验的框架 API 二进制。
- 桌面实验/只读探针的 Root helper 需要官方 NDK r27d（27.3.13750724）。使用 `manager/Build-RootHelper.ps1 -NdkRoot <NDK目录>` 从自有 C 源构建。脚本已在 Windows r27d 上得到原始 26448 bytes 和固定 SHA；生成 ELF 不提交，Gradle 与运行时皆校验，其他构建机若不匹配请停止，不修改摘要或降级安全门。

## Windows / PowerShell 7

从仓库根目录执行（`gradlew.bat` 在 Linux/macOS 可换为 `./gradlew`，依赖准备脚本仍需 `pwsh`）。

```powershell
.\manager\Prepare-Native.ps1
.\gradlew.bat -p manager :contract:test :app:testDebugUnitTest :app:assembleBeta :app:lintBeta
.\gradlew.bat -p manager :app:assembleLsposed :app:lintLsposed
```

独立 `beta` 版不含 Hook，默认 `lsposed` 版只包含 Settings 入口，不含桌面过滤。实验变体完整 flags 为：

```powershell
.\manager\Build-RootHelper.ps1 -NdkRoot '你的 NDK r27d 路径'
.\gradlew.bat -p manager -PmanagerHomeProbe=true -PmanagerHomeExperiment=true -PmanagerHomeClickTrace=true -PmanagerHomeReloadUi=true -PmanagerHomeMulti=true :app:testDebugUnitTest :app:assembleLsposed :app:lintVitalLsposed
```

为编译根工程的快启普通变体、测试和可选现代接入：

```powershell
.\gradlew.bat :domain:test :quicklaunch:testStandaloneDebugUnitTest :quicklaunch:testProbeDebugUnitTest
.\gradlew.bat :quicklaunch:assembleStandaloneBeta :quicklaunch:assembleProbeBeta :quicklaunch:lintStandaloneBeta :quicklaunch:lintProbeBeta
.\gradlew.bat :quicklaunch:assembleStandaloneLsposed :quicklaunch:assembleProbeLsposed :quicklaunch:lintStandaloneLsposed :quicklaunch:lintProbeLsposed
```

快启变体 `standalone` 对应 Q、`probe` 对应 A。产物分别在 `quicklaunch/build/outputs/apk` 与 `manager/app/build/outputs/apk`，均属于本机构建、不等同已发行 APK；仓库不包含正式签名。旧版本的 `Verify-Beta.ps1`/技术记录仅对应历史发行验证，版本、哈希和旧 API82 依赖说明不用于当前 API102 源码。

## 签名与安全

`.buildenv/`、Gradle 缓存、生成的 helper、APK、密钥和本地配置均不会提交。用户自行构建可用自己生成的测试证书，但原本跨应用签名级设置、Root 信任身份与自有应用恢复条件有固定身份校验；自签测试版不能替换同包名不同证书的原发行版，也无法借此获得原信任。不要关闭签名检查、伪造身份或卸载原应用以绕过这些限制。

## 本次源码整理的构建验收

2027-01-01 在独立公开工作树内，未使用项目原签名、不连接手表，以合法公开依赖的本地只读缓存进行离线构建：

- 管理器 0.1.21-experimental：完整桌面实验 flags，`contract:test`（7 项）、`app:testDebugUnitTest`（118 项）、`app:assembleLsposed`、`app:lintVitalLsposed`；84 个任务执行成功。
- 快启 0.3.9：`domain:test`（54 项）、`quicklaunch:testProbeDebugUnitTest`（101 项）、`quicklaunch:assembleProbeBeta`、`quicklaunch:assembleProbeLsposed`、`quicklaunch:lintVitalProbeLsposed`、`qlhost:assembleDebug`；166 个任务执行成功。
- 280 项单元测试全部通过，无失败或跳过；Root helper 两道摘要校验及 API102 固定摘要校验通过。依赖警告/原 API 弃用警告不是实表验收结果。上述测试仅验证这些源码变体的构建和单测，不代表正式签名 APK、其他变体或所有手表功能已实测通过。

后续 0.1.23-experimental 增量复验（同一公开隔离工作树）：完整实验 flags 的 `app:testDebugUnitTest` 134 项全部通过、`contract:test` 的 7 项保持 up-to-date（未改动），`app:assembleLsposed`、`app:lintVitalLsposed` 与 API102/Root helper 固定摘要校验再次通过。共 84 个任务（37 个实际执行、47 个 up-to-date），无测试失败或跳过。新增亮度/Wi-Fi 只读诊断、隐藏总开关及旧配置迁移仍未做实表验证。快启 0.3.9 源码没有变更，沿用上述验收结果。

后续 0.1.24-experimental 增量复验（同一公开隔离工作树，以公开依赖本地缓存及独立测试签名）：完整实验 flags 下运行 CrownMotionTest、RoundPageLayoutTest、InstalledShortcutTest、ResumeTest、WifiRootReadTest、WifiUiTest、WifiDiagnosticsTest 共 28 项定向单元测试，7 组全部通过、无失败或跳过；app:assembleLsposed、app:lintVitalLsposed、API102/Root helper 固定摘要校验均通过。82 个任务（45 个实际执行、37 个 up-to-date）。这是对照该版本源码的离线增量验证，并非完整套件重跑；未实表验证新界面的手感、Root 只读信道页面或原生 OTA 安装执行，也没有发布该测试签名 APK。
