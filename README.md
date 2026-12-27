# Oxygen-1.8.9

基于 Mixin 注入实现的 Minecraft 1.8.9 Forge 客户端。

中文 | [English](README_EN.md)

## 构建

> 需要 **JDK 17** 运行 Gradle，使用 **JDK 8** 编译/运行（Gradle 8.14.9 + Architectury Loom 0.10.0.5 + Kotlin 2.0.21 + Mixin 0.7.11）。`gradlew-jdk8.cmd` 会自动定位两者。

```bash
gradlew-jdk8.cmd clean build
gradlew-jdk8.cmd compileKotlin compileJava   # 改代码后的最低验证
gradlew-jdk8.cmd runClient                   # 启动开发客户端
```

- IDEA：Gradle JVM 设为 `17`，Project SDK / 运行 JDK 设为 `1.8`。
- 运行时若提示缺少 coremod，添加 VM 参数：`-Dfml.coreMods.load=org.oxygen.injection.MixinLoader`。
- 首次构建由 Loom 解析 Minecraft 1.8.9 / Forge / MCP 映射并缓存到 `~/.gradle/caches/essential-loom`（需要联网）。
- `runClient` 转发到等价的 `runDevClient`（见 `build.gradle.kts` 的 `loom.runConfigs`）。
- **不要开启断言（`-ea`）运行**：会触发 Forge 1.8.9 + Netty 4.0.23 的 `EmbeddedChannel.writeOutbound` 断言，进世界即崩。项目已在 `loom.runConfigs`、`runDevClient` 与 `.idea` 运行配置加入 `-da:io.netty...`；新建或重新生成运行配置时请保留该参数，或关闭 Enable assertions。

## 产物与分发

- 最终产物：`build/libs/Oxygen-<version>.jar`（`remapJar` 输出）；`Oxygen-<version>-dev.jar` 是未 remap 的中间产物，不要分发。
- Mixin 0.7.11 摊平进主 jar；Kotlin 标准库、javassist、annotations、Compose runtime 及其依赖以独立 jar 嵌在 `META-INF/jar/`，启动时由 `NestedJarLoader` 解压到 `config/oxygen/libs/` 并加载。
- 分发前确认 `META-INF/jar/kotlinx-coroutines-core-jvm-*.jar` 存在（缺失会在真实启动器进入 `ComposeHost` 时抛 `NoClassDefFoundError: kotlinx/coroutines/SupervisorKt`）。

## 项目结构

```
src/main/java       Java 源码与 Mixin
src/main/kotlin     Kotlin 源码
src/main/resources  资源、Mixin 配置与访问转换器
```

- 模块位于 `module/modules/<category>`，在 `ModuleManager` 注册；配置保存在 `run/Oxygen-1.8.9/` 的 profile 目录（`Module.json`、`clientsetting.json`、`HUD.json` 等）。
- 2D 绘制：`Canvas2D` + `Renderer2D`（`graphics/render2d`，1920×1080 虚拟画布）与 `BlurEngine`/`BackdropBlur`（`graphics/effects`）；着色器由 `ShaderManager`（`graphics/shaders`）统一缓存，具体效果经 `BlurShader`/`GlowShader`/`UiShader`/`SlugTextShader`/`SlugRasterShader` 使用。共享的 `ui_oxygen` program 由 `ShaderManager` 持有，`Renderer2D.dispose()` 只释放自身 VBO。
- Compose UI：`graphics/compose` 提供自研节点布局/输入与 `ComposeScreen`，组件/主题在 `gui/components`、`gui/theme`，设置绑定在 `gui/settings`；ClickGui、ClientSetting、HUD Editor、Accounts、主菜单均为 Compose 实现。
- HUD：HUD 组件是 `gui/hud/elements` 下的独立 `HudElement`（`SettingHost`）对象，由 `HudManager` 统一注册、派发与保存；HUD 编辑器为 `gui/hud/HudEditorScreen` + `HudEditorPanel`。
- 3D 渲染：`graphics/render3d`（`WorldRenderer3D`、`WorldToScreen`、效果 pass）在 `Render3DEvent` 中提交相机相对坐标，事件末尾按深度策略统一 flush 并恢复 GL 状态。

## 字体渲染

- **SLUG 单管线**（`graphics/text` + `graphics/shaders`）：AWT 整形（`layoutGlyphVector`，启用 GPOS kern）与字形轮廓提取 + CPU 打包 + GLSL 120 着色器；。
- 字形轮廓与打包在后台线程异步生成，未就绪时绘制占位字形；全部字形走解析路径并保持亚像素精度，缺字或后端不可用时显示占位或跳过渲染。
- SLUG 算法署名与分发说明见 [NOTICE](NOTICE)。

## 开发约定

详见 [AGENTS.md](AGENTS.md)。

## License

[GNU General Public License v3.0](LICENSE)
