package org.oxygen.file

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import org.oxygen.Oxygen
import org.oxygen.managers.ConfigManager
import org.oxygen.managers.FileManager
import java.io.File

/**
 * A JSON config file stored inside a profile directory (`configs/<profile>/<fileName>`).
 * `file` always resolves against the current active profile directory at call time.
 */
abstract class FileConfig(val name: String) {

    val fileName: String = "$name.json"

    val file: File get() = File(ConfigManager.activeConfigStorageDir, fileName)

    /** Applies this file into live state. Implementations must tolerate missing/corrupt files without throwing. */
    abstract fun applyFromFile(file: File): Boolean

    abstract fun saveToFile(file: File): Boolean

    /** Applies from a profile directory; subclasses may provide a legacy fallback when their file is absent. */
    open fun applyFromDir(dir: File): Boolean {
        val target = File(dir, fileName)
        return if (target.isFile) applyFromFile(target) else false
    }

    open fun openFile() {
        applyFromDir(ConfigManager.activeConfigStorageDir)
    }

    open fun saveFile() {
        saveToFile(file)
    }

    fun readJsonFile(target: File = file): JsonElement? {
        if (!target.isFile) return null
        return try {
            target.bufferedReader(Charsets.UTF_8).use { JsonParser().parse(it) }
        } catch (e: Exception) {
            Oxygen.logger.warn("[FileConfig] 读取 ${target.name} 失败: ${e.message}")
            null
        }
    }

    fun writeTo(target: File, value: Any): Boolean = writeTextTo(target, GSON.toJson(value))

    fun writeTextTo(target: File, data: String): Boolean = FileManager.writeText(target, data)

    fun hasConfig(): Boolean = file.isFile

    private companion object {
        val GSON = GsonBuilder().serializeNulls().setPrettyPrinting().create()
    }
}
