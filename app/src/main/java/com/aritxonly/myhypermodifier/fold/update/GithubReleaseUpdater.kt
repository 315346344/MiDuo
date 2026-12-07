package com.aritxonly.myhypermodifier.fold.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.aritxonly.myhypermodifier.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Checks GitHub Releases for [BuildConfig.GITHUB_OWNER]/[BuildConfig.GITHUB_REPO],
 * silently downloads a newer APK, then hands off to [UpdateInstaller].
 */
object GithubReleaseUpdater {
    private const val TAG = "MiDuoUpdate"
    private const val PREFS = "miduo_update"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val COOLDOWN_MS = 6L * 60L * 60L * 1000L

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)

    sealed class Status {
        data object Idle : Status()
        data object Checking : Status()
        data object UpToDate : Status()
        data class Downloading(val progress: Int) : Status()
        data class ReadyToInstall(val file: File, val tag: String) : Status()
        data class Message(val text: String) : Status()
        data class Error(val text: String) : Status()
    }

    fun repoSlug(): String = "${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}"

    fun checkAsync(
        context: Context,
        force: Boolean,
        onStatus: (Status) -> Unit,
    ) {
        val app = context.applicationContext
        if (!running.compareAndSet(false, true)) {
            post(onStatus, Status.Message("正在检查或下载中…"))
            return
        }
        executor.execute {
            try {
                if (!force && !cooldownElapsed(app)) {
                    post(onStatus, Status.Idle)
                    return@execute
                }
                post(onStatus, Status.Checking)
                val localCode = localVersionCode(app)
                val localName = localVersionName(app)
                val release = fetchLatestRelease()
                    ?: run {
                        markChecked(app)
                        post(onStatus, Status.Error("无法读取 GitHub Releases（仓库未发布或网络异常）"))
                        return@execute
                    }
                val asset = pickApkAsset(release)
                    ?: run {
                        markChecked(app)
                        post(onStatus, Status.Error("最新 Release 没有 APK 附件"))
                        return@execute
                    }
                val remoteCode = parseVersionCode(asset.name, release.tagName)
                val newer = when {
                    remoteCode != null -> remoteCode > localCode
                    else -> isTagNewer(release.tagName, localName)
                }
                if (!newer) {
                    markChecked(app)
                    post(onStatus, Status.UpToDate)
                    return@execute
                }
                post(onStatus, Status.Downloading(0))
                val dest = File(app.filesDir, "updates").apply { mkdirs() }
                val out = File(dest, asset.name.ifBlank { "update.apk" })
                download(asset.url, out) { pct ->
                    post(onStatus, Status.Downloading(pct))
                }
                markChecked(app)
                if (!UpdateInstaller.canInstallPackages(app)) {
                    post(
                        onStatus,
                        Status.Error("请先允许「安装未知应用」，下载已完成：${out.name}"),
                    )
                    UpdateInstaller.openUnknownSourcesSettings(app)
                    // Keep file; user can tap 检查更新 again after granting.
                    post(onStatus, Status.ReadyToInstall(out, release.tagName))
                    return@execute
                }
                post(onStatus, Status.ReadyToInstall(out, release.tagName))
                main.post { UpdateInstaller.installApk(app, out) }
            } catch (t: Throwable) {
                Log.w(TAG, "update check failed", t)
                post(onStatus, Status.Error(t.message?.take(120) ?: "更新检查失败"))
            } finally {
                running.set(false)
            }
        }
    }

    private fun post(cb: (Status) -> Unit, s: Status) {
        main.post { cb(s) }
    }

    private fun cooldownElapsed(context: Context): Boolean {
        val last = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_CHECK, 0L)
        return System.currentTimeMillis() - last >= COOLDOWN_MS
    }

    private fun markChecked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            .apply()
    }

    private fun localVersionCode(context: Context): Long {
        return runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrDefault(0L)
    }

    private fun localVersionName(context: Context): String {
        return runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    private data class Release(val tagName: String, val assets: List<Asset>)
    private data class Asset(val name: String, val url: String, val size: Long)

    private fun fetchLatestRelease(): Release? {
        val owner = BuildConfig.GITHUB_OWNER
        val repo = BuildConfig.GITHUB_REPO
        val url = URL("https://api.github.com/repos/$owner/$repo/releases/latest")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "MiDuo/${BuildConfig.VERSION_NAME}")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        return try {
            val code = conn.responseCode
            if (code != 200) {
                Log.w(TAG, "releases/latest HTTP $code")
                return null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "")
            val assetsJson = json.optJSONArray("assets") ?: return Release(tag, emptyList())
            val assets = buildList {
                for (i in 0 until assetsJson.length()) {
                    val a = assetsJson.getJSONObject(i)
                    val name = a.optString("name", "")
                    val dl = a.optString("browser_download_url", "")
                    val size = a.optLong("size", 0L)
                    if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
                        add(Asset(name, dl, size))
                    }
                }
            }
            Release(tag, assets)
        } finally {
            conn.disconnect()
        }
    }

    private fun pickApkAsset(release: Release): Asset? {
        if (release.assets.isEmpty()) return null
        val preferred = release.assets.firstOrNull { a ->
            val n = a.name.lowercase()
            n.contains("miduo") || n.contains("mi-duo") || n.contains("fold18")
        }
        return preferred ?: release.assets.maxByOrNull { it.size }
    }

    /** Prefer `MiDuo-12.apk` / `miduo-12-xxx.apk`; else null. */
    fun parseVersionCode(assetName: String, tagName: String): Long? {
        val fromName = Regex("""(?i)(?:miduo|mi-?duo)[-_]?(\d+)""")
            .find(assetName)
            ?.groupValues
            ?.getOrNull(1)
            ?.toLongOrNull()
        if (fromName != null) return fromName
        val digits = Regex("""(\d+)""").findAll(assetName).mapNotNull { it.value.toLongOrNull() }.toList()
        if (digits.size == 1 && digits[0] in 1..999_999) return digits[0]
        // tag like v0.1.1-miduo → no reliable code; return null
        return null
    }

    fun isTagNewer(tag: String, localVersionName: String): Boolean {
        val remote = normalizeVersion(tag)
        val local = normalizeVersion(localVersionName)
        if (remote.isEmpty() || local.isEmpty()) return tag.removePrefix("v") != localVersionName.removePrefix("v")
        return compareSemver(remote, local) > 0
    }

    private fun normalizeVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .substringBefore("_")
            .trim()
    }

    /** Compare dotted numeric versions; non-numeric segments ignored. */
    fun compareSemver(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    private fun download(urlStr: String, dest: File, onProgress: (Int) -> Unit) {
        val url = URL(urlStr)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MiDuo/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/octet-stream")
        }
        try {
            if (conn.responseCode !in 200..299) {
                error("下载失败 HTTP ${conn.responseCode}")
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: -1L
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, dest.name + ".part")
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = ((read * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            onProgress(100)
        } finally {
            conn.disconnect()
        }
    }
}
