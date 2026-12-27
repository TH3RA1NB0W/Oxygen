# Oxygen-1.8.9

A Minecraft 1.8.9 Forge utility client implemented with Mixin injection.

[中文文档](README.md) | English

## Build

> **JDK 17** is required to run Gradle, with **JDK 8** as the compile/run toolchain (Gradle 8.14.9 + Architectury Loom 0.10.0.5 + Kotlin 2.0.21 + Mixin 0.7.11). `gradlew-jdk8.cmd` locates both automatically.

```bash
gradlew-jdk8.cmd clean build
gradlew-jdk8.cmd compileKotlin compileJava   # minimum check after code changes
gradlew-jdk8.cmd runClient                   # launch the dev client
```

- IDEA: set **Gradle JVM** to `17` and the Project SDK / runtime JDK to `1.8`.
- If the coremod fails to load at runtime, add the VM option: `-Dfml.coreMods.load=org.oxygen.injection.MixinLoader`.
- The first build resolves Minecraft 1.8.9 / Forge / MCP mappings via Loom and caches them under `~/.gradle/caches/essential-loom` (network required).
- `runClient` forwards to the equivalent `runDevClient` (see `loom.runConfigs` in `build.gradle.kts`).
- **Never run with assertions enabled (`-ea`)**: it trips the Forge 1.8.9 + Netty 4.0.23 `EmbeddedChannel.writeOutbound` assertion and crashes on world join. The project adds `-da:io.netty...` in `loom.runConfigs`, `runDevClient` and the `.idea` run configurations; keep that option (or disable Enable assertions) if you create or regenerate IDEA run configurations.

## Artifacts & Distribution

- Final artifact: `build/libs/Oxygen-<version>.jar` (output of `remapJar`); `Oxygen-<version>-dev.jar` is an unremapped intermediate and must not be distributed.
- Mixin 0.7.11 is flattened into the main jar; the Kotlin stdlib, javassist, annotations, Compose runtime and their dependencies are embedded as separate jars under `META-INF/jar/`, extracted to `config/oxygen/libs/` by `NestedJarLoader` at startup and added to the classpath.
- Before distributing, verify that `META-INF/jar/kotlinx-coroutines-core-jvm-*.jar` is present (without it the production jar crashes in `ComposeHost` with `NoClassDefFoundError: kotlinx/coroutines/SupervisorKt`).

## Project Structure

```
src/main/java      Java sources and Mixins
src/main/kotlin    Kotlin sources
src/main/resources Assets, Mixin config and access transformer
```

- Modules live in `module/modules/<category>` and are registered in `ModuleManager`; configs are stored in profile directories under `run/Oxygen-1.8.9/` (`Module.json`, `clientsetting.json`, `HUD.json`, etc.).
- 2D rendering: `Canvas2D` + `Renderer2D` (`graphics/render2d`, 1920×1080 virtual canvas) and `BlurEngine`/`BackdropBlur` (`graphics/effects`); shader programs are cached by `ShaderManager` (`graphics/shaders`) and used through `BlurShader`/`GlowShader`/`UiShader`/`SlugTextShader`/`SlugRasterShader`. The shared `ui_oxygen` program is owned by `ShaderManager`; `Renderer2D.dispose()` only releases its own VBO.
- Compose UI: `graphics/compose` provides the in-house node layout/input and `ComposeScreen`; components/theme live in `gui/components` and `gui/theme`, setting bindings in `gui/settings`. ClickGui, ClientSetting, HUD Editor, Accounts and MainMenu are all Compose-based.
- HUD: HUD components are standalone `HudElement` (`SettingHost`) objects under `gui/hud/elements`, registered/dispatched/persisted by `HudManager`; the HUD editor is `gui/hud/HudEditorScreen` + `HudEditorPanel`.
- 3D rendering: `graphics/render3d` (`WorldRenderer3D`, `WorldToScreen`, effect passes) submits camera-relative geometry during `Render3DEvent`, flushes by depth policy at the end of the event and restores GL state.

## Font Rendering

- **SLUG-only pipeline** (`graphics/text` + `graphics/shaders`): AWT shaping (`layoutGlyphVector`, GPOS kern enabled) and outline extraction + CPU packing + GLSL 120 shaders.
- Glyph outlines and packing are generated asynchronously on worker threads with a placeholder until ready; every glyph uses the analytic path with subpixel precision, and missing glyphs or an unavailable backend fall back to a placeholder or are skipped.
- SLUG attribution and distribution notes are in [NOTICE](NOTICE).

## Development Conventions

See [AGENTS.md](AGENTS.md).

## License

[GNU General Public License v3.0](LICENSE)
