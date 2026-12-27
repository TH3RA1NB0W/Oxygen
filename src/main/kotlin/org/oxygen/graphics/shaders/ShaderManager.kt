package org.oxygen.graphics.shaders

/**
 * Central cache and lifecycle owner for every GLSL program shipped under `/assets/oxygen/shaders`.
 * Effect modules only describe their shader ([Definition]) and ask for a [GlShader]; compilation,
 * failure suppression and release stay in this graphics-layer registry (mirrors Epsilon's
 * `graphics/shaders` + `ShaderManager` split).
 */
object ShaderManager {

    data class Definition(
        val key: String,
        val vertexPath: String,
        val fragmentPath: String,
        val attributes: Map<Int, String> = emptyMap(),
        val label: String = key
    )

    private val shaders = HashMap<String, GlShader>()
    private val failed = HashSet<String>()

    fun acquire(definition: Definition): GlShader? {
        shaders[definition.key]?.let { return it }
        if (!failed.add(definition.key)) return null
        val shader = ShaderLoader.load(
            definition.vertexPath,
            definition.fragmentPath,
            definition.attributes,
            definition.label
        )
        if (shader == null) return null
        failed.remove(definition.key)
        shaders[definition.key] = shader
        return shader
    }

    fun isLoaded(key: String): Boolean = shaders.containsKey(key)

    fun release(key: String) {
        shaders.remove(key)?.let { runCatching { it.delete() } }
        failed.remove(key)
    }

    fun releaseAll() {
        for (key in shaders.keys.toList()) {
            release(key)
        }
        failed.clear()
    }

    /** Drops every cached program so the next acquire recompiles from classpath sources. */
    fun reload() = releaseAll()
}
