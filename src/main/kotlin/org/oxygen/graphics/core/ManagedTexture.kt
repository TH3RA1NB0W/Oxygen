package org.oxygen.graphics.core

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.client.renderer.texture.TextureUtil
import net.minecraft.client.resources.IResourceManager
import net.minecraft.util.ResourceLocation
import java.awt.image.BufferedImage

/**
 * TextureManager-backed dynamic bitmap texture for HUD overlays (album covers, generated icons, ...).
 * Keeps raw glGenTextures/glTexImage2D/glDeleteTextures out of business code:
 *  - Registers under a fixed [location] via TextureManager.loadTexture so updates replace the map
 *    entry in place (TextureManager.deleteTexture / getDynamicTextureLocation would otherwise leave
 *    stale map entries or leak a new location per update).
 *  - Uploads through TextureUtil with GL_LINEAR / GL_CLAMP_TO_EDGE parameters so bilinear downscaling
 *    matches DynamicTexture-quality filters, and GlStateManager's texture cache stays coherent.
 *  - Participates in vanilla resource reloads by re-uploading its BufferedImage (skipped once [delete]
 *    has released the image reference).
 *
 * Must be created, updated and deleted on the client render thread.
 */
class ManagedTexture(
    private val location: ResourceLocation,
    private val blur: Boolean = true
) {
    private var texture: Bitmap? = null

    val textureId: Int
        get() = texture?.let { if (it.isAlive) it.glTextureId else 0 } ?: 0

    /** Uploads [image] and replaces the previous contents; returns the GL texture id (0 on failure). */
    fun update(image: BufferedImage): Int {
        val next = Bitmap(image, blur)
        val loaded = try {
            Minecraft.getMinecraft().textureManager.loadTexture(location, next)
            next.glTextureId >= 0
        } catch (_: Throwable) {
            false
        }
        if (!loaded) {
            next.release()
            return textureId
        }
        val old = texture
        texture = next
        old?.release()
        return next.glTextureId
    }

    /** Deletes the GL texture and drops the backing image; safe to call repeatedly on the render thread. */
    fun delete() {
        texture?.release()
        texture = null
    }

    private class Bitmap(private var image: BufferedImage?, private val linear: Boolean) : AbstractTexture() {
        val isAlive: Boolean get() = image != null && glTextureId >= 0

        override fun loadTexture(resourceManager: IResourceManager) {
            val img = image ?: return
            TextureUtil.uploadTextureImageAllocate(getGlTextureId(), img, linear, true)
        }

        fun release() {
            image = null
            deleteGlTexture()
        }
    }
}
