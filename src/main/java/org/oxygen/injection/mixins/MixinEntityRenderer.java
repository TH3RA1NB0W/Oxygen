package org.oxygen.injection.mixins;

import org.oxygen.event.events.Render3DEvent;
import org.oxygen.event.events.RenderFrameEvent;
import org.oxygen.graphics.render3d.WorldRenderer3D;
import org.oxygen.module.modules.render.CustomWeather;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.shader.ShaderGroup;

@Mixin(EntityRenderer.class)
public abstract class MixinEntityRenderer {
	Minecraft mc = Minecraft.getMinecraft();
	@Shadow
	private ShaderGroup theShaderGroup;
	
	@Shadow
	@Final
	private int[] lightmapColors;
	
	@Shadow
	@Final
	private DynamicTexture lightmapTexture;
	
	@Shadow
	private float torchFlickerX;

	@Shadow
	public void setupCameraTransform(float partialTicks, int pass) {}
	
	@Shadow
	private void orientCamera(float partialTicks) {}

	@Inject(method = "updateCameraAndRender", at = {@At("HEAD")})
	private void oxygen$renderFrame(float partialTicks, long nanoTime, CallbackInfo callbackInfo) {
		new RenderFrameEvent(partialTicks).call();
	}

	@Inject(method = "renderWorldPass", at = {@At("HEAD")})
	private void oxygen$weatherPostBegin(int pass, float partialTicks, long finishTimeNano, CallbackInfo callbackInfo) {
		if (pass == 2) {
			CustomWeather.onWorldPassBegin();
		}
	}

	@Inject(method = "renderWorldPass", at = {@At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;disableFog()V", shift = At.Shift.AFTER) })
	private void eventRender3D(int pass, float partialTicks, long finishTimeNano, CallbackInfo callbackInfo) {
		WorldRenderer3D.beginWorld(partialTicks);
		try {
			new Render3DEvent(partialTicks).call();
		} finally {
			WorldRenderer3D.endWorld();
		}
		GL11.glColor3f(1.0F, 1.0F, 1.0F);
	}

	/**
	 * OptiFine shaderpacks only: flush deferred 3D overlays after the shaderpack's final composite
	 * (main framebuffer, ProgramNone, full-display viewport). Skipped when OptiFine is absent.
	 */
	@Inject(
		method = "renderWorldPass",
		at = {@At(value = "INVOKE", target = "Lnet/optifine/shaders/Shaders;endRender()V", shift = At.Shift.AFTER)},
		require = 0
	)
	private void oxygen$flushDeferredAfterShaders(int pass, float partialTicks, long finishTimeNano, CallbackInfo callbackInfo) {
		WorldRenderer3D.flushDeferred();
	}

	/**
	 * Safety net: flush deferred 3D overlays at the end of the world pass (final framebuffer bound,
	 * before HUD/GUI drawing) if the OptiFine hook above did not run. No-op when nothing is pending,
	 * which is the normal case for both vanilla and a matched OptiFine endRender hook.
	 */
	@Inject(
		method = "renderWorldPass",
		at = {@At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;clear(I)V", ordinal = 1, shift = At.Shift.BEFORE)}
	)
	private void oxygen$weatherPostComposite(int pass, float partialTicks, long finishTimeNano, CallbackInfo callbackInfo) {
		// Composite before vanilla clears the depth buffer for the hand pass; otherwise the captured
		// depth texture is wiped to 1.0 and the post-process loses all world depth information.
		CustomWeather.onWorldPassEnd(partialTicks);
	}

	@Inject(method = "renderWorldPass", at = {@At("RETURN")})
	private void oxygen$flushDeferredAfterWorldPass(int pass, float partialTicks, long finishTimeNano, CallbackInfo callbackInfo) {
		WorldRenderer3D.flushDeferred();
		CustomWeather.onWorldPassEnd(partialTicks);
	}

	/** Last-resort safety net (after HUD/GUI) for frames whose world pass aborted before the hook above. */
	@Inject(method = "updateCameraAndRender", at = {@At("RETURN")})
	private void oxygen$flushDeferredFallback(float partialTicks, long nanoTime, CallbackInfo callbackInfo) {
		WorldRenderer3D.flushDeferred();
	}

}
