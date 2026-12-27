package org.oxygen.managers

import org.oxygen.Oxygen
import org.oxygen.file.FileConfig
import org.oxygen.file.files.ClientConfig
import org.oxygen.file.files.HudConfig
import org.oxygen.file.files.ModuleConfig
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Owns runtime [FileConfig] registration and direct read/write against the active profile
 * directory ([ConfigManager.activeConfigStorageDir]). All operations are synchronized on this
 * instance so module toggles, GUI closes and JVM shutdown hooks can never interleave file writes.
 */
class FileManager {

    @PublishedApi
    internal val configs = LinkedHashMap<String, FileConfig>()

    val files: List<FileConfig> get() = synchronized(this) { configs.values.toList() }

    init {
        ensureRoot()
        register(ModuleConfig())
        register(ClientConfig())
        register(HudConfig())
    }

    fun <T : FileConfig> register(config: T): T = synchronized(this) {
        configs[config.name] = config
        config
    }

    fun get(name: String): FileConfig? = synchronized(this) { configs[name] }

    inline fun <reified T : FileConfig> get(): T? = configs.values.firstOrNull { it is T } as? T

    /** Resets + applies every config from the active profile directory. Never writes back on load. */
    @Synchronized
    fun loadAll() {
        for (config in configs.values.toList()) {
            loadFromDir(config, ConfigManager.activeConfigStorageDir)
        }
    }

    @Synchronized
    fun load(config: FileConfig) {
        loadFromDir(config, ConfigManager.activeConfigStorageDir)
    }

    private fun loadFromDir(config: FileConfig, dir: File) {
        try {
            config.applyFromDir(dir)
        } catch (t: Throwable) {
            Oxygen.logger.warn("[FileManager] 加载 ${config.fileName} 失败: ${t.message}")
        }
    }

    /** Saves all configs straight into the active profile directory. Returns true if every write succeeded. */
    @Synchronized
    fun saveAll(): Boolean = saveAllTo(ConfigManager.activeConfigStorageDir)

    /** Writes all configs into a specific profile directory without touching any other directory. */
    @Synchronized
    fun saveAllTo(dir: File): Boolean {
        var ok = true
        for (config in configs.values.toList()) {
            if (!saveToDir(config, dir)) ok = false
        }
        return ok
    }

    @Synchronized
    fun save(config: FileConfig): Boolean = saveToDir(config, ConfigManager.activeConfigStorageDir)

    private fun saveToDir(config: FileConfig, dir: File): Boolean {
        return try {
            dir.mkdirs()
            config.saveToFile(File(dir, config.fileName))
        } catch (t: Throwable) {
            Oxygen.logger.warn("[FileManager] 保存 ${config.fileName} 失败: ${t.message}")
            false
        }
    }

    inline fun <reified T : FileConfig> save() {
        get<T>()?.let { save(it) }
    }

    companion object {
        @JvmStatic
        val path: File = File(System.getProperty("user.dir"), "${Oxygen.NAME}-1.8.9")

        private val writeLock = Any()

        @JvmStatic
        fun ensureRoot(): File {
            if (!path.exists()) {
                path.mkdirs()
            }
            return path
        }

        @JvmStatic
        fun file(name: String): File {
            ensureRoot()
            return File(path, name)
        }

        @JvmStatic
        fun dir(name: String): File {
            val dir = File(ensureRoot(), name)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            return dir
        }

        @JvmStatic
        fun langDir(): File = dir("lang")

        @JvmStatic
        fun fontDir(): File = dir("Font")

        @JvmStatic
        fun headCacheDir(): File = dir("cache/heads")

        @JvmStatic
        fun readText(file: File): String? {
            if (!file.isFile) return null
            return try {
                file.readText(StandardCharsets.UTF_8)
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Writes via a sibling temp file followed by replace-move (never deletes the target before
         * the new content is on disk). Returns whether the target file was successfully updated.
         */
        @JvmStatic
        fun writeText(file: File, text: String): Boolean = synchronized(writeLock) {
            val parent = file.parentFile ?: return@synchronized false
            try {
                if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
                    return@synchronized false
                }
                val temp = File(parent, file.name + ".tmp")
                temp.writeText(text, StandardCharsets.UTF_8)
                try {
                    Files.move(
                        temp.toPath(), file.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (_: Exception) {
                    Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                true
            } catch (e: Exception) {
                Oxygen.logger.warn("[FileManager] 写入 ${file.name} 失败: ${e.message}")
                runCatching { File(parent, file.name + ".tmp").delete() }
                false
            }
        }
    }
}
