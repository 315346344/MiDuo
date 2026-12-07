/*
 * MiDuo — wallpaper outer-screen video crop (from 18duo mb).
 * AGPL-3.0.
 */
package com.aritxonly.myhypermodifier.fold.subscreen

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/**
 * Decodes a wallpaper video, crops the right half via GLES, and encodes AVC
 * at the outer-screen resolution (18duo `mb.e`).
 */
object WallpaperVideoTranscoder {

    interface Listener {
        fun onProgress(percent: Int)
        fun onStatus(message: String)
    }

    fun cropRightHalf(
        input: File,
        output: File,
        outWidth: Int,
        outHeight: Int,
        listener: Listener? = null,
    ) {
        if (output.exists() && !output.delete()) {
            throw IOException("无法覆盖输出文件：${output.absolutePath}")
        }

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var renderer: GlCropRenderer? = null
        var glThread: HandlerThread? = null
        var muxerStarted = false

        try {
            extractor.setDataSource(input.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: throw IOException("素材里没有视频轨：${input.name}")

            val inputFormat = extractor.getTrackFormat(trackIndex)
            extractor.selectTrack(trackIndex)

            val srcW = inputFormat.getInteger(MediaFormat.KEY_WIDTH)
            val srcH = inputFormat.getInteger(MediaFormat.KEY_HEIGHT)
            val fps = frameRate(inputFormat)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("视频 mime 缺失")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            listener?.onStatus("源视频 ${srcW}x${srcH} / ${fps}fps")

            val outputFormat = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC, outWidth, outHeight,
            ).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate(outWidth, outHeight, fps))
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = enc
            enc.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = enc.createInputSurface()
            enc.start()

            val gl = GlCropRenderer()
            renderer = gl
            gl.init(inputSurface)
            gl.setDefaultBufferSize(srcW, srcH)
            gl.setViewport(outWidth, outHeight)
            gl.setCropRect(rightHalfCropUv(srcW, srcH, outWidth, outHeight))

            val thread = HandlerThread("miduo-wp-crop-gl").also { it.start() }
            glThread = thread
            val glHandler = Handler(thread.looper)
            val frameLock = Object()
            val frameReady = AtomicBoolean(false)
            gl.surfaceTexture.setOnFrameAvailableListener({
                synchronized(frameLock) {
                    frameReady.set(true)
                    frameLock.notifyAll()
                }
            }, glHandler)

            val dec = MediaCodec.createDecoderByType(mime)
            decoder = dec
            dec.configure(inputFormat, gl.decoderSurface, null, 0)
            dec.start()

            val mx = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mx
            val bufferInfo = MediaCodec.BufferInfo()

            listener?.onStatus("开始转码")

            var inputDone = false
            var decoderDone = false
            var videoTrack = -1
            var frameCount = 0
            var lastProgress = -1L

            while (!decoderDone) {
                if (!inputDone) {
                    val inIndex = dec.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        val buffer = dec.getInputBuffer(inIndex)
                        val sampleSize = if (buffer == null) -1 else extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) {
                            dec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = dec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIndex >= 0 -> {
                        val eos = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val render = bufferInfo.size > 0
                        dec.releaseOutputBuffer(outIndex, render)
                        if (render) {
                            waitForFrame(frameLock, frameReady)
                            gl.drawFrame(bufferInfo.presentationTimeUs * 1000L)
                            frameCount++
                            if (durationUs > 0) {
                                val progress = min(
                                    99L,
                                    (frameCount.toLong() * 100L * max(1L, bufferInfo.presentationTimeUs)) / durationUs,
                                )
                                if (progress != lastProgress) {
                                    listener?.onProgress(progress.toInt())
                                    lastProgress = progress
                                }
                            }
                        }
                        if (eos) decoderDone = true
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        listener?.onStatus("解码器输出格式：${dec.outputFormat}")
                    }
                }

                val drained = drainEncoder(enc, mx, bufferInfo, muxerStarted, videoTrack, 0L)
                muxerStarted = drained.muxerStarted
                videoTrack = drained.videoTrack
            }

            enc.signalEndOfInputStream()
            var encoderDone = false
            while (!encoderDone) {
                val drained = drainEncoder(enc, mx, bufferInfo, muxerStarted, videoTrack, 10_000L)
                muxerStarted = drained.muxerStarted
                videoTrack = drained.videoTrack
                if (drained.eos) encoderDone = true
            }

            if (!muxerStarted) {
                throw IOException("编码器没有输出任何数据")
            }

            listener?.onStatus("完成 $frameCount 帧")
            listener?.onProgress(100)
        } catch (io: IOException) {
            throw io
        } catch (th: Throwable) {
            throw IOException("转码失败：$th", th)
        } finally {
            releaseExtractor(extractor)
            releaseCodec(decoder)
            releaseCodec(encoder)
            try {
                if (muxerStarted) muxer?.stop()
            } catch (_: Throwable) {
            }
            try {
                muxer?.release()
            } catch (_: Throwable) {
            }
            renderer?.release()
            glThread?.quitSafely()
        }
    }

    private data class DrainResult(
        val muxerStarted: Boolean,
        val videoTrack: Int,
        val eos: Boolean,
    )

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        muxerStarted: Boolean,
        videoTrack: Int,
        waitTimeoutUs: Long,
    ): DrainResult {
        var started = muxerStarted
        var track = videoTrack
        var eos = false

        while (true) {
            val index = encoder.dequeueOutputBuffer(bufferInfo, waitTimeoutUs)
            when {
                index >= 0 -> {
                    val out = encoder.getOutputBuffer(index)
                    if (out != null && bufferInfo.size > 0) {
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0) {
                            if (!started) {
                                track = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                started = true
                            }
                            out.position(bufferInfo.offset)
                            out.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(track, out, bufferInfo)
                        }
                    }
                    val end = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    encoder.releaseOutputBuffer(index, false)
                    if (end) {
                        eos = true
                        break
                    }
                    if (waitTimeoutUs == 0L) continue else break
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!started) {
                        track = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        started = true
                    }
                    if (waitTimeoutUs == 0L) continue else break
                }
                else -> break
            }
        }
        return DrainResult(started, track, eos)
    }

    private fun waitForFrame(lock: Any, ready: AtomicBoolean) {
        synchronized(lock) {
            val deadline = System.currentTimeMillis() + 2000
            while (!ready.get()) {
                val remain = deadline - System.currentTimeMillis()
                if (remain <= 0) throw IOException("等待解码帧超时")
                try {
                    (lock as Object).wait(remain)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("等待解码帧被中断", ie)
                }
            }
            ready.set(false)
        }
    }

    private fun frameRate(format: MediaFormat): Int = try {
        if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
            max(1, format.getInteger(MediaFormat.KEY_FRAME_RATE))
        } else {
            30
        }
    } catch (_: Throwable) {
        30
    }

    private fun bitrate(width: Int, height: Int, fps: Int): Int {
        val clampedFps = max(24, min(60, fps))
        return max(4_000_000L, min(20_000_000L, (width.toLong() * height * clampedFps) / 6)).toInt()
    }

    /** UV rect covering the center-cropped right half of the source. */
    fun rightHalfCropUv(srcW: Int, srcH: Int, dstW: Int, dstH: Int): FloatArray {
        val halfW = 0.5 * srcW
        val scale = max(dstW / halfW, dstH.toDouble() / srcH)
        val useW = min(halfW, dstW / scale)
        val useH = min(srcH.toDouble(), dstH / scale)
        val top = (srcH - useH) / 2.0
        val left = halfW + ((halfW - useW) / 2.0)
        return floatArrayOf(
            (left / srcW).toFloat(),
            (top / srcH).toFloat(),
            ((left + useW) / srcW).toFloat(),
            ((top + useH) / srcH).toFloat(),
        )
    }

    private fun releaseExtractor(extractor: MediaExtractor) {
        try {
            extractor.release()
        } catch (_: Throwable) {
        }
    }

    private fun releaseCodec(codec: MediaCodec?) {
        if (codec == null) return
        try {
            codec.stop()
        } catch (_: Throwable) {
        }
        try {
            codec.release()
        } catch (_: Throwable) {
        }
    }

    private class GlCropRenderer {
        private val stMatrix = FloatArray(16)
        private var cropRect = floatArrayOf(0f, 0f, 1f, 1f)
        private var eglDisplay: EGLDisplay? = null
        private var eglContext: EGLContext? = null
        private var eglSurface: EGLSurface? = null
        private var texId = 0
        private var program = 0
        private var aPos = 0
        private var aUv = 0
        private var uSt = 0
        private var uRect = 0
        private var uTex = 0
        lateinit var surfaceTexture: SurfaceTexture
            private set
        lateinit var decoderSurface: Surface
            private set

        fun init(encoderSurface: Surface) {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            eglDisplay = display
            val version = IntArray(2)
            if (display == EGL14.EGL_NO_DISPLAY ||
                !EGL14.eglInitialize(display, version, 0, version, 1)
            ) {
                throw IOException("EGL 初始化失败")
            }
            val configs = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, 4,
                EGLExt.EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            )
            if (!EGL14.eglChooseConfig(display, attribList, 0, configs, 0, 1, num, 0) || num[0] == 0) {
                throw IOException("找不到可用的 EGLConfig")
            }
            val config = configs[0]!!
            eglContext = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
            )
            eglSurface = EGL14.eglCreateWindowSurface(
                display, config, encoderSurface, intArrayOf(EGL14.EGL_NONE), 0,
            )
            val context = eglContext
            val surface = eglSurface
            if (context == null || context == EGL14.EGL_NO_CONTEXT ||
                surface == null || surface == EGL14.EGL_NO_SURFACE ||
                !EGL14.eglMakeCurrent(display, surface, surface, context)
            ) {
                throw IOException("EGL 上下文创建失败")
            }

            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            texId = textures[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE,
            )

            surfaceTexture = SurfaceTexture(texId)
            decoderSurface = Surface(surfaceTexture)

            program = linkProgram(VERT, FRAG)
            aPos = GLES20.glGetAttribLocation(program, "aPos")
            aUv = GLES20.glGetAttribLocation(program, "aUv")
            uSt = GLES20.glGetUniformLocation(program, "uSt")
            uRect = GLES20.glGetUniformLocation(program, "uRect")
            uTex = GLES20.glGetUniformLocation(program, "uTex")
        }

        fun setDefaultBufferSize(width: Int, height: Int) {
            surfaceTexture.setDefaultBufferSize(width, height)
        }

        fun setViewport(width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
        }

        fun setCropRect(rect: FloatArray) {
            System.arraycopy(rect, 0, cropRect, 0, 4)
        }

        fun drawFrame(presentationTimeNs: Long) {
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(stMatrix)
            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glUniform1i(uTex, 0)
            GLES20.glUniformMatrix4fv(uSt, 1, false, stMatrix, 0)
            GLES20.glUniform4f(uRect, cropRect[0], cropRect[1], cropRect[2], cropRect[3])
            drawQuad()
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeNs)
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }

        private fun drawQuad() {
            val pos = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            val uv = floatBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, pos)
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 0, uv)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aUv)
        }

        fun release() {
            try {
                if (::decoderSurface.isInitialized) decoderSurface.release()
            } catch (_: Throwable) {
            }
            try {
                if (::surfaceTexture.isInitialized) surfaceTexture.release()
            } catch (_: Throwable) {
            }
            try {
                val display = eglDisplay
                if (display != null && display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(
                        display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT,
                    )
                    eglSurface?.let { if (it != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, it) }
                    eglContext?.let { if (it != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, it) }
                    EGL14.eglTerminate(display)
                }
            } catch (_: Throwable) {
            }
            eglDisplay = null
            eglContext = null
            eglSurface = null
        }

        companion object {
            private val VERT = """
                attribute vec2 aPos;
                attribute vec2 aUv;
                uniform mat4 uSt;
                uniform vec4 uRect;
                varying vec2 vUv;
                void main() {
                  vec2 uv = mix(uRect.xy, uRect.zw, aUv);
                  vUv = (uSt * vec4(uv, 0.0, 1.0)).xy;
                  gl_Position = vec4(aPos, 0.0, 1.0);
                }
            """.trimIndent()

            private val FRAG = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;
                uniform samplerExternalOES uTex;
                varying vec2 vUv;
                void main() {
                  gl_FragColor = texture2D(uTex, vUv);
                }
            """.trimIndent()

            private fun floatBuffer(values: FloatArray): FloatBuffer =
                ByteBuffer.allocateDirect(values.size * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer()
                    .put(values)
                    .also { it.position(0) }

            private fun linkProgram(vertex: String, fragment: String): Int {
                val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertex)
                val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragment)
                val program = GLES20.glCreateProgram()
                GLES20.glAttachShader(program, vs)
                GLES20.glAttachShader(program, fs)
                GLES20.glLinkProgram(program)
                val status = IntArray(1)
                GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
                if (status[0] != 1) {
                    val log = GLES20.glGetProgramInfoLog(program)
                    GLES20.glDeleteProgram(program)
                    throw IOException("着色器链接失败：$log")
                }
                GLES20.glDeleteShader(vs)
                GLES20.glDeleteShader(fs)
                return program
            }

            private fun compileShader(type: Int, source: String): Int {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, source)
                GLES20.glCompileShader(shader)
                val status = IntArray(1)
                GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
                if (status[0] != 1) {
                    val log = GLES20.glGetShaderInfoLog(shader)
                    GLES20.glDeleteShader(shader)
                    throw IOException("着色器编译失败：$log")
                }
                return shader
            }
        }
    }
}
