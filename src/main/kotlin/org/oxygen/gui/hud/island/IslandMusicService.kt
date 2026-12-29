package org.oxygen.gui.hud.island

import com.google.gson.JsonParser
import org.oxygen.Oxygen
import org.oxygen.gui.hud.elements.IslandHudElement
import org.oxygen.utils.Assets
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Polls the OS "now playing" service so the Island "Music" card has data on Java 8 (Epsilon uses the
 * Java 22 FFM API, unavailable here; a bundled short-lived helper process is used instead):
 *  - Windows: PowerShell helper [smtc.ps1] queries SMTC through WinRT.
 *  - Linux: POSIX sh helper [mpris.sh] queries MPRIS over D-Bus (`playerctl`, falling back to `gdbus`).
 *  - Other systems: no polling thread is started; [current] stays null and the Music card is hidden.
 *
 * Failed queries simply leave [current] null. When a helper reports that the platform feature is
 * unavailable (exit code 2) or its host process cannot be started repeatedly, polling stops instead
 * of respawning the helper forever.
 */
object IslandMusicService {

    data class Track(val title: String, val artist: String, val album: String, val source: String) {
        val key: String get() = "$source\u0000$title\u0000$artist"
        val sourceName: String
            get() = source.substringAfterLast('!').replace(Regex("\\.exe$", RegexOption.IGNORE_CASE), "")
    }

    /** Raw album-art bytes from the helper, tagged with the track key it belongs to. */
    class Artwork(val key: String, val bytes: ByteArray)

    @Volatile
    var current: Track? = null
        private set

    @Volatile
    var artwork: Artwork? = null
        private set

    private enum class Platform { WINDOWS, LINUX, OTHER }

    private var started = false
    private var consecutiveSpawnFailures = 0

    private class UnsupportedMediaQueryException(message: String) : Exception(message)

    private val platform: Platform by lazy {
        val os = System.getProperty("os.name", "").lowercase(Locale.ROOT)
        when {
            os.startsWith("windows") -> Platform.WINDOWS
            os.contains("linux") -> Platform.LINUX
            else -> Platform.OTHER
        }
    }

    @Synchronized
    fun ensureStarted() {
        if (started || platform == Platform.OTHER) return
        started = true
        Thread({ pollLoop() }, "Oxygen-IslandMusic").apply {
            isDaemon = true
            start()
        }
    }

    private fun pollLoop() {
        var failures = 0
        while (!Thread.currentThread().isInterrupted) {
            try {
                if (!IslandHudElement.isMusicPollingNeeded()) {
                    current = null
                    artwork = null
                    Thread.sleep(500L)
                    continue
                }
                val track = queryOnce()
                current = track
                if (track == null) artwork = null
                failures = 0
                consecutiveSpawnFailures = 0
                Thread.sleep(if (track != null) 1800L else 3200L)
            } catch (_: InterruptedException) {
                return
            } catch (e: UnsupportedMediaQueryException) {
                current = null
                artwork = null
                Oxygen.logger.info("[IslandMusic] 当前系统不支持媒体信息查询（${e.message}），已停用音乐轮询")
                return
            } catch (_: Throwable) {
                current = null
                artwork = null
                failures++
                try {
                    Thread.sleep(if (failures <= 2) 4000L else 10000L)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun queryOnce(): Track? {
        val artFile = File(System.getProperty("java.io.tmpdir") ?: ".", "oxygen_island_art.bin")
        val command: List<String> = when (platform) {
            Platform.WINDOWS -> {
                val script = extractScript("smtc.ps1", "oxygen_island_smtc.ps1") ?: return null
                listOf(
                    "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                    "-ExecutionPolicy", "Bypass", "-File", script.absolutePath,
                    "-ArtOut", artFile.absolutePath
                )
            }
            Platform.LINUX -> {
                val script = extractScript("mpris.sh", "oxygen_island_mpris.sh") ?: return null
                listOf("/bin/sh", script.absolutePath, "-ArtOut", artFile.absolutePath)
            }
            Platform.OTHER -> return null
        }
        val unsupportedReason = when (platform) {
            Platform.WINDOWS -> "需要 Windows 10 1809+ 且 PowerShell 可用"
            Platform.LINUX -> "需要 playerctl 或 gdbus（D-Bus/GLib）"
            Platform.OTHER -> "当前平台不受支持"
        }
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (e: java.io.IOException) {
            consecutiveSpawnFailures++
            if (consecutiveSpawnFailures >= 3) {
                throw UnsupportedMediaQueryException("无法启动 ${command[0]}：${e.message}")
            }
            throw e
        }
        try {
            process.outputStream.close()
            if (!process.waitFor(3500L, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                return null
            }
            val exitCode = process.exitValue()
            if (exitCode == 2) throw UnsupportedMediaQueryException(unsupportedReason)
            if (exitCode != 0) return null
            val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
            if (output.isEmpty()) return null
            val line = output.lineSequence().lastOrNull { it.isNotBlank() } ?: return null
            val json = String(Base64.getDecoder().decode(line.trim()), Charsets.UTF_8)
            val obj = JsonParser().parse(json).asJsonObject
            val source = obj.get("source")?.asString.orEmpty().trim()
            val title = obj.get("title")?.asString.orEmpty().trim()
            if (title.isEmpty()) return null
            val artist = obj.get("artist")?.asString.orEmpty().trim()
            val album = obj.get("album")?.asString.orEmpty().trim()
            val track = Track(title, artist, album, source)
            if (artwork?.key != track.key) {
                val bytes = readArtwork(obj.get("art")?.asString.orEmpty().trim())
                artwork = if (bytes != null) Artwork(track.key, bytes) else null
            }
            return track
        } finally {
            runCatching { process.destroy() }
        }
    }

    private fun readArtwork(path: String): ByteArray? {
        if (path.isEmpty()) return null
        return try {
            val file = File(path)
            if (!file.isFile || file.length() <= 0L || file.length() > MAX_ARTWORK_BYTES) return null
            file.readBytes().takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractScript(assetName: String, tmpName: String): File? {
        val tmp = File(System.getProperty("java.io.tmpdir") ?: ".", tmpName)
        return try {
            val stream = Assets.stream("island/$assetName")
                ?: return if (tmp.isFile && tmp.length() > 0L) tmp else null
            // Always refresh the extracted helper so updated queries (e.g. thumbnail support)
            // replace stale copies left by earlier builds.
            stream.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            tmp
        } catch (_: Throwable) {
            if (tmp.isFile && tmp.length() > 0L) tmp else null
        }
    }

    private const val MAX_ARTWORK_BYTES = 4L * 1024L * 1024L
}
