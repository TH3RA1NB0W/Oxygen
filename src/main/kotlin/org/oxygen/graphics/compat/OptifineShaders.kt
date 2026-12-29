package org.oxygen.graphics.compat

import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Reflection bridge to OptiFine's shader pipeline. Nothing here links against OptiFine classes at
 * compile time, so the mod works identically with or without OptiFine installed.
 *
 * `Config.isShaders()` in OptiFine 1.8.9 is simply `Shaders.shaderPackLoaded`, so reading that field
 * (or calling `Config.isShaders()` when the layout differs) is enough to know whether the gbuffers
 * pipeline owns the world pass.
 */
object OptifineShaders {

    private var resolved = false
    private var shadersClass: Class<*>? = null
    private var shaderPackLoadedField: Field? = null
    private var isShadowPassField: Field? = null
    private var configIsShadersMethod: Method? = null

    private fun resolve() {
        if (resolved) return
        resolved = true
        try {
            val cls = Class.forName("net.optifine.shaders.Shaders")
            shadersClass = cls
            val field = cls.getField("shaderPackLoaded")
            if (field.type == java.lang.Boolean.TYPE) {
                shaderPackLoadedField = field
            }
            try {
                val shadow = cls.getField("isShadowPass")
                if (shadow.type == java.lang.Boolean.TYPE) {
                    isShadowPassField = shadow
                }
            } catch (_: Throwable) {
            }
        } catch (_: Throwable) {
        }
        if (shaderPackLoadedField == null) {
            for (name in arrayOf("net.optifine.Config", "net.minecraft.src.Config")) {
                try {
                    val cls = Class.forName(name)
                    val method = cls.getMethod("isShaders")
                    if (method.returnType == java.lang.Boolean.TYPE) {
                        configIsShadersMethod = method
                        break
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** True when OptiFine is installed and a shader pack (gbuffers pipeline) is active. */
    @JvmStatic
    fun isActive(): Boolean {
        resolve()
        shaderPackLoadedField?.let { field ->
            return try {
                field.getBoolean(shadersClass)
            } catch (_: Throwable) {
                false
            }
        }
        configIsShadersMethod?.let { method ->
            return try {
                method.invoke(null) as? Boolean ?: false
            } catch (_: Throwable) {
                false
            }
        }
        return false
    }

    /** True while OptiFine renders its shadow map pass (FBO `sfb` bound, no color attachments). */
    @JvmStatic
    fun isShadowPass(): Boolean {
        resolve()
        val field = isShadowPassField ?: return false
        return try {
            field.getBoolean(shadersClass)
        } catch (_: Throwable) {
            false
        }
    }
}
