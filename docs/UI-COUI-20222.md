# Kin 20222 · COUI 动态光学底栏

基于原签 20221。只有 **COUI → 底栏样式 → 液态玻璃** 使用 COUI-Kit 光学管线。它直接调用 [COUI-Kit v17.0.0](https://github.com/ItosEO/COUI-Kit/tree/6ace0ce13878de5b85de885e73dd2753466261e1) 的 `CouiBackdrop`、`couiFloatingSurface`、`CouiTouchMotion`、`CouiPressMotion` 与 `rememberCouiSpotlight(OpaqueSmall2)`。正文采样提供实时材质、轮廓和焦散；跟手光在材质后、文字图标前绘制，随触点移动，松开淡出。只适配单胶囊，不把上游 demo、侧边附件或导航栈移入 Kin。四个页签、拖选、键盘和读屏入口仍由 Kin 管理。

- Android 14 及以上的硬件加速窗口启用。无法初始化、软件绘制或窄窗口时保留可点击底栏，不改已保存选项。底栏不采样自身，COUI 与原有 Miuix Backdrop 不同时录制；其余风格、固定/实色悬浮、卡片、圆角、壁纸、首页/功能/关于顶栏不变。
- 构建使用 SDK 37.2 满足 AAR 声明的最低 37.1；minSdk 33 / targetSdk 35 与 20221 相同。只依赖 [Maven Central `io.github.itoseo:coui:17.0.0`](https://repo.maven.apache.org/maven2/io/github/itoseo/coui/17.0.0/)，不引入 Navigation3 和图标模块。AAR SHA-256 `2582cb750509aeaf9eb89a61937948760b9f894c8ad195b5582946ef79895f4e`；源码 JAR SHA-256 `96b81b08a67e17789d92286d5bc05c2cd2aba81185b7d43f7613e28a2f206171`。
- 本版本通过已发布二进制使用 COUI-Kit，未修改库文件。MPL-2.0 覆盖源码见[固定提交](https://github.com/ItosEO/COUI-Kit/tree/6ace0ce13878de5b85de885e73dd2753466261e1)及[Maven 源码 JAR](https://repo.maven.apache.org/maven2/io/github/itoseo/coui/17.0.0/coui-17.0.0-sources.jar)。随包收录发布版 LICENSE / NOTICE / Skia BSD / AndroidX Apache-2.0 原文；不在 App 中引用上游 ColorOS 图标及开关图片，并检查它们未进入成品。COUI-Kit 是社区实现，并非 OPPO SDK。
- 宿主原生测试覆盖实际四页签内容、语义动作及软件回退；它没有用于 Kit 的 Mesh/GPU 着色器，不将其当作真机光效验收。仅改 App，不发布 OTA，不调整任何调度、权限或系统服务。
