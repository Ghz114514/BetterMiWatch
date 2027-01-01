# 管理器本地构建

仅包含独立管理器 Gradle 工程 `manager/`；Wrapper 位于仓库根目录，执行时总是指定 `-p manager`。快启无需另行检出。

- JDK 21、Android SDK Platform 35、Gradle 8.9、Android Gradle Plugin 8.7.2、Kotlin 2.1.21（Java 17 目标）。
- 设置 `JAVA_HOME`、`ANDROID_HOME`。首次下载依赖与 Robolectric 测试平台需要网络。Windows 示例使用 PowerShell 7；Linux/macOS 可用 `./gradlew` 与 `pwsh`。
- `manager/Prepare-Native.ps1` 从 Maven Central 取 `io.github.libxposed:api:102.0.0`，分别核对归档和 `classes.jar` 的固定摘要，只用作编译接口。
- `manager/native/compat` 内的 `AttachGuard.java` 是项目自有防护类的固定副本。构建不访问其他仓库；更新身份合同应同步两项目并重新验证。

```powershell
.\manager\Prepare-Native.ps1
.\gradlew.bat -p manager :contract:test :app:testDebugUnitTest :app:assembleBeta :app:lintBeta
.\gradlew.bat -p manager :app:assembleLsposed :app:lintVitalLsposed
```

普通 `beta` 变体不含系统设置 Hook；不加实验 flags 的 `lsposed` 变体仅含设置入口。完整桌面实验变体需编译并核对原有 Root helper，使用官方 NDK r27d（27.3.13750724）：

```powershell
.\manager\Build-RootHelper.ps1 -NdkRoot '<NDK r27d 目录>'
.\gradlew.bat -p manager -PmanagerHomeProbe=true -PmanagerHomeExperiment=true -PmanagerHomeClickTrace=true -PmanagerHomeReloadUi=true -PmanagerHomeMulti=true :contract:test :app:testDebugUnitTest :app:assembleLsposed :app:lintVitalLsposed
```

生成的 APK 位于 `manager/app/build/outputs/apk/`。如果 helper 的长度或摘要不匹配，应停止；不得关闭校验或替换为非原始接口。仓库不分发编译期 API 二进制、生成 helper、SDK、设备固件或测试签名。

## 证据边界

管理器 0.1.24 的既有离线验证见 [原整理提交](https://github.com/Ghz114514/BetterMiWatch/blob/ca6236ca644c54122568301cb4345adbda19f60f/docs/BUILD.md) 和 [模块说明](../manager/README.md)。本仓库拆分仅改变构建输入的位置与文档，不修改安装包身份、权限或运行逻辑。自签版本不能替代原签名安装包，也不自动获得同签名协作权限。

## 拆仓验收

在不含快启工程的独立检出中，以本机缓存和新生成的测试证书完成普通 Beta、完整实验 LSPosed 和管理器 SDK 测试宿主的构建；162 项 Gradle 任务成功，合同 7 项与应用 140 项均通过（0 失败、0 跳过）。Beta 无模块入口；实验 APK 仅声明小米设置和桌面作用域，生成的 Root helper 与原长度和摘要一致。没有连接手表或新增发布 APK。
