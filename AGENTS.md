# AGENTS.md

## 致命问题（改动前必看）

- **`-ea` 进世界必崩**：Forge 1.8.9 + Netty 4.0.23 的 `EmbeddedChannel.writeOutbound()` 内含 `assert future.isDone()`，开启断言时进世界会在 `FMLNetworkHandler.makeEntitySpawnAdjustment` 抛 `AssertionError`（`EmbeddedChannel.java:203`）。`build.gradle.kts` 的 `loom.runConfigs`、`runDevClient` 与 `.idea/runConfigurations/Minecraft_{Client,Server}.xml` 已加入 `-da:io.netty...`；重新生成运行配置或调试时不得丢失该参数。
- **共享 `ui_oxygen` shader 生命周期**：所有 GLSL program 统一经 `ShaderManager`/具体 Shader 对象管理；`Renderer2D.dispose()` 只能删除自己的 VBO 并清空实例引用，**绝不能调用 `UiShader.release()` / `ShaderManager.release("ui_oxygen")`**。`ui_oxygen` 被 HUD 的 `Canvas2D`、聊天面板与多个 Compose 宿主共享，任一 Compose 屏关闭时删除 program 会让其它持有旧 `GlShader` 的渲染器在随后世界渲染中每帧刷 `GL_INVALID_VALUE (1281) @ Post render`。
- **Mixin 类内不要声明并直接引用静态内部类**：Mixin 会把它识别为 mixin 类并抛 `NoClassDefFoundError: ... is a mixin class and cannot be referenced directly`；辅助类放到普通包中。
- **原版状态栏替换**：`NativeStatusHud` 为 `HudElement("status", ...)`，通过 Forge `RenderGameOverlayEvent.Pre` 取消 `HEALTH/FOOD/EXPERIENCE/ARMOR/AIR/HEALTHMOUNT/JUMPBAR`；**不要取消 Forge 的 `HOTBAR` Pre**——那会跳过原版 `GuiIngame.renderTooltip`，连带使 `Render2DEvent`/`RenderGuiEvent` 不触发、全部自绘 HUD 消失。物品栏由 `MixinGuiIngame` 在 `renderTooltip` HEAD 取消并在取消前手动派发 `RenderGuiEvent`。Forge 监听用 `@SubscribeEvent` 并注册到 `MinecraftForge.EVENT_BUS`（见 `Oxygen.registerEvent`），不要与模块的 `@EventTarget` 混淆。
- **Mixin 注册与资源**：Mixin 必须写在 `src/main/java`；新增 Mixin 必须注册到 `src/main/resources/mixins.oxygen.json`，编译后确认 `build/classes/java/main/mixins.oxygen.refmap.json` 生成。AT 文件为 `src/main/resources/oxygen_at.cfg`（`processResources` 输出 `META-INF/oxygen_at.cfg`），新增条目必须用 SRG 名（`field_xxx` / `func_xxx`）或未混淆的 Forge 成员名，MCP 名无效。资源只放 `src/main/resources/assets/oxygen/`，`ResourceLocation` 域统一用 `oxygen`，shader/字体等 classpath 路径为 `/assets/oxygen/...`。

## 构建与运行

- 环境：Minecraft 1.8.9 Forge 客户端（Gradle 8.14.9 + Architectury Loom 0.10.0.5 + Kotlin 2.0.21 + MCP `stable_22` + Mixin 0.7.11）。Gradle 守护进程用 JDK 17 启动、编译/运行用 JDK 8 toolchain，统一通过 `gradlew-jdk8.cmd` 执行，不要改系统 `JAVA_HOME`。
- 常用命令（项目根目录）：
  ```shell
  gradlew-jdk8.cmd compileKotlin compileJava   # 改代码后的最低验证
  gradlew-jdk8.cmd build                       # 完整构建，产物 build/libs/Oxygen-<version>.jar
  gradlew-jdk8.cmd runClient                   # 本地启动客户端
  ```
- `runClient` 实际映射到 `runDevClient`（`build.gradle.kts` 的 `afterEvaluate` 普通 `JavaExec` workaround，替代 Loom 0.10.0.5 在 Gradle 8.x 下不可用的 `RunGameTask`）；`remapJar` 已移除 Loom 默认 `copy` 动作以免输出被覆盖成空 jar。两处 workaround 不要删除。
- 打包：`build/libs/Oxygen-<version>.jar` 为已 remap 的发布包（`-dev.jar` 不要分发）。Mixin 0.7.11 摊平进主 jar；`kotlin-stdlib`、`javassist`、`annotations`、Compose runtime 及 `kotlinx-coroutines-core-jvm` 等放 `META-INF/jar/`，由 `NestedJarLoader` 解到 `config/oxygen/libs/`。**打包后确认 `META-INF/jar/kotlinx-coroutines-core-jvm-<ver>.jar` 存在**，缺失会在真实启动器加载 prod jar 时于 `ComposeHost.<init>` 抛 `NoClassDefFoundError`；`nested` 不要按 module 排除 `kotlinx-coroutines-core`。
- Compose 依赖：仅 `org.jetbrains.compose.runtime:runtime-desktop:1.7.3` + Kotlin 2.0.21 Compose 编译器插件，不带 `ui`/`foundation`/Skiko。
- 涉及 Mixin / 渲染 / 资源 / 构建 / 启动流程的改动，至少跑 `gradlew-jdk8.cmd build` 或 `runClient` 确认进游戏不崩。
- `src/main/kotlin/org/oxygen/gate/` 仅保留 `GlProbe`、`Render3DTest`、`WorldBlurProbe` 三个诊断工具源码；所有 gate 启动入口已移除，需要时手动临时接线。`OXYGEN_WIDTH`/`OXYGEN_HEIGHT`/`OXYGEN_FULLSCREEN` 仍可临时改窗口大小。

## 基础设施用法

- **2D 绘制**：`FlatUi` 已删除；界面/HUD/ESP/Nametags 统一走 `Canvas2D` + `Renderer2D`（`graphics/render2d`，1920×1080 虚拟画布；逻辑坐标用 `VirtualCanvas.transform(sr)` 换算）与 `BlurEngine`/`BackdropBlur`（`graphics/effects`，`panel(x,y,w,h).round(r).tint(argb).draw()`；旧 `utils.render.BlurEngine` 仅 Kotlin typealias 兼容）。圆角/描边/柔光用 `Canvas2D.roundRect/outline/shadow`，物品/方块图标用 `IconBridge.drawItem/drawBlock`，自定义贴图用 `Canvas2D.texture`（先加载纹理再取 `glTextureId`）。HUD 在标准 GUI 坐标下绘制，不要依赖外层遗留 `translate/scale`。
- **着色器**：GLSL 资源在 `/assets/oxygen/shaders/`（UTF-8，注释保持 ASCII），程序由 `ShaderManager.acquire(Definition)` 缓存/失败抑制，具体效果用 `BlurShader`/`GlowShader`/`UiShader`/`SlugTextShader`/`SlugRasterShader` 对象设置 uniform，业务代码不直接 `glCreateShader/glLinkProgram`。
- **字体/图标**：`graphics/text` + `Oxygen.fontmanager` 为 SLUG 单管线字体渲染（Legacy AWT 位图与 `FontBackend`/`TextShaping` 开关已移除，AWT 负责 `layoutGlyphVector` 整形与轮廓提取）；缺字/未就绪显示占位或跳过，不要再加回位图回退；`TextBridge` 对接 2D 管线（`Oxygen.start` 注入字体数据源，`graphics` 内不要引用 `managers`）；Compose 图标统一用 `gui/icons/OxygenIcons.kt`（`icons.ttf`）。
- **Compose UI**：`org.oxygen.graphics.compose` 提供自研节点布局/输入（`Box/Column/Row/Spacer/Text/Canvas`、`Modifier`、`ComposeHost`、`ComposeScreen`），组件与主题在 `gui/components`、`gui/theme`，设置绑定在 `gui/settings`。重组/布局/绘制必须全部在主渲染线程同步完成；`ComposeScreen` 在 `onGuiClosed` 释放宿主并支持同一实例再次 `initGui` 重建（单例屏如 `ClickGui.gui` 依赖此机制），不要绕过它手动复用已 dispose 的 host。设置值改动后调用 `controller.changed()`（`Setting.value` 非 snapshot）。
- **HUD 子系统**：HUD 组件是 `gui/hud/elements` 下的独立 `HudElement`（`SettingHost`）对象，不归属 Module；内置组件只在 `HudManager.ensureDefaults()` 注册，`HudManager` 经 `Oxygen.registerEvent` 注册到 `EventManager` 派发绘制/点击事件；元素 `id` 是 `HUD.json` 持久化键，需保持稳定。HUD 编辑器/配置面板是 `gui/hud/HudEditorScreen` + `HudEditorPanel`，布局/显隐/设置由 `HudConfig` 持久化。
- **3D 渲染**：走 `graphics/render3d`（`WorldRenderer3D`、`WorldToScreen`，坐标为相机相对坐标）与 `graphics/effects/BlurEngine`，新增效果不要直接手写旧式立即模式 GL。OptiFine 光影开启时（`compat/OptifineShaders` 反射检测 `Shaders.shaderPackLoaded`）`WorldRenderer3D` 不在 `Render3DEvent` 内立即 flush，而是延迟到 `Shaders.endRender()` 之后由 `MixinEntityRenderer` 调用 `WorldRenderer3D.flushDeferred()`，经 `Overlay3DShader`（自有 VBO + GLSL 120，`uProj`/`uModelView`）画到主帧缓冲，整段禁用深度测试（方案 A1，穿墙可见）；`outlineEntity`/`glowEntities` 也排队到该阶段执行。新增 3D 效果必须继续经 `WorldRenderer3D` 的批处理/排队 API 提交，不要在 `Render3DEvent` 里直接 GL 立即绘制或自行绑定 FBO/program（会在光影下污染 gbuffers 或错色）；`Shaders.endRender` 注入使用 `require = 0`，无 OptiFine 时必须保持跳过且不报错。方块实体模型描边（如 ChestESP Box）必须走 `WorldRenderer3D.outlineModel`、方块实体发光蒙版（如 ChestESP Glow）必须走 `WorldRenderer3D.glowModel`（捕获调用时矩阵；光影下排队到 `flushDeferred`、普通模式在 `endWorld` 分组合成；阴影 pass 跳过）；`OutlineRenderer.ensureStencilBuffer` 必须显式绑定 `mc.framebuffer` 再挂附件，绝不能依赖当前 FBO（OptiFine 阴影 pass 期间绑定的是 depth-only 的 `sfb`，误挂 display 尺寸 renderbuffer 会让阴影 FBO 永久 `INCOMPLETE_DIMENSIONS`）。
- **保留的旧式 GL 例外**：`gui/splash/SplashAnimation`（启动画面，在 `Minecraft.drawSplashScreen` 与 FML splash 线程早期运行，无法依赖 `Canvas2D`/shader/字体管线）、`utils/ClientPhysic`（`ItemPhysic` 的世界空间原版物品模型 + 矩阵变换）、以及 `Animation`/`MixinItemRenderer`/`MixinGuiContainer`/`MixinGuiIngame` 等原版渲染钩子的 `GlStateManager` 状态调整，均为有意保留，不要再当作未迁移项改动。
- **文件与语言**：配置文件通过 `FileManager`/`FileConfig` 管理并注册到 `FileManager`（`Oxygen.filemanager.save<T>()`）；面向玩家的文本走 `Lang.tr(key)`，同时补充 `zh_cn.lang` 与 `en_us.lang`。

## 模块与设置编写约定

- 模块放在 `module/modules/<category>`（`Combat / Movement / Render / Player / World`，客户端设置在 `module/modules/client` 且 `category = Category.ClientSetting`），继承 `Module` 并用 `@ModuleInfo(name = "...", category = Category.X)` 声明；新模块必须在 `ModuleManager.loadModules()` 中 `addModule(...)` 注册。
- 模块介绍写在语言文件 `clickgui.module.<模块名>.desc`（缺省回落 `clickgui.module.fallback`，由 `ClickGuiPanels.describeModule` / ClientSettingPage 查表），`zh_cn.lang` 与 `en_us.lang` 同时补充，不要在 Kotlin 中硬编码介绍或玩家可见文案。
- 不要绕开 `Module.toggle` 的 setter：它负责 `onEnable/onDisable`、`EventManager.register/unregister`、子模式同步和配置自动保存（`noSetEnable` 模块不参与开关键盘切换）；运行期启用/停用模块统一写 `toggle = true/false`。
- 设置通过 `SettingHost` 的类型化构建器声明：`booleanSetting / numberSetting / modeSetting / listSetting / textSetting / colorSetting / itemSetting`（实现在 `module/setting/settings`），支持 `visible`（`Setting.Visibility`）与 `onChanged` 回调。用 `by modeSetting(...)` 委托时读到的直接是裸值（`String/Double/Boolean/Int/List<String>/List<ItemStack>`），不要再写 `.value`；非委托声明（`val mode = modeSetting(...)`）或 `gui/settings` 绑定层用 `.value` 读写。
- 设置按 `name` 持久化：普通模块写 `<profile>/Module.json`，`Category.ClientSetting` 模块写 `clientsetting.json`（`ClientConfig`，目录内无该文件时回退读旧 `Module.json`）。重命名/删除设置会让旧值静默失效（未知键忽略，缺失/非法值回落默认），能保留旧名、默认值和声明顺序就不要改；确需改名要在提交/说明里注明兼容影响。
- 持久化时机：`Module.toggle` setter 自动保存对应配置；ClickGui 在 `onGuiClosed` 统一保存 `ModuleConfig`/`ClientConfig`；命令等修改设置后调用 `Command.saveModuleConfig(module)` 立即保存；HUD 设置由 `HudManager` 保存 `HudConfig`。统一走 `Oxygen.filemanager.save<T>()`，不要自己拼路径或写文件。
- 取值校验（`Setting.isValid/checkedValue`）：运行期写入非法值会回落默认值并打 warn 日志——`NumberSetting` 运行时要求有限且在 `[min, max]`，但配置加载（`SettingJson` → `setFromConfig`）会把有限的越界值夹取到范围内、仅 NaN/∞ 回落默认；`ModeSetting` 大小写不敏感匹配并规范为选项中的写法，非法值回落默认；`ListSetting` 单选恒保留 1 项（空则选第一项）、多选过滤未知项并去重；`TextSetting` 超过 `maxLength` 回落默认；`ColorSetting` 不允许 alpha 时强制不透明。新增设置类型要同时接入 `SettingJson`、`gui/settings` 绑定层与 `SettingHost` 构建器。
- 可选设置显示条件用 `Setting.Visibility { 条件 }` 或 `Setting.addVisibility { ... }`（多个条件需全部满足）；条件与 `onChanged` 中只读已初始化的属性，避免构造期 NPE。
- `SubModes` 不强制使用：模式少（2~3 个且逻辑简单）时继续用普通 `modeSetting` + 同一 `Module` 内分支；只有模式多且各模式带独立设置/事件逻辑、堆在一个 `Module` 里明显臃肿时，才用 `Module.setSubModes(defaultModeName, arrayOf(...), modeName = "Mode")` + `SubMode` 拆分（`Fly` 为参考示例）。
- 使用 `setSubModes` 时：子模式内用构建器声明的设置会自动并入 `module.settings` 并附加“当前模式被选中”的可见性；设置名在整个模块内大小写不敏感唯一，且不能与模式项名同名（否则 `require` 抛错）；拆分已有模块必须保留原设置名、默认值与顺序以兼容 `Module.json`。
- 子模式生命周期由 `Module` 管理：`toggle` setter 与 `UpdateEvent` 触发 `syncSubMode()`，自动调用 `onEnable/onDisable` 并 `EventManager.register/unregister`；不要在模块里手动注册子模式或自行维护 `activeSubMode`。
- 会抢占旋转、挖掘、背包点击或物品交互的模块要主动避让：`KillAura` 开启且 `KillAura.target != null`，或 `Scaffold` 开启且 `Scaffold.isBridging()` 时暂停自身动作并清理状态（`ChestAura`、`BlockBreaker` 的 `shouldYield()` 为参考）。让位时中断进行中的动作、释放旋转申请（`RotationManager.release()` 或不再续期）、清理残留目标；`setRotations` 的 `holdTicks` 不宜过长，避免让位后朝向残留。
- 涉及容器窗口点击的模块统一经 `InventoryActionLock` 协调：`canAct(this)` 通过后才操作，操作后 `markAction(this)`，模块 `onDisable` 时 `clearOwner(this)`；同一 tick 只允许一个模块操作背包窗口。
- 跨模块共享判定（物品需求、盔甲/剑评分、目标过滤等）抽到 `utils` 公共方法，不要在多个模块各写一套阈值。

## 事件、线程与 RotationManager

### 事件清单（均在对应 Mixin 调用点同步分发）

- 事件总线 `EventManager`：处理器用 `@EventTarget` 标注、单参数为 `Event` 子类；`register` 会沿类继承链扫描，按事件类型与优先级 `LOW(0) < MEDIUM(1) < HIGH(2)`（数值小的先执行）排序；`Event.call()` 会快照监听器、跳过派发过程中被注销的处理器并捕获单个处理器异常打印堆栈——不要让处理器异常每 tick 刷屏，也不要在处理器里做重活。
- `UpdateEvent`：`EntityPlayerSP.onUpdate` HEAD（客户端主线程，tick 开始、移动计算之前）。
- `MotionEvent PRE/POST`：`EntityPlayerSP.onUpdateWalkingPlayer`（`@Overwrite`）中，C03 发包前后；`PRE` 的 `yaw/pitch/x/y/z` 可改（发包直接读取其字段），`POST` 在发包后。
- `MoveEvent`：`EntityPlayerSP.moveEntity` 开头，改 `x/y/z` 即覆盖当 tick 位移。
- `StepEvent PRE/POST`：`EntityPlayerSP.moveEntity` 的 step 处理前后，`PRE` 读 `stepHeight`。
- `StrafeEvent`：`Entity.moveFlying` HEAD（移动输入作用于水平速度时）。
- `JumpEvent`：`EntityLivingBase.jump`（`@Overwrite`），取消可阻止起跳，或改 `motion`。
- `LivingUpdateEvent`：`EntityLivingBase.onEntityUpdate` HEAD，**每个存活实体**每 tick 都会触发，处理时先按 `event.entity` 过滤。
- `TickEvent`：`Minecraft.runTick` HEAD（客户端主线程，每个客户端 tick）。
- `KeyEvent`：`Minecraft.runTick` 的 `dispatchKeypresses` 之后，仅当前无界面且按键按下时触发；`ClickMouseEvent`：`clickMouse`（button=0 左键）/`rightClickMouse`（button=1 右键）HEAD。
- `AttackEvent`：`PlayerControllerMP.attackEntity` HEAD（主线程，攻击实体前）；`ClientSlotChangeEvent`：`syncCurrentPlayItem` 的 `InventoryPlayer.currentItem` 重定向（`SilentHotbar` 协调用）。
- `ChatEvent`：`GuiNewChat.printChatMessageWithOptionalDeletion` HEAD（客户端主线程），取消即拦截聊天消息。
- `PacketEvent`：`Send` 在 `NetworkManager.sendPacket` HEAD（通常在客户端主线程，保持轻量）；`Recieve` 在 `channelRead0` 的 `processPacket` 之前——运行在 **Netty IO 线程**，处理器内不要做重操作、不要操作 UI/GL/世界状态，只改包字段或取消；需要主线程处理的应把数据转交到主线程 tick。
- `Render2DEvent` / `RenderGuiEvent`：`MixinGuiIngame` 的 `renderTooltip` HEAD（取消物品栏绘制前派发）与 `NativeStatusHud` 手动派发；`Render3DEvent`：`EntityRenderer.renderWorldPass`（`disableFog` 之后）；均在主渲染线程，禁止在其他线程触碰。
- `WorldChangeEvent`：`Helper.onGameLoop`（`Minecraft.runGameLoop` HEAD）检测到 `theWorld` 实例变化时派发，客户端主线程。

### RotationManager

- `utils/rotation/RotationManager` 是静默服务器旋转/渲染旋转/输入重映射的唯一入口；在 `Oxygen.registerEvent()` 中全局注册，模块不要绕过它直接改 `player.rotationYaw/pitch` 发给服务端。
- 请求旋转：`RotationManager.setRotations(rotation, speed, [raytrace,] priority, holdTicks)`。`rotation` 为 null、NaN 或 pitch 超出 ±90 会被忽略；已有更高优先级请求生效时低优先级请求被拒绝（`RotationPriority`：`Lowest < Low < Medium < High < Highest`）；`holdTicks` 至少为 1，之后无新请求会平滑转回玩家真实朝向并自动结束。取消/让位用 `RotationManager.release()`。
- 读取：`getRotation()`（当前生效旋转或玩家真实朝向）、`getLastRotation()`、`getAnimationRotation()`/`getInterpolatedPitch(partialTicks)`（渲染插值用）、`isActive()`；`RotationUtils.serverRotation` 由 `RotationManager` 在 `MotionEvent` 中发布。
- `Rotations` 模块（`Category.ClientSetting`，`noSetEnable`）控制 `MovementFix`、`Head/Body/FullBody`、`SensitivityFixed`、`ModifyCrosshair` 等开关。`MovementFix` 开启时 `MixinMovementInputFromOptions` 在 tick 开头调用 `RotationManager.remapMovementInput()` 重映射移动输入；自写移动公式的模块必须用 `RotationManager.moveFixYaw(player)` 取 yaw（`MixinEntity.moveFlying` 与 `MixinEntityLivingBase.jump` 已接入），不能混用真实 `rotationYaw`。在 `MoveEvent` 里改 `event.x/z` 的移动模块要与 `Scaffold` 等其它同事件写入者互斥，避免互相覆盖。
- `RotationManager` 自身通过 `UpdateEvent(HIGH)` 做平滑/回正、`MotionEvent(LOW)` 注入发包旋转并更新头身渲染旋转（`rotationYawHead`/`renderYawOffset`）、`PacketEvent(Send)` 改写 `C03PacketPlayer` 的 yaw/pitch；不要另写一套发包时机或修改同一字段。

### 线程与渲染约束

- 世界/玩家状态、GL、`Canvas2D`/`Renderer2D`、`BlurEngine`、Compose 重组/布局/绘制都只能在客户端主渲染线程执行；`PacketEvent.Recieve` 回调在 Netty 线程，字体打包、账户设备码等待等后台任务完成后必须把结果投递回主线程再更新 UI/状态。
- 渲染线程内保持 GL 状态平衡（`Renderer2D`/`WorldRenderer3D`/`BlurEngine` 的既有封装已处理，不要在业务代码里手动乱改状态或直接写立即模式 GL）。
- 不要取消 Forge 的 `HOTBAR` Pre（见“致命问题”）；原版状态栏由 `NativeStatusHud` 经 `RenderGameOverlayEvent.Pre` 处理，HUD 绘制经 `HudManager` 与 `EventManager` 派发。

## 代码风格与注释规范

- 注释只保留必要的约束、原因、Mixin `@author/@reason`、`TODO`、`//noinspection`；不写大段设计说明、逐行解释或与代码无关的推广文案。KDoc 只给非显而易见的公共 API 写清契约/边界条件（如配置加载的夹取行为、线程约束）。
- 源码目录按语言分开：`src/main/java` 只放 `.java`（Mixin、Accessor/Invoker、需要 javac 注解处理器生成 refmap 的代码），`src/main/kotlin` 只放 `.kt`（模块、GUI、工具逻辑优先 Kotlin）。不要在 Kotlin 里写 `@Mixin`。
- 命名跟随现有风格：类型/对象 `PascalCase`，方法/属性 `camelCase`，常量 `UPPER_SNAKE_CASE`；Mixin 新增注入方法用 `oxygen$` 前缀（如 `oxygen$remapMovementInput`、`oxygen$setMoveSpeed`）避免与原版/其它 Mixin 成员冲突。
- 面向玩家的文本一律 `Lang.tr(key, ...)`（同时维护 `zh_cn.lang` 与 `en_us.lang`），模块介绍用 `clickgui.module.<name>.desc`，日志用 `Oxygen.logger`（log4j），不要用 `println` 或硬编码中英文文案。
- 模块/工具内访问游戏状态优先用 `MinecraftContext`（`player`/`world`/`connection`/`gameMode`/`hitResult`/`inGame`/`inWorld`/`currentScreen`）或 `MinecraftWrapper`，用 `val player = player ?: return` 早退，不要反复 `Minecraft.getMinecraft()` 或写 `mc.thePlayer != null && mc.theWorld != null`。
- 不要把异常静默吞掉：需要容错的边界（单个模块/设置/配置项出错不应拖垮其它功能）用 `runCatching { ... }.onFailure { Oxygen.logger.warn("...: ${it.message}") }` 记录原因；热路径（每 tick/每帧）避免抛异常或刷日志。
- 保持改动聚焦：不要顺手重构/重排无关文件或格式化整文件；删除或重命名公共类/方法/设置前先全局搜索引用，并遵守旧设置名兼容要求。
- 资源与源码统一 UTF-8；GLSL 注释保持 ASCII；协议为 GNU GPL v3.0（`LICENSE`），新增文件不需要额外版权头，除非用户明确要求。

## 提交前检查与 Git 提交流程

- Git 操作边界：除非用户明确要求，**不要主动执行 `git add` / `git commit` / `git push` 或创建提交**；完成改动后保留工作区并汇报。
- 开始工作前先 `git status --short`（工作区可能已有大量历史/他人未提交改动），不得覆盖、回滚或提交不属于本次任务的文件；不要用 `git add -A`/`git add .`，按路径逐个暂存本次改动的文件。
- 仅在用户要求提交时执行以下检查并提交：
  1. `gradlew-jdk8.cmd compileKotlin compileJava`，确认 BUILD SUCCESSFUL 且没有新增编译错误。
  2. 涉及 Mixin、资源、构建脚本、启动流程或渲染链路的改动，额外跑 `gradlew-jdk8.cmd build`，必要时 `gradlew-jdk8.cmd runClient` 实测进游戏、进世界不崩（注意不要开启 `-ea`）。
  3. `git diff --check` 确认没有行尾空白/冲突标记；`git status --short` 复核暂存列表，确认没有把 `run/`、`build/`、`.idea/`、`*.miora`、个人配置/日志/备份文件带入提交（`.gitignore` 已覆盖的不要强制添加）。
  4. 按“README 同步要求”检查 `README.md` / `README_EN.md` 是否需要同步更新。
  5. 提交信息简短准确概括本次改动（中文或英文均可，如 `Fix KillAura target switch`），不要使用“修复亿点历史问题”这类笼统描述，不保留无意义的中间/AI 生成提交；不要随意改写已有历史提交或强制推送。

## README 同步要求

- 修改架构、目录结构、配置格式/存储位置、事件顺序、渲染/线程约定、构建/打包/运行流程或公共 API 时，必须同步更新 `README.md` 与 `README_EN.md`：`README.md` 为中文主文档，`README_EN.md` 为对应英文版，两版描述同一事实、不一边多一边少。
- 新增/删除大型子系统、诊断工具或改运行方式时更新对应段落（构建、项目结构、字体渲染、ClickGui 等）；顺手修正与现状矛盾的过时描述（如已删除的类/目录、旧配置文件名、旧构建工具链），不要留着自相矛盾。
- README 只写面向使用者和贡献者的现状说明；详细开发规则写在 `AGENTS.md`，README 的“开发约定”保持指向 `AGENTS.md`，不重复整段规则。

