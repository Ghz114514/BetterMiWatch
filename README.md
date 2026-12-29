# Better Mi Watch · 快捷启动

为圆屏 Android 手表设计的快捷启动器。把手表下键的单击动作绑定到「快捷启动」，即可在当前画面上打开右下角的弧形托盘。转动表冠选应用，点图标打开。

[下载 0.3.4 测试版](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.4-beta) · [透明回退版](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.0-beta) · [反馈问题](https://github.com/Ghz114514/BetterMiWatch/issues) · [第三方组件](THIRD_PARTY_NOTICES.md)

| 经典深色 | 普通柔光 |
| :---: | :---: |
| ![右上方单条白弧标明选中的图标](docs/compact-dark.png) | ![浅色表盘下的连续玻璃托盘](docs/compact-light.png) |

以上为项目自绘的测试表盘和图标，用于展示布局。设备上会显示所选应用的实际图标。系统实时磨砂需在支持的设备上查看。

## 选哪个版本

| 版本 | 适合谁 | 操作范围 |
| --- | --- | --- |
| **Q · 独立版** `standalone` | 日常使用，建议先装这个 | 从桌面或已绑定的下键进入。支持表冠、沿弧滑动和点按启动 |
| **A · 受限验证版** `probe` | 已验证的国行小米 Watch 5 eSIM 固件 | 在系统按键入口中再次单击下键，打开停在右上方的应用。保留点按与入口诊断 |

两个 APK 都用 `com.ghzzz.bmw.ql`。同一发行批次使用同一签名，二选一安装。切换版本前请核对版本号与签名。自行构建的测试包通常使用另一把密钥，无法直接覆盖发布包。卸载会清除本地设置。

**关于再次按下键**　0.3.4-a 在国行小米 Watch 5 eSIM、Android 15、OS4.0.196.0.VOFAECNXM、系统桌面版本码 601003 上已通过实体下键复测。A 版要求调用入口的系统组件具有桌面的签名权限，其他固件或第三方桌面可能无法打开 A 版。遇到这种情况，用同一发布批次的 Q 覆盖安装，保留配置。Q 版不自动确认第二次按键。

**使用 A 版**　从亮屏解锁的表盘按下键进入。等图标停稳，再单击一次下键。快速双击和长按仍按系统设置执行。若从桌面进入、未通过验证或已选「仅点按」，请直接点图标。实现、信任边界和实测范围见 [技术说明](TECHNICAL.md)。

## 第一次使用

1. 安装 APK，从手表应用列表打开「快捷启动」。点「添加应用」，选好后点「完成」。最多可添加 12 项。
2. 在手表的系统按键设置里，将下键的**单击**动作设为「快捷启动」。建议先记下原绑定，方便恢复。若系统不支持自定义下键，也可从应用列表打开。
3. 亮屏解锁后按一下下键。右上方稍大的图标代表当前选择，点任意可见图标都能直接启动对应应用。
4. 要调整顺序或首选，长按面板空白处进入设置，打开「管理应用」。如果关闭了「启用快启」，再次打开应用会直接进入设置，可在这里重新开启。

| 想做什么 | 怎么操作 |
| --- | --- |
| 切到前一项或后一项 | 转动表冠，或在托盘内沿圆弧滑动。列表循环，表冠方向可反转 |
| 收起托盘 | 点空白处、返回，或等候自动关闭。默认 4 秒，可选 2、4、6、10 秒 |
| 选择下次从哪一项开始 | 在「操作设置」中点按「首选策略」，循环切换固定首选、记住上次打开、记住上次滚动位置 |
| 调整材质 | 在「柔光玻璃」中选择普通、弱光、高对比度或经典深色，并查看预览 |

选用「记住上次滚动位置」后，即使没有打开应用，下次也会回到上次滚动停稳时选中的图标。重新排序后仍按应用匹配。若该项不可用，会从第一个可用项开始。若要回到不支持此策略的旧版本，请先切回固定首选或记住上次打开。

## 外观与兼容性

一片半透明玻璃沿屏幕弧度包住最多三枚图标。打开时整片托盘从右下方弹入，空闲超时后向右下方退场。经典深色用一条短白弧标出选中的图标。其他材质保留圆形底光。外壳、图标和高光由 Android Canvas 绘制。

0.3.4 在符合条件的 Android 12 及以上设备上尝试局部实时磨砂。弹入时玻璃和下方的模糊区域一起移动。系统合成器处理背景，应用不采集屏幕。最外圈保留原有反射。省电、系统不支持或运行过慢时使用透明玻璃。需要完全关闭磨砂可覆盖安装同签名、同版本码的 [0.3.0](https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.0-beta)。两版均为测试包。

应用要求 Android 11（API 30）及以上的手表系统，可独立运行，无需 LSPosed。兼容性取决于固件是否提供应用启动入口、下键映射和表冠滚动事件。表冠无响应时可以沿弧滑动。若图标失效，请在「管理应用」中重新选择。

## 本地数据与反馈

- 只查询系统允许访问的可启动应用。从系统加载名称和图标。应用内保存所选组件标识、签名摘要、安装时间、偏好以及上次打开或选中的组件。启动前复核所选组件，避免误开其他应用。
- 配置保存在应用私有目录。应用私有缓存仅保存已选项的标准化图标，系统可回收。应用无需联网、悬浮窗或无障碍服务权限。基础功能不依赖常驻后台服务。
- A 版在「入口诊断」中保留当前进程最近的事件，也会向系统日志输出 `QuickLaunchA` 诊断信息。报告问题时请附版本、系统大版本、操作顺序和结果，隐去账号、设备标识和通知内容。无需上传完整系统日志。

## 从源码构建

准备 JDK 17 或兼容的 JDK、Android SDK Platform 35 和 Build Tools 34.0.0。设置 `JAVA_HOME` 与 `ANDROID_HOME`，或在本地 `local.properties` 指定 SDK 路径。项目使用 Gradle Wrapper 8.9、Android Gradle Plugin 8.7.2 和 Kotlin 2.1.21。首次解析依赖与 Robolectric 平台测试资源需要联网。

在项目根目录执行以下命令。Windows 使用 `.\gradlew.bat` 代替 `./gradlew`。

```sh
./gradlew :domain:test :quicklaunch:testStandaloneDebugUnitTest :quicklaunch:testProbeDebugUnitTest
./gradlew :quicklaunch:lintStandaloneBeta :quicklaunch:lintProbeBeta
./gradlew :quicklaunch:assembleStandaloneBeta :quicklaunch:assembleProbeBeta
```

| 构建 | 默认产物 |
| --- | --- |
| Q | `quicklaunch/build/outputs/apk/standalone/beta/quicklaunch-standalone-beta.apk` |
| A | `quicklaunch/build/outputs/apk/probe/beta/quicklaunch-probe-beta.apk` |

默认 `beta` 构建启用 R8 压缩，使用开发环境的 Android 调试签名。不要提交密钥或签名密码。开发者若需持续更新自有发行包，请单独管理签名凭据。

- [domain](domain/) 包含会话状态机、圆弧几何、表冠输入和配置模型。
- [quicklaunch](quicklaunch/) 包含入口与面板、Canvas 绘制、应用目录、DataStore 和设置界面。
- [tools](tools/README.md) 包含生成十二张原生透明纹理的桌面工具。可用 `java -Djava.awt.headless=true tools/BakeGlass.java` 逐像素校验资源。安装 Android Build Tools 36.0.0 后，可在 Windows 使用 PowerShell 7 运行 `./Verify-Beta.ps1` 复核两份 APK 的签名、权限、组件、资源、原生库和 DEX。
- 本地单元与 Robolectric 测试覆盖状态、交互、配置和布局。图形测试输出位于 `quicklaunch/build/frames/`。实体下键、表冠手感、厂商窗口转场与系统升级仍需在目标固件上核验。

## 许可

项目原创代码按 [Apache License 2.0](LICENSE) 发布。第三方组件的许可与归属见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。本项目为独立开发，与设备厂商无隶属关系。
