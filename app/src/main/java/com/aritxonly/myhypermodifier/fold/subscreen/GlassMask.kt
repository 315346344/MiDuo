package com.aritxonly.myhypermodifier.fold.subscreen

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Write glass mask via `su` and restart Mi Home (ported from 18duo pt).
 *
 * Paths: `/data/local/tmp/hg6325.mask`, `/sdcard/.hg6325.mask` (chmod 0644).
 */
object GlassMask {
    private const val TAG = "MiDuo-GlassMask"
    private val MASK_PATHS = arrayOf(
        "/data/local/tmp/hg6325.mask",
        "/sdcard/.hg6325.mask",
    )

    @Volatile private var appContext: Context? = null
    @Volatile private var lastSuOutput: String = ""

    fun attach(context: Context?) {
        if (appContext != null || context == null) return
        appContext = context.applicationContext
    }

    fun maskPaths(): Array<String> = MASK_PATHS.copyOf()

    fun log(message: String) {
        Log.i(TAG, message)
        val ctx = appContext ?: return
        try {
            FileOutputStream(File(ctx.filesDir, "hg.log"), true).use { out ->
                val line = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) +
                    " $message\n"
                out.write(line.toByteArray(Charsets.UTF_8))
            }
        } catch (_: Throwable) {
        }
    }

    fun writeMask(mask: Int): Boolean {
        log("write -> $mask")
        var ok = false
        for (path in MASK_PATHS) {
            if (writeAndVerify(mask, path)) ok = true
        }
        return ok
    }

    fun applyAndRestartHome(context: Context): Boolean {
        attach(context)
        val mask = Prefs.computeMask(context)
        val written = writeMask(mask)
        val killed = killMiHome()
        log("apply mask=$mask written=$written killedHome=$killed")
        return written
    }

    fun readMask(): Int {
        for (path in MASK_PATHS) {
            if (su("cat $path")) {
                parseLastOutput()?.let { return it }
            }
        }
        return -1
    }

    fun killMiHome(): Boolean =
        su("for p in \$(pidof com.miui.home); do kill -9 \$p; done; true")

    fun forceStopCamera(): Boolean = su("am force-stop com.android.camera")

    fun su(command: String): Boolean {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = readUtf8(process)
            val result = waitResult(process)
            lastSuOutput = output
            log("su done=${result.finished} code=${result.exitCode} out=$output cmd=$command")
            result.success
        } catch (th: Throwable) {
            lastSuOutput = th.toString()
            log("su threw: $th cmd=$command")
            process?.destroy()
            false
        } finally {
            // already destroyed on failure path; ignore
        }
    }

    private fun writeAndVerify(mask: Int, path: String): Boolean {
        val cmd = "echo $mask > $path && chmod 0644 $path"
        if (!su(cmd)) return false
        if (!su("cat $path") || lastSuOutput.trim() != mask.toString()) return false
        log("verified $path = $mask")
        return true
    }

    private fun parseLastOutput(): Int? =
        try {
            lastSuOutput.trim().toInt()
        } catch (_: Throwable) {
            null
        }

    private fun readUtf8(process: Process): String {
        BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
            val sb = StringBuilder()
            while (true) {
                val line = reader.readLine() ?: break
                sb.append(line).append('\n')
            }
            return sb.toString().trim()
        }
    }

    private data class SuResult(val finished: Boolean, val exitCode: Int) {
        val success: Boolean get() = finished && exitCode == 0
    }

    private fun waitResult(process: Process): SuResult {
        val finished = process.waitFor(2500L, TimeUnit.MILLISECONDS)
        return SuResult(finished, if (finished) process.exitValue() else -1)
    }
}
