package com.ghzzz.bmw.m

import android.system.Os
import android.system.OsConstants
import java.io.File
import java.util.concurrent.TimeUnit

/** Only explicit, fixed read-only Android shell queries. Never changes radio, country or driver. */
internal object WifiRootRead {
    data class Band(val count: Int, val sta: Boolean)
    data class Result(val low: Band?, val high: Band?)

    internal fun parse(text: String, range: IntRange): Band? {
        val lines = text.trimEnd().lines().map { it.trim() }.filter { it.isNotEmpty() }
        val indices = lines.indices.filter { lines[it] == "Allowed ch in STA mode:" || lines[it] == "Allowed ch in all modes:" }
        if (indices.size != 1) return null
        val at = indices.single()
        if (at != 0) return null
        val tokens = lines.drop(at + 1).flatMap { it.split(Regex("\\s+")) }.filter { it.isNotEmpty() }
        if (tokens.size > 128 || tokens.any { it.toIntOrNull()?.let { frequency -> frequency !in range } != false }) return null
        return Band(tokens.distinct().size, lines[at] == "Allowed ch in STA mode:")
    }

    private fun trustedSu(): String? = listOf("/system/bin/su", "/system/xbin/su").firstOrNull { path ->
        try {
            val st = Os.stat(path)
            File(path).canExecute() && OsConstants.S_ISREG(st.st_mode) &&
                (st.st_uid == 0 || st.st_uid == 1000) && (st.st_mode and 0x12) == 0
        } catch (_: Exception) { false }
    }

    private fun query(su: String, band: WifiBand, timeout: Long): Band? {
        val command = when (band) {
            WifiBand.CONTROL_24 -> "/system/bin/cmd wifi get-allowed-channel -b 1"
            WifiBand.FIVE_WITH_DFS -> "/system/bin/cmd wifi get-allowed-channel -b 6"
        }
        val p = try { ProcessBuilder(su, "-c", command).redirectErrorStream(true).start() }
            catch (_: Exception) { return null }
        var bytes: ByteArray? = null
        val reader = Thread({
            try {
                p.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(512)
                    while (out.size() <= 4096) {
                        val n = input.read(buf)
                        if (n < 0) { bytes = out.toByteArray(); break }
                        out.write(buf, 0, n)
                    }
                }
            } catch (_: Exception) {}
        }, "bmw-wifi-read")
        reader.isDaemon = true
        return try {
            p.outputStream.close()
            reader.start()
            if (!p.waitFor(timeout, TimeUnit.SECONDS)) return null
            reader.join(500)
            if (p.exitValue() != 0 || reader.isAlive) null
            else bytes?.let { parse(it.toString(Charsets.UTF_8), band.frequencies) }
        } finally {
            try { p.destroy() } catch (_: Exception) {}
            try { p.inputStream.close() } catch (_: Exception) {}
        }
    }
    fun inspect(): Result {
        val su = trustedSu() ?: return Result(null,null)
        val low = query(su, WifiBand.CONTROL_24, 20)
        if (Thread.currentThread().isInterrupted) return Result(null,null)
        return Result(low, query(su, WifiBand.FIVE_WITH_DFS, 8))
    }
}
