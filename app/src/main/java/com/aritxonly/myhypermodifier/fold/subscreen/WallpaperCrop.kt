/*
 * MiDuo — wallpaper outer-screen one-click crop / restore (from 18duo go0 / ho0).
 * AGPL-3.0.
 */
package com.aritxonly.myhypermodifier.fold.subscreen

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.media.MediaMetadataRetriever
import android.view.Display
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Rewrites MIUI outer-screen wallpaper copies (`*_small`) so system center-crop
 * shows the right half of the inner-screen full wallpaper.
 */
object WallpaperCrop {

    private const val VIDEO_DIR = "/data/system/theme_magic/users/0/wallpaper/video"
    private const val IMAGE_DIR = "/data/system/theme_magic/users/0/wallpaper/image"
    private const val BACKUP_DIR = "/data/local/tmp/wallpaper_right_backup"
    private const val TMP_PREFIX = "/data/local/tmp/hg_wp_source"

    /** Full → small video pairs. */
    private val VIDEO_FULL_TO_SMALL = listOf(
        "home_wallpaper_video.mp4" to "home_wallpaper_video_small.mp4",
        "lock_wallpaper_video.mp4" to "lock_wallpaper_video_small.mp4",
    )

    /** Full → small thumbnail pairs. */
    private val THUMB_FULL_TO_SMALL = listOf(
        "home_wallpaper_thumbnail.jpg" to "home_wallpaper_thumbnail_small.jpg",
        "lock_wallpaper_thumbnail.jpg" to "lock_wallpaper_thumbnail_small.jpg",
    )

    /** Full → small still-image pairs (including dark variants). */
    private val IMAGE_FULL_TO_SMALL = listOf(
        "home_wallpaper.jpg" to "home_wallpaper_small.jpg",
        "lock_wallpaper.jpg" to "lock_wallpaper_small.jpg",
        "home_wallpaper_dark.jpg" to "home_wallpaper_dark_small.jpg",
        "lock_wallpaper_dark.jpg" to "lock_wallpaper_dark_small.jpg",
    )

    private val SMALL_VIDEO_FILES = listOf(
        "home_wallpaper_video_small.mp4",
        "lock_wallpaper_video_small.mp4",
        "home_wallpaper_thumbnail_small.jpg",
        "lock_wallpaper_thumbnail_small.jpg",
    )

    interface Callback {
        fun onStatus(message: String)
        fun onProgress(percent: Int)
        fun onFinished(success: Boolean, message: String)
    }

    private enum class Kind { VIDEO, IMAGE, NONE }

    fun cropAndApply(context: Context, prefs: SharedPreferences, callback: Callback) {
        try {
            if (!hasRoot()) {
                callback.onFinished(false, "没有 root 权限，无法改写外屏壁纸文件")
                return
            }
            callback.onProgress(0)
            callback.onStatus("检查外屏尺寸…")

            var width = prefs.getInt(WallpaperConfig.KEY_OUTER_W, 0)
            var height = prefs.getInt(WallpaperConfig.KEY_OUTER_H, 0)
            if (width <= 0 || height <= 0) {
                val probed = probeOuterSize(context)
                width = probed[0]
                height = probed[1]
            }
            if (width <= 0 || height <= 0) {
                callback.onFinished(false, "没识别出外屏分辨率")
                return
            }
            if (width > height) {
                val tmp = width
                width = height
                height = tmp
            }

            val scope = normalizeScope(prefs)
            callback.onStatus("外屏画布 ${width}x${height}，范围=${scopeLabel(scope)}")
            val targets = targetsFor(scope)
            val slice = 90 / targets.size
            val doneNames = mutableListOf<String>()

            targets.forEachIndexed { index, target ->
                val label = targetLabel(target)
                when (detectKind(target)) {
                    Kind.NONE -> callback.onStatus("$label：没有外屏壁纸副本，跳过")
                    Kind.VIDEO -> {
                        callback.onStatus("$label：视频壁纸")
                        if (cropVideo(
                                context, prefs, target, width, height,
                                index * slice, slice, callback,
                            )
                        ) {
                            doneNames += label
                        }
                    }
                    Kind.IMAGE -> {
                        callback.onStatus("$label：图片壁纸")
                        if (cropImage(
                                context = context,
                                target = target,
                                width = width,
                                height = height,
                                progressBase = index * slice,
                                progressSpan = slice,
                                callback = callback,
                            )
                        ) {
                            doneNames += label
                        }
                    }
                }
            }

            if (doneNames.isEmpty()) {
                callback.onFinished(
                    false,
                    "没找到可裁的外屏壁纸文件（桌面 / 锁屏都没读到副本），先在系统里换一张壁纸再试",
                )
                return
            }

            callback.onStatus("重启壁纸服务…")
            su("kill -9 \$(pidof com.miui.miwallpaper) 2>/dev/null; true")
            prefs.edit()
                .putInt(WallpaperConfig.KEY_OUTER_W, width)
                .putInt(WallpaperConfig.KEY_OUTER_H, height)
                .putLong(WallpaperConfig.KEY_APPLIED_AT, System.currentTimeMillis())
                .apply()
            callback.onProgress(100)
            callback.onFinished(
                true,
                "已应用右半张（${scopeLabel(scope)}；${doneNames.joinToString(" + ")}）",
            )
        } catch (th: Throwable) {
            callback.onFinished(false, "失败：$th")
        }
    }

    fun restoreOriginal(prefs: SharedPreferences, callback: Callback) {
        try {
            if (!hasRoot()) {
                callback.onFinished(false, "没有 root 权限")
                return
            }
            val scope = normalizeScope(prefs)
            val sb = StringBuilder()
            sb.append("DIR=$VIDEO_DIR; ")

            for ((full, small) in VIDEO_FULL_TO_SMALL) {
                if (matchesScope(small, scope)) {
                    sb.append("[ -f \$DIR/$full ] && cp -a \$DIR/$full \$DIR/$small; ")
                }
            }
            for ((full, small) in THUMB_FULL_TO_SMALL) {
                if (matchesScope(small, scope)) {
                    sb.append("[ -f \$DIR/$full ] && cp -a \$DIR/$full \$DIR/$small; ")
                }
            }

            sb.append("B=$BACKUP_DIR; ")
            for (name in SMALL_VIDEO_FILES) {
                if (matchesScope(name, scope)) {
                    sb.append(
                        "[ -f \$DIR/$name ] || { [ -f \$B/$name ] && cp -a \$B/$name \$DIR/$name; } ",
                    )
                }
            }
            for (name in SMALL_VIDEO_FILES) {
                if (matchesScope(name, scope)) {
                    sb.append("chown system:system \$DIR/$name 2>/dev/null; chmod 777 \$DIR/$name 2>/dev/null; ")
                }
            }

            sb.append("IDIR=$IMAGE_DIR; ")
            for ((full, small) in IMAGE_FULL_TO_SMALL) {
                if (matchesScope(small, scope)) {
                    sb.append("[ -f \$IDIR/$full ] && cp -a \$IDIR/$full \$IDIR/$small; ")
                }
            }
            for ((_, small) in IMAGE_FULL_TO_SMALL) {
                if (matchesScope(small, scope)) {
                    sb.append(
                        "chown system:system \$IDIR/$small 2>/dev/null; chmod 777 \$IDIR/$small 2>/dev/null; ",
                    )
                }
            }

            sb.append("kill -9 \$(pidof com.miui.miwallpaper) 2>/dev/null; true")
            su(sb.toString())
            callback.onFinished(true, "已还原为内屏同一张壁纸（${scopeLabel(scope)}）")
        } catch (th: Throwable) {
            callback.onFinished(false, "失败：$th")
        }
    }

    fun hasRoot(): Boolean = try {
        su("id").contains("uid=0")
    } catch (_: Throwable) {
        false
    }

    fun probeOuterSize(context: Context): IntArray {
        val fromDumpsys = probeOuterSizeFromDumpsys()
        return if (fromDumpsys[0] > 0) fromDumpsys else probeOuterSizeFromDisplayManager(context)
    }

    fun normalizeScope(prefs: SharedPreferences): String {
        val raw = prefs.getString(WallpaperConfig.KEY_TARGET, "all") ?: "all"
        return when (raw) {
            "home", "lock" -> raw
            "both" -> "all" // legacy MiDuo default
            else -> "all"
        }
    }

    fun scopeLabel(scope: String): String = when (scope) {
        "home" -> "只裁桌面"
        "lock" -> "只裁锁屏"
        else -> "桌面 + 锁屏"
    }

    fun targetLabel(target: String): String =
        if (target == "lock") "锁屏" else "桌面"

    private fun targetsFor(scope: String): Array<String> = when (scope) {
        "home" -> arrayOf("home")
        "lock" -> arrayOf("lock")
        else -> arrayOf("home", "lock")
    }

    private fun matchesScope(fileName: String, scope: String): Boolean = when (scope) {
        "home" -> fileName.contains("home")
        "lock" -> fileName.contains("lock")
        else -> true
    }

    private fun fullImage(target: String) = "${target}_wallpaper.jpg"
    private fun smallImage(target: String) = "${target}_wallpaper_small.jpg"
    private fun fullDarkImage(target: String) = "${target}_wallpaper_dark.jpg"
    private fun smallDarkImage(target: String) = "${target}_wallpaper_dark_small.jpg"
    private fun fullVideo(target: String) = "${target}_wallpaper_video.mp4"
    private fun smallVideo(target: String) = "${target}_wallpaper_video_small.mp4"
    private fun smallThumb(target: String) = "${target}_wallpaper_thumbnail_small.jpg"
    private fun otherTarget(target: String) = if (target == "lock") "home" else "lock"

    private fun detectKind(target: String): Kind {
        if (stat("$VIDEO_DIR/${smallVideo(target)}") != null) return Kind.VIDEO
        if (stat("$VIDEO_DIR/${fullVideo(target)}") != null) return Kind.VIDEO
        if (stat("$IMAGE_DIR/${smallImage(target)}") != null) return Kind.IMAGE
        if (stat("$IMAGE_DIR/${fullImage(target)}") != null) return Kind.IMAGE
        if (stat("$IMAGE_DIR/${fullDarkImage(target)}") != null) return Kind.IMAGE
        return Kind.NONE
    }

    private fun cropImage(
        context: Context,
        target: String,
        width: Int,
        height: Int,
        progressBase: Int,
        progressSpan: Int,
        callback: Callback,
    ): Boolean {
        val label = targetLabel(target)
        val fullNames = arrayOf(fullImage(target), fullDarkImage(target))
        val smallNames = arrayOf(smallImage(target), smallDarkImage(target))
        var any = false
        for (i in 0..1) {
            val path = "$IMAGE_DIR/${fullNames[i]}"
            if (stat(path) == null) continue
            val half = progressSpan / 2
            if (cropOneImage(
                    context, path, smallNames[i], i == 0,
                    width, height,
                    progressBase + half * i, max(1, half),
                    label, callback,
                )
            ) {
                any = true
            }
        }
        if (any) return true

        val smallPath = "$IMAGE_DIR/${smallImage(target)}"
        if (stat(smallPath) == null) {
            callback.onStatus("$label：找不到图片壁纸文件，跳过")
            return false
        }
        callback.onStatus("$label：没有全幅原图，改用当前外屏文件")
        return cropOneImage(
            context, smallPath, smallImage(target), true,
            width, height, progressBase, progressSpan, label, callback,
        )
    }

    private fun cropOneImage(
        context: Context,
        sourcePath: String,
        destName: String,
        normalVariant: Boolean,
        width: Int,
        height: Int,
        progressBase: Int,
        progressSpan: Int,
        label: String,
        callback: Callback,
    ): Boolean {
        val tag = if (normalVariant) "n" else "d"
        val full = File(context.cacheDir, "wp_full_$tag.jpg")
        val out = File(context.cacheDir, "wp_output_$tag.jpg")
        return try {
            callback.onStatus("$label：读取图片壁纸…")
            copyFromRoot(sourcePath, full)
            if (!full.isFile || full.length() == 0L) {
                callback.onStatus("$label：读取图片壁纸失败")
                return false
            }
            callback.onStatus("$label：裁剪右半张 → ${width}x${height}…")
            cropImageRightHalf(full, out, width, height)
            callback.onProgress(min(progressBase + progressSpan, progressBase + progressSpan / 2))
            su(
                "DIR=$IMAGE_DIR; B=$BACKUP_DIR; mkdir -p \$B; " +
                    "[ -f \$B/$destName ] || cp -a \$DIR/$destName \$B/ 2>/dev/null; " +
                    "cp ${out.absolutePath} \$DIR/$destName && " +
                    "chown system:system \$DIR/$destName && chmod 777 \$DIR/$destName; ",
            )
            full.delete()
            out.delete()
            callback.onStatus("$label：完成（${width}x${height}）")
            true
        } catch (th: Throwable) {
            callback.onStatus("$label：裁剪失败：$th")
            false
        }
    }

    private fun cropVideo(
        context: Context,
        prefs: SharedPreferences,
        target: String,
        width: Int,
        height: Int,
        progressBase: Int,
        progressSpan: Int,
        callback: Callback,
    ): Boolean {
        val label = targetLabel(target)
        val cache = context.cacheDir
        val full = File(cache, "wp_full_$target.mp4")
        val out = File(cache, "wp_output_$target.mp4")
        val thumb = File(cache, "wp_thumb_$target.jpg")
        return try {
            val smallName = smallVideo(target)
            val thumbName = smallThumb(target)
            val fullPath = "$VIDEO_DIR/${fullVideo(target)}"
            val smallPath = "$VIDEO_DIR/$smallName"

            val sourcePath = when {
                stat(fullPath) != null -> {
                    callback.onStatus("$label：读取全幅原片…")
                    fullPath
                }
                else -> {
                    val other = otherTarget(target)
                    val otherFull = "$VIDEO_DIR/${fullVideo(other)}"
                    when {
                        stat(otherFull) != null -> {
                            callback.onStatus(
                                "$label：没有独立原片（与${targetLabel(other)}同一段），改用那份",
                            )
                            otherFull
                        }
                        stat(smallPath) != null -> {
                            callback.onStatus(
                                "$label：没有全幅原片，改用当前外屏文件（若已裁过会再窄一半）",
                            )
                            smallPath
                        }
                        else -> {
                            callback.onStatus("$label：找不到视频壁纸文件，跳过")
                            return false
                        }
                    }
                }
            }

            copyFromRoot(sourcePath, full)
            if (!full.isFile || full.length() == 0L) {
                callback.onStatus("$label：读取壁纸视频失败")
                return false
            }

            callback.onStatus("$label：转码中（右半张 → ${width}x${height}）…")
            WallpaperVideoTranscoder.cropRightHalf(
                full, out, width, height,
                object : WallpaperVideoTranscoder.Listener {
                    override fun onProgress(percent: Int) {
                        val mapped = max(
                            progressBase + 1,
                            min(progressBase + progressSpan, (percent * progressSpan) / 100 + progressBase),
                        )
                        callback.onProgress(mapped)
                    }

                    override fun onStatus(message: String) {
                        callback.onStatus("$label：$message")
                    }
                },
            )
            extractThumbnail(out, thumb)
            callback.onStatus("$label：写入外屏壁纸文件…")
            su(
                "DIR=$VIDEO_DIR; B=$BACKUP_DIR; mkdir -p \$B; " +
                    "[ -f \$B/$smallName ] || cp -a \$DIR/$smallName \$B/ 2>/dev/null; " +
                    "[ -f \$B/$thumbName ] || cp -a \$DIR/$thumbName \$B/ 2>/dev/null; " +
                    "cp ${out.absolutePath} \$DIR/$smallName && " +
                    "chown system:system \$DIR/$smallName && chmod 777 \$DIR/$smallName; " +
                    "cp ${thumb.absolutePath} \$DIR/$thumbName && " +
                    "chown system:system \$DIR/$thumbName && chmod 777 \$DIR/$thumbName; ",
            )
            val meta = stat(smallPath)
            prefs.edit()
                .putLong("wallpaperOutSize", meta?.get(0) ?: -1L)
                .putLong("wallpaperOutTime", meta?.get(1) ?: -1L)
                .apply()
            full.delete()
            callback.onStatus("$label：完成（${formatSize(out.length())}）")
            true
        } catch (th: Throwable) {
            callback.onStatus("$label：裁剪失败：$th")
            false
        }
    }

    private fun cropImageRightHalf(input: File, output: File, outW: Int, outH: Int) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(input.absolutePath, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) throw IOException("图片解码失败")

        var sample = 1
        while (srcW / (sample * 2) >= outW && srcH / (sample * 2) >= outH) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val src = BitmapFactory.decodeFile(input.absolutePath, opts)
            ?: throw IOException("图片解码失败")
        val dst = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        try {
            val w = src.width
            val h = src.height
            val half = w / 2
            val rightW = w - half
            val scale = max(outW.toDouble() / rightW, outH.toDouble() / h)
            val useW = min(rightW, (outW / scale).roundToLong().toInt())
            val useH = min(h, (outH / scale).roundToLong().toInt())
            val top = (h - useH) / 2
            val left = half + (rightW - useW) / 2
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { isFilterBitmap = true }
            Canvas(dst).drawBitmap(
                src,
                Rect(left, top, left + useW, top + useH),
                Rect(0, 0, outW, outH),
                paint,
            )
            FileOutputStream(output).use { fos ->
                dst.compress(Bitmap.CompressFormat.JPEG, 95, fos)
            }
        } finally {
            dst.recycle()
            src.recycle()
        }
    }

    private fun extractThumbnail(video: File, jpeg: File) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(video.absolutePath)
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return
            FileOutputStream(jpeg).use { fos ->
                frame.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            frame.recycle()
        } catch (_: Throwable) {
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun copyFromRoot(remotePath: String, local: File) {
        val tmp = TMP_PREFIX + if (local.name.endsWith(".jpg")) ".jpg" else ".mp4"
        local.delete()
        su("cp $remotePath $tmp && chmod 644 $tmp")
        val tmpFile = File(tmp)
        if (!tmpFile.isFile) throw IOException("复制失败：$tmp")
        FileInputStream(tmpFile).use { input ->
            FileOutputStream(local).use { output ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
            }
        }
        su("rm -f $tmp")
    }

    private fun probeOuterSizeFromDisplayManager(context: Context): IntArray {
        return try {
            val dm = context.getSystemService(DisplayManager::class.java) ?: return intArrayOf(0, 0)
            var best = intArrayOf(0, 0)
            var bestArea = Long.MAX_VALUE
            for (display in dm.displays) {
                val mode: Display.Mode = display.mode ?: continue
                val w = mode.physicalWidth
                val h = mode.physicalHeight
                val area = w.toLong() * h
                if (area > 0 && area < bestArea) {
                    best = intArrayOf(w, h)
                    bestArea = area
                }
            }
            best
        } catch (_: Throwable) {
            intArrayOf(0, 0)
        }
    }

    private fun probeOuterSizeFromDumpsys(): IntArray {
        return try {
            if (!hasRoot()) return intArrayOf(0, 0)
            val matcher = Pattern.compile("real (\\d+) x (\\d+)").matcher(su("dumpsys display 2>/dev/null"))
            var best = intArrayOf(0, 0)
            var bestArea = Long.MAX_VALUE
            while (matcher.find()) {
                val w = matcher.group(1)!!.toInt()
                val h = matcher.group(2)!!.toInt()
                if (w <= 0 || h <= 0) continue
                val area = w.toLong() * h
                if (area < bestArea) {
                    best = intArrayOf(w, h)
                    bestArea = area
                }
            }
            if (best[0] <= 0) best else intArrayOf(min(best[0], best[1]), max(best[0], best[1]))
        } catch (_: Throwable) {
            intArrayOf(0, 0)
        }
    }

    private fun stat(path: String): LongArray? = try {
        val parts = su("stat -c '%s %Y' $path 2>/dev/null").trim().split(Regex("\\s+"))
        if (parts.size >= 2) longArrayOf(parts[0].toLong(), parts[1].toLong()) else null
    } catch (_: Throwable) {
        null
    }

    private fun formatSize(bytes: Long): String =
        if (bytes > 1_048_576) {
            String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0)
        } else {
            String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
        }

    fun su(command: String): String {
        val process = ProcessBuilder("su", "-c", command)
            .redirectErrorStream(true)
            .start()
        val out = ByteArrayOutputStream()
        process.inputStream.use { input ->
            val buf = ByteArray(4096)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
        try {
            process.waitFor()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }
}
