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
| `core` | `ColorUtil`, `RectF`, `GlState` snapshot/restore, `RenderTarget` FBO wrapper, `ManagedTexture` (`TextureManager`-backed dynamic bitmap texture for HUD overlays) |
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
text commands are still submitted through `TextBridge`. Consecutive `Text` commands share a single
`GlState` capture/restore (the SLUG text path restores the program/VBO/attribs/texture units it
touches itself), so a HUD block with many lines costs one snapshot instead of one per line; the
shape batch is still flushed at every text boundary. `LayerQueue2D.sortedEntries()` reuses an
internal buffer (valid until the next call) and skips sorting when layer order is already
non-decreasing.

Generated bitmaps shown on HUD / overlays (e.g. album covers) should use `core.ManagedTexture`
rather than direct `glGenTextures` / `glTexImage2D`: it registers with `TextureManager` under a fixed
`ResourceLocation` (so updates replace the map entry instead of leaking locations), uploads via
`TextureUtil` with `GL_LINEAR` / `GL_CLAMP_TO_EDGE`, deletes with `deleteGlTexture()` (keeping
`GlStateManager`'s texture cache coherent), and supports `delete()` on deactivation.

`core.RenderTarget` wraps a vanilla `Framebuffer`: `bind()` records the previously bound framebuffer
and viewport and `unbind()` restores exactly those (not FBO 0 / the main framebuffer), so targets can
nest; `resize(w, h, useDepth = current)` keeps the depth attachment mode unless explicitly changed.

### Text caveat

Canvas2D text goes through `TextBridge` -> `OFontRenderer` (SLUG). Direct `OFontRenderer` calls
(`Oxygen.fontmanager.font(size).drawStringWithShadow(...)`) are used by the chat lines and chat
input field because Canvas2D text queued after the chat panel/background pass did not render in
that GUI overlay context. Prefer `Canvas2D.text` elsewhere; use the direct font path when drawing
text against a GUI screen where a Canvas2D batch precedes it.

Text glow (Epsilon-Edit `BlurText` analogue): `Canvas2D.text(..., glowRadius, glowPasses)` /
`TextBridge.drawText` / `OFontRenderer.drawStringGlow` emit the same glyphs once more in SLUG mode 2
(`vInfo.y = 2`). `slug_text.fsh` `glowCoverage()` samples `coverageAt` on a 9x9 Gaussian grid
(`sigma = radius*0.65`, sample radius `radius*1.1`, `pow(cov, 1.35) * 0.78`) around the fragment and
`slug_text.vsh` expands the glyph quad by `uGlowRadius * 1.1 + 1.5` device px so the halo has pixels;
`uGlowRadius` is set per `SlugRenderer.drawBatch` (`0` for normal text). Passes stack for a stronger
halo before the crisp text is drawn on top. Glow expects axis-aligned glyph quads per draw and only
applies to the analytic mode (no tracking / § codes).

Text-run batching: `Renderer2D.draw` brackets every contiguous run of `Text` commands with
`SlugRenderer.beginBatch()` / `endBatch()`. All glyphs of the run (any font, size or colour, including
shadow passes) accumulate into one shared vertex buffer and upload/draw in a single
`SlugRenderer.drawBatch`; the run captures one `SlugView` (matrix + viewport) instead of one per
string. Glow passes carry their own `uGlowRadius` uniform, so a glow draw flushes the pending batch
first and starts a new one. Underline/strikethrough decorations are immediate-mode quads and call
`SlugRenderer.flushTextBatch()` before drawing so blending order matches the old per-string flow.
`SlugTextPainter` reuses one shared vertex scratch (one painter is alive at a time on the render
thread, reset on construction) and `OFontRenderer` reuses its decoration list and run builder.

Layout cache & R8 fallback: `OFontRenderer.renderSlug` caches the §-parsed glyph layout (per-glyph
quad in logical px relative to the draw origin + header + palette index) in an LRU keyed by the
sanitized text; entries are invalidated when `GlyphStore.revision` changes (async glyph packed /
replacement) or the face changes (`releaseShapedFace` / `setFont` / store swap). Strings with
underline/strikethrough or fallback glyphs bypass the cache. When SLUG data is unavailable a glyph
falls back to `GlyphRasterAtlas`: CPU-rasterized R8 (GL_LUMINANCE) coverage bitmaps packed into one
512² atlas and drawn through the `slug_text` atlas branch (mode 1, `uAtlas` `.r`). Bitmaps are
produced by `GlyphStore`'s worker on `SlugPacker.pack` failure (`GlyphData.raster`), or lazily on the
render thread via `GlyphRasterAtlas.lazyRaster()` when the SLUG data textures are full
(`registerGlyph` returns -1); the atlas texture is uploaded on the first `drawBatch` after new
glyphs are added and disposed from `SlugRenderer.consumeReset()`.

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
   OptiFine is absent) and calls `WorldRenderer3D.flushDeferred()`. If that hook misses (e.g. an
   OptiFine build without the call), a `renderWorldPass` `RETURN` hook flushes at the end of the world
   pass (final framebuffer bound, before HUD/GUI, so overlays never paint above the HUD). The
   `updateCameraAndRender` `RETURN` hook is only a last resort for frames that aborted mid-world-pass.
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
  stays consistent with actual GL state. `GlState` covers FBO/renderbuffer binding, viewport, scissor,
  unit-0/1 texture binding & enable plus the original active texture unit, VBO/element-buffer binding,
  `program`, stencil func/op/mask/clear, line width/smooth, polygon mode/offset, blend/depth/alpha,
  lighting/lights/fog/normalize/colorMaterial/rescaleNormal, shade/cull mode, color mask and clear
  values. It does **not** save matrix stack contents (wrap matrix edits in `GlStateManager` push/pop).
  Its restore applies each cached value via `GlStateManager` and then via raw GL so the cache and GL
  agree even if a pass mixed raw `GL11` with `GlStateManager`.
  Avoid `glPushAttrib`/`glPopAttrib` (`OutlineRenderer` uses a stack of `GlState` instances instead):
  popping attributes resets GL behind `GlStateManager`'s back and desyncs its caches.
  Known scope limits of `GlState`: only texture units 0/1 are snapshotted (no unit 2+), and vertex-attrib
  enable bits plus `GL_TEXTURE_ENV` (`GL_COMBINE` etc.) are not captured. Passes that touch them
  (`SlugRenderer` uses unit 2, `Renderer2D` attribs 0..6, `BlurEngine` texture env) must restore them
  themselves; add them to `GlState` only with a matching cost review since captures are per-frame.
- The main framebuffer's depth-stencil renderbuffer is owned only by `OutlineRenderer.ensureStencilBuffer()`:
  it attaches in place, stores the renderbuffer ID in `Framebuffer.depthBuffer` (so vanilla FBO delete/resize
  frees and recreates it) and re-attaches whenever the FBO/renderbuffer IDs change. `BlurEngine` never uses
  stencil and must not modify `mc.framebuffer`'s depth renderbuffer.
- `GlowEspRenderer` snapshots with `GlState` (no private state object), binds its mask FBO through
  `OpenGlHelper.glBindFramebuffer` (works on GL 2.1 EXT fallback contexts) and drives matrices through
  `GlStateManager` push/pop. Its composite shader (`glow/overlay.vsh`) consumes `gl_Vertex` /
  `gl_ModelViewProjectionMatrix`, so the fullscreen quad is submitted with a static client vertex array
  (`glVertexPointer` + `glDrawArrays(GL_TRIANGLE_FAN)`) instead of `glBegin`. Anything that changes the
  caller's matrix stack outside push/pop or leaves scissor enabled into `composite()` breaks the glow pass.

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
