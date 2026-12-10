# Kin App 20218：界面预览分支

本分支以已有 `feat/smart-inapp-claim` 提交 `591f0b1` 为父提交，先同步 `20214` App 所需的本地问答、免登录 AI 客户端、调度 App 界面等依赖，再按交付顺序提交四轮界面改动；不是守护或服务端分支。

| App 构建号 | 本轮改动 |
| --- | --- |
| `20215` | 可随时切回简体中文的「二次元」界面语言，独立于风格和深浅模式。 |
| `20216` | Miuix 与 COUI 界面风格，保留液态玻璃和 Metric。 |
| `20217` | 参考 SukiSU 重排关于页；独立主题设置、预览、Miuix 动态取色、背景和底栏。 |
| `20218` | 四种风格都能独立选固定／实色悬浮／液态玻璃底栏及玻璃卡片，保留各自的布局、配色与旧默认。 |

入口：**关于 → 主题设置 → 底栏与材质**。界面语言在 **关于 → 设置 → 外观 → 界面语言**。

## 从公开源码构建

使用 JDK 21、Android SDK Platform 37.0、Gradle Wrapper 9.5.1；minSdk 33 / targetSdk 35。先接受 SDK 许可并设置 `ANDROID_HOME` 或项目私有的 `local.properties`，然后运行：

```sh
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

Windows 用 `gradlew.bat`。可单独运行 `:app:testDebugUnitTest --tests com.ktwo.cts.ui.KinGlassStyleRuntimeTest`：该用例使用 Android API 35 的 Robolectric 原生运行时，在支持的 x86‑64 宿主上跑真实 Compose 和本机 DataStore，不需要接手机。它不验证成品 APK 的 GPU 折射。

- 未配置发布签名时 Gradle 生成调试签名，不能覆盖原签名包。仓库不包含 APK、签名库或生产构建配置；公开构建不追求与已有原签名 APK 逐字节相同。
- Rust `ctssampler` 源码随原仓库保留，原 CI 配有从源码编译 ARM64 采样库的步骤。本地不编它也可以构建，Kotlin 保留缺少采样库时的回退。
- `ctsAiEndpoint` 默认留空：不启用云建议，不生成匿名安装 ID 或发请求；本地问答不受影响。自托管时在本机的 Gradle 配置中提供**完整的 HTTPS 端点**（示例 `https://kin.example.invalid/socfreq/v1/ai/kin-tune`），不要在 URL 中放凭据、查询串或片段。公开源码保留仓库原有的公开更新/授权地址和验签公钥，不附带客户端密钥。

## 参考和许可

- Miuix：公开依赖 `top.yukonga.miuix.kmp`（`miuix-ui-android`、`miuix-preference-android` 和 `miuix-blur-android`，均为 `0.9.2`），[源码与版本](https://github.com/compose-miuix-ui/miuix/tree/v0.9.2)。组件注释保留了来源。现有 `ui/liquid` 与 `FloatingBottomBar` 的相关改编亦注明 [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) 与 Compose Miuix 示例；[Apache 2.0 正文](third-party/APACHE-2.0.txt)。
- [SukiSU-Nova `1439545`](https://github.com/SukiSU-Nova/SukiSU-Nova/tree/1439545f12bffe0263690ba862139b70ee5f20cf) 为关于页和主题设置的布局参考；没有引入该项目的安装包、图标、主题商店、贡献者素材或完整源码。COUI 是参考 ColorOS 风格的自有 Compose 实现，不含 OPPO 私有 SDK。
- 二次元文案在 Kin 中实现，不分发原始台词参考文件。继续保留项目原有 `LICENSE` 及各文件内的署名。
