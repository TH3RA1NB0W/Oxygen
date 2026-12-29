package org.oxygen.managers

import com.google.gson.JsonParser
import org.oxygen.Oxygen
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Profile management aligned with Epsilon-Edit's active-directory model: there is NO root working
 * copy of `Module.json` / `clientsetting.json` / `HUD.json`. Runtime reads and writes always target
 * `configs/<activeProfile>/` directly; switching profiles saves current memory into the old active
 * directory first, switches `active.txt`, then resets-and-applies from the new active directory.
 *
 * `Accounts.json` remains global at `Oxygen-1.8.9/Accounts.json`.
 */
object ConfigManager {

    const val DEFAULT_PROFILE = "Default"

    val CONFIG_FILES = listOf("Module.json", "clientsetting.json", "HUD.json")
    private const val ACTIVE_FILE = "active.txt"
    private const val MAX_NAME_LEN = 24

    private val WINDOWS_RESERVED_NAMES = buildSet {
        addAll(setOf("CON", "PRN", "AUX", "NUL"))
        (1..9).mapTo(this) { "COM$it" }
        (1..9).mapTo(this) { "LPT$it" }
    }

    data class ProfileStats(val moduleCount: Int, val fileCount: Int, val updatedAt: Long)

    private val profilesDir: File
        get() = FileManager.dir("configs")

    private val activeFile: File
        get() = File(profilesDir, ACTIVE_FILE)

    @Volatile
    var activeProfile: String = DEFAULT_PROFILE
        private set

    val activeConfigStorageDir: File
        @Synchronized get() = File(profilesDir, activeProfile)

    @Synchronized
    fun init() {
        profilesDir.mkdirs()
        val saved = FileManager.readText(activeFile)?.trim().orEmpty()
        val resolved = if (isValidName(saved)) {
            (resolveExistingDir(saved)?.name ?: saved.trim())
        } else {
            DEFAULT_PROFILE
        }
        activeProfile = resolved
        ensureProfileDir(DEFAULT_PROFILE)
        val activeDir = activeConfigStorageDir
        if (!activeDir.exists() && !activeDir.mkdirs()) {
            Oxygen.logger.warn("[ConfigManager] 无法创建活跃配置目录 ${activeDir.name}")
        }
        migrateLegacyRootFiles(activeDir)
        FileManager.writeText(activeFile, activeProfile)
    }

    /**
     * One-time migration of legacy root working files (old dual-copy model) into the active profile
     * directory. Originals are backed up under `Oxygen-1.8.9/legacy-config-backup/` and removed from
     * root only after verified writes so root never acts as a second source of truth again.
     */
    private fun migrateLegacyRootFiles(activeDir: File) {
        val root = FileManager.ensureRoot()
        val legacyFiles = CONFIG_FILES.map { File(root, it) }.filter { it.isFile }
        if (legacyFiles.isEmpty()) return
        val backupDir = File(root, "legacy-config-backup")
        for (legacy in legacyFiles) {
            val text = FileManager.readText(legacy) ?: continue
            val target = File(activeDir, legacy.name)
            if (FileManager.writeText(target, text) && FileManager.writeText(File(backupDir, legacy.name), text)) {
                if (!legacy.delete()) {
                    Oxygen.logger.warn("[ConfigManager] 已迁移根配置文件但未能移除 ${legacy.name}")
                }
            } else {
                Oxygen.logger.warn("[ConfigManager] 迁移根配置文件 ${legacy.name} 失败，保留原文件")
            }
        }
    }

    private fun ensureProfileDir(name: String) {
        val dir = File(profilesDir, name)
        if (!dir.exists()) dir.mkdirs()
    }

    @Synchronized
    fun profiles(): List<String> {
        profilesDir.mkdirs()
        ensureProfileDir(DEFAULT_PROFILE)
        return listProfileDirs()
    }

    private fun listProfileDirs(): List<String> {
        val dirs = profilesDir.listFiles { f -> f.isDirectory }?.map { it.name }.orEmpty()
        val sorted = dirs.filter { !it.equals(DEFAULT_PROFILE, ignoreCase = true) }.sortedBy { it.lowercase() }
        return listOf(DEFAULT_PROFILE) + sorted
    }

    private fun resolveExistingDir(name: String): File? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val direct = File(profilesDir, trimmed)
        if (direct.isDirectory) {
            return runCatching {
                if (direct.canonicalFile.parentFile == profilesDir.canonicalFile) direct.canonicalFile else null
            }.getOrNull()
        }
        val dirs = profilesDir.listFiles { f -> f.isDirectory } ?: return null
        val found = dirs.firstOrNull { it.name.equals(trimmed, ignoreCase = true) } ?: return null
        return runCatching {
            if (found.canonicalFile.parentFile == profilesDir.canonicalFile) found else null
        }.getOrNull()
    }

    fun isValidName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_NAME_LEN) return false
        if (trimmed.startsWith(".") || trimmed.endsWith(".") || trimmed.endsWith(" ")) return false
        if (trimmed.equals(ACTIVE_FILE, ignoreCase = true)) return false
        val basePart = trimmed.substringBefore('.').uppercase()
        if (basePart in WINDOWS_RESERVED_NAMES) return false
        if (trimmed.any { it in "\\/:*?\"<>|" || Character.isISOControl(it) }) return false
        return try {
            val canonical = File(profilesDir, trimmed).canonicalFile
            canonical.parentFile == profilesDir.canonicalFile && canonical.name != ACTIVE_FILE
        } catch (_: Exception) {
            false
        }
    }

    /** Creates a new profile directory containing a snapshot of the current in-memory settings. */
    @Synchronized
    fun createProfile(name: String): Boolean {
        val trimmed = name.trim()
        if (!isValidName(trimmed)) return false
        val dir = File(profilesDir, trimmed)
        if (dir.exists() || profiles().any { it.equals(trimmed, ignoreCase = true) }) return false
        return try {
            if (!dir.mkdirs() && !dir.isDirectory) return false
            val ok = Oxygen.filemanager.saveAllTo(dir)
            if (!ok) runCatching { dir.deleteRecursively() }
            ok
        } catch (e: Exception) {
            Oxygen.logger.warn("[ConfigManager] 创建配置 $trimmed 失败: ${e.message}")
            runCatching { dir.deleteRecursively() }
            false
        }
    }

    /** Saves current in-memory settings into the given existing profile directory (never touches other profiles). */
    @Synchronized
    fun saveProfile(name: String): Boolean {
        val dir = resolveExistingDir(name) ?: return false
        return try {
            Oxygen.filemanager.saveAllTo(dir)
        } catch (e: Exception) {
            Oxygen.logger.warn("[ConfigManager] 保存配置 $name 失败: ${e.message}")
            false
        }
    }

    /** Saves current memory into the active profile directory. */
    @Synchronized
    fun saveNow(): Boolean = saveProfile(activeProfile)

    /**
     * Epsilon-style `switchConfig`: when switching to another profile, first persist current memory
     * into the OLD active directory (so no unsaved edit is lost), then switch `active.txt` and load
     * the new directory. Loading the SAME name reloads the active directory from disk.
     */
    @Synchronized
    fun loadProfile(name: String): Boolean {
        if (!isValidName(name)) return false
        val targetDir = resolveExistingDir(name) ?: return false
        val targetName = targetDir.name
        val currentDir = activeConfigStorageDir
        return try {
            if (!sameFile(currentDir, targetDir)) {
                if (!Oxygen.filemanager.saveAllTo(currentDir)) {
                    Oxygen.logger.warn("[ConfigManager] 保存当前活跃配置失败，取消切换到 $targetName")
                    return false
                }
                val oldName = activeProfile
                activeProfile = targetName
                if (!FileManager.writeText(activeFile, activeProfile)) {
                    activeProfile = oldName
                    Oxygen.logger.warn("[ConfigManager] 写入 active.txt 失败，回滚活跃配置名")
                    return false
                }
            } else if (activeProfile != targetName) {
                activeProfile = targetName
                FileManager.writeText(activeFile, activeProfile)
            }
            Oxygen.filemanager.loadAll()
            true
        } catch (e: Exception) {
            Oxygen.logger.warn("[ConfigManager] 加载配置 $targetName 失败: ${e.message}")
            false
        }
    }

    /** Reloads the active profile from its directory on disk (discards unsaved in-memory edits). */
    @Synchronized
    fun reloadActiveProfile(): Boolean {
        return try {
            Oxygen.filemanager.loadAll()
            true
        } catch (e: Exception) {
            Oxygen.logger.warn("[ConfigManager] 重载活跃配置失败: ${e.message}")
            false
        }
    }

    @Synchronized
    fun duplicateProfile(source: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (!isValidName(trimmed)) return false
        val src = resolveExistingDir(source) ?: return false
        val dst = File(profilesDir, trimmed)
        if (dst.exists() || profiles().any { it.equals(trimmed, ignoreCase = true) }) return false
        return try {
            if (!dst.mkdirs() && !dst.isDirectory) return false
            val ok = if (sameFile(src, activeConfigStorageDir)) {
                // Duplicating the active profile must include current unsaved in-memory changes.
                Oxygen.filemanager.saveAllTo(dst)
            } else {
                copyProfileFiles(src, dst)
            }
            if (!ok) runCatching { dst.deleteRecursively() }
            ok
        } catch (e: Exception) {
            Oxygen.logger.warn("[ConfigManager] 复制配置 $source 失败: ${e.message}")
            runCatching { dst.deleteRecursively() }
            false
        }
    }

    private fun copyProfileFiles(src: File, dst: File): Boolean {
        var ok = true
        val files = src.listFiles { f -> f.isFile } ?: emptyArray()
        for (f in files) {
            try {
                Files.copy(f.toPath(), File(dst, f.name).toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Exception) {
                Oxygen.logger.warn("[ConfigManager] 复制 ${f.name} 失败: ${e.message}")
                ok = false
            }
        }
        return ok
    }

    @Synchronized
    fun deleteProfile(name: String): Boolean {
        if (!isValidName(name)) return false
        if (name.equals(DEFAULT_PROFILE, ignoreCase = true) || name.equals(activeProfile, ignoreCase = true)) {
            return false
        }
        val dir = resolveExistingDir(name) ?: return false
        return try {
            if (dir.canonicalFile.parentFile != profilesDir.canonicalFile) return false
            dir.deleteRecursively()
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun uniqueDuplicateName(source: String): String {
        val cleanSource = source.trim().let { if (isValidName(it)) it else DEFAULT_PROFILE }
        val maxBaseLen = (MAX_NAME_LEN - " Copy 99".length).coerceAtLeast(1)
        val base = cleanSource.take(maxBaseLen).trimEnd('.', ' ').ifEmpty { DEFAULT_PROFILE }
        var candidate = "$base Copy".take(MAX_NAME_LEN)
        var index = 2
        while (File(profilesDir, candidate).exists() || profiles().any { it.equals(candidate, ignoreCase = true) }) {
            candidate = ("$base Copy $index").take(MAX_NAME_LEN)
            index++
        }
        return candidate
    }

    private fun sameFile(a: File, b: File): Boolean {
        return runCatching { a.canonicalFile == b.canonicalFile }.getOrDefault(a.absoluteFile == b.absoluteFile)
    }

    fun profileStats(name: String): ProfileStats =
        ProfileStats(profileModuleCount(name), profileFileCount(name), profileUpdatedAt(name))

    @Synchronized
    fun profileModuleCount(name: String): Int {
        val dir = resolveExistingDir(name) ?: return 0
        val text = FileManager.readText(File(dir, "Module.json")) ?: return 0
        return try {
            val parsed = JsonParser().parse(text)
            if (!parsed.isJsonObject) return 0
            var count = 0
            for ((_, value) in parsed.asJsonObject.entrySet()) {
                val enabled = runCatching {
                    value.isJsonObject && value.asJsonObject.get("Toggled")?.asBoolean == true
                }.getOrDefault(false)
                if (enabled) count++
            }
            count
        } catch (_: Exception) {
            0
        }
    }

    @Synchronized
    fun profileFileCount(name: String): Int {
        val dir = resolveExistingDir(name) ?: return 0
        return CONFIG_FILES.count { File(dir, it).isFile }
    }

    @Synchronized
    fun profileUpdatedAt(name: String): Long {
        val dir = resolveExistingDir(name) ?: return 0L
        val times = CONFIG_FILES.mapNotNull { file ->
            File(dir, file).takeIf { it.isFile }?.lastModified()
        }
        return if (times.isEmpty()) dir.lastModified() else times.maxOrNull() ?: 0L
    }

    fun openProfilesFolder() {
        try {
            val dir = profilesDir
            dir.mkdirs()
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open(dir)
            }
        } catch (_: Exception) {
        }
    }
}
