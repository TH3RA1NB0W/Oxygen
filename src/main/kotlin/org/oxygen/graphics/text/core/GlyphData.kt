package org.oxygen.graphics.text.core

/** 局部 [0,1] 坐标 -> em 坐标：emX = originX + localX * sizeX；emY = originY + localY * sizeY。 */
data class GlyphLocalTransform(
    val originX: Float,
    val originY: Float,
    val sizeX: Float,
    val sizeY: Float
)

/**
 * 一个字形打包后的 SLUG 数据（纯 CPU，尚未落到数据纹理）。
 *
 * 曲线按轮廓连续存储并共享端点：曲线 i 的起点/控制点位于 texel `loc`（x0,y0,cx,cy），终点位于 texel `loc+1`
 * 的 xy；下一条连续曲线直接复用 `loc+1` 作为起点/控制点 texel。因此一条轮廓 n 条曲线只占 n+1 个曲线 texel。
 * 曲线坐标均为归一化局部 [0,1]（y 向上）。
 *
 * band 索引（双射线）：
 * - 水平 band（按 y 划分，bandCountY 个）列表按曲线 maxX 降序，供水平射线提前终止；
 * - 垂直 band（按 x 划分，bandCountX 个）列表按曲线 maxY 降序，供垂直射线提前终止；
 * - `bandMeta` 前 bandCountY 项为水平 band，随后 bandCountX 项为垂直 band，每项 2 float =（entry 起始 texel 偏移, 曲线数）；
 * - `bandEntries` 每个 texel 存 4 个相对本字形曲线基址的曲线 texel 偏移；
 * - 不再有 fallback 列表：p.y 所在水平 band / p.x 所在垂直 band 必然包含与该射线相交的曲线。
 */
class PackedGlyph(
    /** 曲线 texel 数据，每 texel 4 float，长度 = curveTexels * 4。 */
    val curves: FloatArray,
    val curveTexels: Int,
    /** 垂直 band 数（按 x 划分，用于垂直射线）。 */
    val bandCountX: Int,
    /** 水平 band 数（按 y 划分，用于水平射线）。 */
    val bandCountY: Int,
    val bandMeta: FloatArray,
    val bandEntries: FloatArray,
    val bandEntryTexelCount: Int,
    val localMinX: Float,
    val localMinY: Float,
    val localMaxX: Float,
    val localMaxY: Float
)

/**
 * R8 覆盖度位图（SLUG 兜底）：当 SLUG 打包失败或数据纹理容量耗尽时，用 CPU 栅格化的
 * 8-bit 覆盖度图集采样绘制。布局语义与 SLUG 相同：局部 [0,1] 经 [local] 映射到 em。
 * [coverage] 行序为自上而下，每字节 0..255。
 */
class RasterGlyph(
    val width: Int,
    val height: Int,
    val coverage: ByteArray,
    val local: GlyphLocalTransform
)

class GlyphData(
    val glyphKey: Int,
    /** 逻辑 advance，em 分数。 */
    val advance: Float,
    val local: GlyphLocalTransform,
    /** null 且 unsupportedReason 为 null 表示空白字形（如空格），无需绘制。 */
    val packed: PackedGlyph?,
    val unsupportedReason: String? = null,
    /** SLUG 不可用时的 R8 覆盖度回退位图（[packed] 为 null 时使用）。 */
    val raster: RasterGlyph? = null
) {
    val isBlank: Boolean get() = packed == null && unsupportedReason == null
    val isUnsupported: Boolean get() = unsupportedReason != null
}
