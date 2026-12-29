# OxygenGraphics

`org.oxygen.graphics` is the rendering foundation for Oxygen: a retained 2D canvas, a Compose runtime
host, a frame-scoped 3D overlay renderer, backdrop blur, and the SLUG font pipeline. It targets
Minecraft 1.8.9 / Forge (GL 2.1 / GLSL 120) on Java 8.

All rendering must happen on the **client main render thread**. GL state is captured/restored around
every pass (`core.GlState`), and shaders are compiled and cached centrally (`shaders.ShaderManager`).

## Coordinate and color conventions

| Space | Origin | Units | Used by |
|---|---|---|---|
| Virtual canvas | top-left | 1920 x 1080 by convention | `render2d`, `compose`, `effects` |
| Scaled GUI | top-left | `ScaledResolution` pixels | `HudSpace`, `VirtualCanvas.transform(sr)` |
| Camera-relative 3D | camera eye | `worldPos - RenderManager.viewerPos` | `render3d` |
| Framebuffer | bottom-left | display pixels | GL scissor / FBO passes |

Colors are non-premultiplied ARGB (`0xAARRGGBB`); `core.ColorUtil` provides alpha/color helpers.

`VirtualCanvas.transform(sr)` converts scaled GUI coordinates into virtual units:
`vx = (x - originX) / scale`, `vy = (y - originY) / scale`, `vs(size) = size / scale`.
`gui.hud.HudSpace` wraps the same transform plus SLUG font sizing/measurement for HUD code.

## Packages

| Package | Responsibility |
|---|---|
| `core` | `ColorUtil`, `RectF`, `GlState` snapshot/restore, `RenderTarget` FBO wrapper |
| `shaders` | `ShaderManager` cache/lifecycle, `GlShader`, `UiShader`, `BlurShader`, `GlowShader`, `SlugTextShader`, `SlugRasterShader` |
| `render2d` | `Renderer2D` (single VBO batch via `ui_oxygen`), `Canvas2D` recording API, `LayerQueue2D`, `Render2DCommand`, `IconBridge` (item/block atlas sprites), `Render2DStats` |
| `compose` | Compose runtime (`ComposeHost`, `ComposeScreen`), retained `Node` layout/input, `Modifier`, `Ui`, `VirtualCanvas`, `ScrollState`, `TextFieldState` |
| `effects` | `BlurEngine` / `BackdropBlur` (Jello and Kawase kernels, FBO capture, glow) |
| `render3d` | `WorldRenderer3D` (batched boxes/lines/meshes, flushed once per `Render3DEvent`; deferred after `Shaders.endRender()` under OptiFine shaderpacks), `Overlay3DShader` (VBO + GLSL 120 for the deferred pass), `WorldToScreen` (camera projection), `BoxBatch`, `LineBatch`, `MeshBuilder`, `effects.GlowEspRenderer`, `effects.OutlineRenderer` |
| `compat` | `OptifineShaders` (reflection-only detection of OptiFine's `shaderPackLoaded` / `Config.isShaders()`, no compile-time OptiFine dependency) |
| `text` | SLUG-only font pipeline: `OFontRenderer`, `TextBridge`, AWT shaping, `slug` glyph packing/atlas/rasterization |

GLSL sources live under `/assets/oxygen/shaders/` (`ui`, `blur`, `glow`, `font`, `world3d`).

## 2D drawing

```kotlin
val canvas = Canvas2D()
val sr = ScaledResolution(mc)
canvas.begin(sr)
try {
    canvas.roundRect(x, y, w, h, radius, color)          // virtual units, ARGB
    canvas.outline(x, y, w, h, radius, border, 1f)
    canvas.text(x, yCenter, "Oxygen", baseSize, 0xFFFFFFFF.toInt())
    canvas.texture(x, y, w, h, 0f, u0, v0, u1, v1, textureId)
    canvas.flush()
} finally {
    canvas.end()
}
```

`Renderer2D` batches compatible commands into one draw and submits them through the shared
`ui_oxygen` program. If compilation fails it falls back to immediate-mode quads for shapes;
text commands are still submitted through `TextBridge`.

### Text caveat

Canvas2D text goes through `TextBridge` -> `OFontRenderer` (SLUG). Direct `OFontRenderer` calls
(`Oxygen.fontmanager.font(size).drawStringWithShadow(...)`) are used by the chat lines and chat
input field because Canvas2D text queued after the chat panel/background pass did not render in
that GUI overlay context. Prefer `Canvas2D.text` elsewhere; use the direct font path when drawing
text against a GUI screen where a Canvas2D batch precedes it.

## 3D overlay

`WorldRenderer3D` is frame-scoped: `Render3DEvent` begins the frame at
`EntityRenderer.renderWorldPass` (after `disableFog()`), modules submit camera-relative geometry,
and the frame ends with a single batched flush that restores GL state. Never submit from other
threads or leave a frame open. `WorldToScreen` captures the camera matrices once per frame and
exposes allocation-free `projectCameraRel*` / `projectWorld*` helpers returning scaled GUI coords;
`WorldRenderer3D.beginWorld()` calls `WorldToScreen.captureCamera()` once per frame, after which `WorldToScreen.valid` is true.
`WorldToScreen` maps NDC straight to display pixels, so OptiFine's smaller gbuffers viewport
(`renderWidth/renderHeight`) still produces correct screen coordinates.

### OptiFine shaderpack compatibility (deferred pass, plan A1)

At `Render3DEvent` time an active shaderpack still owns the gbuffers FBO and program, so drawing
there mixes fixed-pipeline vertices into shader programs and pollutes `gaux1..4`. Instead:

1. `WorldRenderer3D.beginWorld()` checks `OptifineShaders.isActive()` (`Shaders.shaderPackLoaded`).
   When true, `endWorld()` keeps the batches (and queued `outlineEntity` / `glowEntities` calls)
   instead of flushing.
2. `MixinEntityRenderer` injects after OptiFine's `Shaders.endRender()` (`require = 0`, skipped when
   OptiFine is absent) and calls `WorldRenderer3D.flushDeferred()`. A second vanilla-only hook at
   `updateCameraAndRender` `RETURN` flushes anything still pending as a safety net.
3. The deferred flush runs on the main framebuffer after the final composite, with **depth testing
   disabled for the whole pass** (A1: overlays are always visible through terrain; the `depthTest`
   flag only preserves ordering). Geometry is drawn through `Overlay3DShader` (GLSL 120, VBO,
   `uProj`/`uModelView` uniforms from the matrices captured in `beginWorld`), so colors bypass the
   shaderpack's tonemapping/glow chain and stay accurate.
4. Queued effects run after the batches: `OutlineRenderer.outlineEntity` and
   `GlowEspRenderer.renderGlow` execute against the final framebuffer with `ProgramNone`.
   Tile-entity model outlines (`ChestESP` box mode) go through `WorldRenderer3D.outlineModel()`,
   which captures the current matrices and queues the stencil body for the same deferred phase.
   Tile-entity glow masks (`ChestESP` glow mode) go through `WorldRenderer3D.glowModel()`, which
   queues the model body with its matrices; `GlowEspRenderer.renderGlowModels()` renders all queued
   bodies into the glow mask (using the captured matrices, grouping identical color/radius/opacity)
   and composites once. Both APIs skip the shadow pass.

Never run `OutlineRenderer` stencil passes inside OptiFine's shadow pass: `OutlineRenderer`
checks `OptifineShaders.isShadowPass()` and `ensureStencilBuffer()` binds `mc.getFramebuffer()`
explicitly before attaching its depth/stencil renderbuffer, because the shadow FBO `sfb` is
bound while tile entities render there. Attaching a display-sized renderbuffer to `sfb` makes it
permanently `GL_FRAMEBUFFER_INCOMPLETE_DIMENSIONS` (log flood of `1286 ... fbStatus: 36057`).
The deferred flush also drains its own GL errors so OptiFine's `checkGLError` cannot misattribute
them to later passes.

Without OptiFine (or with shaders off) nothing is deferred and the original immediate flush path
runs unchanged. If a deferred frame is never flushed (hook missed) it is dropped in the next
`beginWorld()` rather than drawn stale.

## Shaders and state

- Never call `glCreateShader` / `glLinkProgram` directly; declare a `ShaderManager.Definition` and
  acquire a `GlShader` through the concrete shader wrapper.
- **Shared `ui_oxygen` lifetime**: `ShaderManager` owns every program. `Renderer2D.dispose()` only
  deletes its own VBO and clears its reference. Calling `UiShader.release()` or
  `ShaderManager.release("ui_oxygen")` from a screen/HUD teardown invalidates the cached program for
  every other `Canvas2D` / Compose host and causes `GL_INVALID_VALUE (1281)` spam on subsequent
  world renders.
- Capture and restore state with `core.GlState` around custom passes so `GlStateManager`'s cache
  stays consistent with actual GL state.

## Fonts

Font rendering is **SLUG only** — the legacy AWT bitmap path and the `FontBackend` / `TextShaping`
switches have been removed. AWT handles `layoutGlyphVector` shaping and glyph outline extraction;
glyphs are CPU-packed and rasterized on demand with GLSL 120 analytic shaders. Workers generate
glyphs asynchronously; unavailable glyphs show a placeholder or are skipped. Do not add a bitmap
fallback. Attribution and distribution notes are in the repository root `NOTICE`.

## Compose UI

`ComposeHost` runs the real Compose runtime (`Recomposer` + `NodeApplier`) on the caller thread via
`Dispatchers.Unconfined` and a `BroadcastFrameClock`, so recomposition, layout, and drawing all
complete synchronously in the same frame. `ComposeScreen` is a `GuiScreen` host that also disposes
the runtime in `onGuiClosed()` and rebuilds a fresh host on a later `initGui()` of the same screen
instance (used by singleton screens such as `ClickGui`). Do not reuse a disposed host directly.

## Intentional exceptions outside this package

Some rendering deliberately stays on the vanilla GL path and is not a migration target:

- `gui.splash.SplashAnimation` — early boot splash, runs before the graphics/font pipeline is ready
  and on FML's splash thread.
- `utils.ClientPhysic` — world-space 3D vanilla item model rendering for `ItemPhysic`.
- Vanilla render hooks (`Animation`, `MixinItemRenderer`, `MixinGuiContainer`, etc.) that only adjust
  `GlStateManager` matrices/lighting around vanilla draws.

See the repository root `AGENTS.md` for project-wide conventions and pre-commit checks.
