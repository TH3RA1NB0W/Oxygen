package org.oxygen.graphics.text.shaping

/**
 * 整形/渲染配置读取与 provider 单例。
 * Legacy 位图路径与 FontBackend / TextShaping 过渡开关已移除：始终使用 AWT 整形 + SLUG 单管线。
 */
object ShapingRuntime {

    val awt: AwtShapingProvider = AwtShapingProvider()

    /** 当前 provider；仅 AWT 可用，后续按 provider id 扩展。 */
    val provider: ShapingProvider
        get() = awt
}
