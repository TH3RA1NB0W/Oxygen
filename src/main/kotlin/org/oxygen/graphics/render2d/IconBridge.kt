package org.oxygen.graphics.render2d

import net.minecraft.block.Block
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.renderer.texture.TextureMap
import net.minecraft.item.ItemBlock
import net.minecraft.item.ItemStack

/**
 * Bridges Minecraft item/block icons into OxygenGraphics as regular [Render2DCommand.Texture]
 * quads sampling the block/item atlas (`TextureMap.locationBlocksTexture`).
 *
 * Because icons are recorded into [Canvas2D] like any other textured quad, they batch with the rest
 * of the UI pass and respect scissor/layer ordering; no immediate-mode GL calls are issued here.
 * Mirrors FlatUi.drawItemIcon/drawBlockIcon (sprite lookup + 0xFFFFFFFF tint fallback to gray tile).
 */
object IconBridge {

    private val mc: Minecraft get() = Minecraft.getMinecraft()
    private val blockSprites = HashMap<Block, TextureAtlasSprite?>()
    private var atlasIdCache = 0

    /** Drops cached sprites (call together with resource reload if models change). */
    fun invalidate() {
        blockSprites.clear()
        atlasIdCache = 0
    }

    /** Draws an item stack icon (blocks use the baked block model sprite, items use the item model). */
    fun drawItem(
        canvas: Canvas2D,
        stack: ItemStack?,
        x: Float, y: Float, w: Float, h: Float,
        tint: Int = 0xFFFFFFFF.toInt()
    ) {
        val item = stack?.item ?: return
        if (w <= 0f || h <= 0f) return
        val sprite = if (item is ItemBlock) {
            blockSprite(item.block)
        } else {
            try {
                mc.renderItem.itemModelMesher.getParticleIcon(item, stack.itemDamage)
            } catch (_: Throwable) {
                null
            }
        }
        drawSprite(canvas, sprite, x, y, w, h, tint)
    }

    /** Draws a block icon using its default-state particle sprite. */
    fun drawBlock(
        canvas: Canvas2D,
        block: Block?,
        x: Float, y: Float, w: Float, h: Float,
        tint: Int = 0xFFFFFFFF.toInt()
    ) {
        if (block == null || w <= 0f || h <= 0f) return
        drawSprite(canvas, blockSprite(block), x, y, w, h, tint)
    }

    /** Draws a raw atlas sprite quad (exposed for tests / other atlas consumers). */
    fun drawSprite(
        canvas: Canvas2D,
        sprite: TextureAtlasSprite?,
        x: Float, y: Float, w: Float, h: Float,
        tint: Int = 0xFFFFFFFF.toInt()
    ) {
        if (sprite == null) {
            canvas.roundRect(x, y, w, h, 2f, 0xFF888888.toInt())
            return
        }
        val atlas = atlasId()
        if (atlas == 0) {
            canvas.roundRect(x, y, w, h, 2f, 0xFF888888.toInt())
            return
        }
        canvas.texture(
            x, y, w, h, 0f,
            sprite.minU, sprite.minV, sprite.maxU, sprite.maxV,
            atlas, tint
        )
    }

    private fun blockSprite(block: Block): TextureAtlasSprite? {
        if (blockSprites.containsKey(block)) return blockSprites[block]
        val sprite = try {
            mc.blockRendererDispatcher.blockModelShapes.getTexture(block.defaultState)
        } catch (_: Throwable) {
            null
        }
        blockSprites[block] = sprite
        return sprite
    }

    private fun atlasId(): Int {
        if (atlasIdCache == 0) {
            atlasIdCache = try {
                mc.textureManager.getTexture(TextureMap.locationBlocksTexture)?.glTextureId ?: 0
            } catch (_: Throwable) {
                0
            }
        }
        return atlasIdCache
    }
}
