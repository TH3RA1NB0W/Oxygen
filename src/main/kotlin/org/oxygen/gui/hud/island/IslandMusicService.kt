package org.oxygen.gui.hud.island

import com.google.gson.JsonParser
import org.oxygen.gui.hud.elements.IslandHudElement
import org.oxygen.utils.Assets
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Polls the Windows System Media Transport Controls (SMTC) for the currently playing media so the
 * Island "Music" card has data on Java 8 (Epsilon uses the Java 22 FFM API, unavailable here; a
 * bundled PowerShell helper queries WinRT in a short-lived process instead). Non-Windows systems
 * and failed queries simply leave [current] null and the Music card hidden.
 */
object IslandMusicService {

    data class Track(val title: String, val artist: String, val album: String, val source: String) {
        val key: String get() = "$source\u0000$title\u0000$artist"
        val sourceName: String
            get() = source.substringAfterLast('!').replace(Regex("\\.exe$", RegexOption.IGNORE_CASE), "")
    }

    /** Raw album-art bytes from the SMTC thumbnail, tagged with the track key it belongs to. */
    class Artwork(val key: String, val bytes: ByteArray)

    @Volatile
    var current: Track? = null
        private set

    @Volatile
    var artwork: Artwork? = null
        private set

    private var started = false

    private val isWindows: Boolean by lazy {
        System.getProperty("os.name", "").lowercase(Locale.ROOT).contains("win")
    }

    @Synchronized
    fun ensureStarted() {
        if (started || !isWindows) return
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
                Thread.sleep(if (track != null) 1800L else 3200L)
            } catch (_: InterruptedException) {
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
        val script = extractScript() ?: return null
        val artFile = File(System.getProperty("java.io.tmpdir") ?: ".", "oxygen_island_art.bin")
        val process = ProcessBuilder(
            "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
            "-ExecutionPolicy", "Bypass", "-File", script.absolutePath,
            "-ArtOut", artFile.absolutePath
        ).redirectErrorStream(true).start()
        try {
            process.outputStream.close()
            if (!process.waitFor(3500L, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                return null
            }
            if (process.exitValue() != 0) return null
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

    private fun extractScript(): File? {
        val tmp = File(System.getProperty("java.io.tmpdir") ?: ".", "oxygen_island_smtc.ps1")
        return try {
            val stream = Assets.stream("island/smtc.ps1")
                ?: return if (tmp.isFile && tmp.length() > 0L) tmp else null
            // Always refresh the extracted helper so updated SMTC queries (e.g. thumbnail support)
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
