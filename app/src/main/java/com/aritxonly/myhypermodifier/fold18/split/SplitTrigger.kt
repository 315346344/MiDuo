package com.aritxonly.myhypermodifier.fold18.split

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Parcelable
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import com.aritxonly.myhypermodifier.fold18.FoldPrefs
import com.aritxonly.myhypermodifier.fold18.FoldPrefsHolder
import com.aritxonly.myhypermodifier.fold18.rotation.ForegroundProbe
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

/**
 * Light-fold → split trigger (HyperPlus [cn.dsr213.hyperplus.module.SplitTrigger] port).
 *
 * - Master switch / side / exempt: [FoldPrefsHolder]
 * - 0→2: `SoScSplitScreenController.splitPrimaryTask(pos, taskId)`
 * - n≥2: `MultipleSplitRootTaskOrganizer.dockMultipleSplitTasks(Bundle)`
 * - Skips HyperPlus thermal override hooks and 8-pane stage-limit UI (system defaults).
 *
 * Log tag: [TAG] (`MiDuoSplit`). Every path is try/catch — never crash SystemUI.
 */
internal object SplitTrigger {

    private const val TAG = "MiDuoSplit"

    private const val OPEN_MIN = 150f
    private const val COOLDOWN_MS = 1_500L
    private const val LIMIT_NOTIFY_MS = 2_000L

    private const val CTRL_CLASS = "com.android.wm.shell.sosc.SoScSplitScreenController"
    private const val ORG_CLASS = "com.android.wm.shell.ShellTaskOrganizer"
    private const val MSPLIT_ORG_NAME =
        "com.android.wm.shell.multiplesplit.MultipleSplitRootTaskOrganizer"
    private const val KEY_DOCK_TASKS = "multiple_split_dock_task"
    private const val KEY_MAX_STAGES = "miui_multiple_split_resolved_max_stages"

    private val ORG_HOOK_NAMES = setOf(
        "onTaskInfoChanged",
        "onTaskAppeared",
        "onTaskVanished",
        "updateTaskListenerIfNeeded",
        "addMiuiShellTaskListener",
    )

    @Volatile private var controller: Any? = null
    @Volatile private var taskOrganizer: Any? = null
    @Volatile private var msplitOrganizer: Any? = null
    @Volatile private var maxStagesCache = 0
    @Volatile private var lastLimitNotifyMs = 0L
    @Volatile private var appending = false
    @Volatile private var hostCtxRef: Context? = null
    @Volatile private var captureDone = false
    @Volatile private var installed = false
    @Volatile private var hingeRegistered = false
    @Volatile private var sensorManager: SensorManager? = null
    @Volatile private var hingeSensor: Sensor? = null
    @Volatile private var hingeThread: HandlerThread? = null
    @Volatile private var fgProbe: ForegroundProbe? = null

    private var judgeState = FoldJudge.State()
    private var lastTriggerMs = 0L

    fun install(module: XposedModule, hostCtx: Context, classLoader: ClassLoader?) {
        if (installed) {
            onPrefsChanged(module, classLoader)
            return
        }
        hostCtxRef = hostCtx
        Log.i(TAG, "===== SplitTrigger install (enabled=${isEnabled()}) =====")
        runCatching { installHinge(hostCtx) }
            .onFailure { Log.e(TAG, "hinge sensor register failed (swallowed)", it) }
        // Always capture WMShell early — SoSc constructors finish during SystemUI boot.
        // Waiting until the UI switch turns on often misses them and leaves "no controller".
        captureOnce(module, classLoader)
        if (!isEnabled()) {
            Log.i(TAG, "split.light_fold_enabled=false — hinge+capture ready, triggers observe-only")
        }
        installed = true
        scheduleControllerDigRetries(hostCtx)
        val th = SplitThresholds.DEFAULT
        Log.i(TAG, "thresholds ${th.encode()} (A0 window ${FoldJudge.A0_WINDOW_MS}ms)")
        Log.i(TAG, "===== SplitTrigger install done =====")
    }

    /**
     * Constructors often finish before we hook; organizer runtime hooks only fire on task churn.
     * Poll dig paths for a short window so light-fold can work without waiting for a random task event.
     */
    private fun scheduleControllerDigRetries(hostCtx: Context) {
        val h = Handler(hostCtx.mainLooper)
        var attempt = 0
        val maxAttempts = 15
        val tick = object : Runnable {
            override fun run() {
                attempt++
                runCatching {
                    if (controller == null) {
                        digControllerFromListeners()
                        digControllerFromTaskListeners()
                    }
                    msplitOrganizerOrNull()
                    Log.i(
                        TAG,
                        "dig#$attempt controller=${controller != null} " +
                            "organizer=${taskOrganizer != null} msplit=${msplitOrganizer != null}",
                    )
                }.onFailure { Log.w(TAG, "dig retry failed", it) }
                if (attempt < maxAttempts && (controller == null || taskOrganizer == null)) {
                    h.postDelayed(this, 2_000L)
                }
            }
        }
        h.postDelayed(tick, 1_000L)
    }

    fun onPrefsChanged(module: XposedModule, classLoader: ClassLoader?) {
        runCatching {
            val snap = FoldPrefsHolder.get()
            Log.i(
                TAG,
                "prefs: enabled=${snap.splitEnabled} side=${snap.splitSide} " +
                    "exempt=${snap.splitExempt.size} controller=${controller != null} " +
                    "organizer=${taskOrganizer != null}",
            )
            // Retry capture if the first attempt failed or instances are still null.
            if (!captureDone || controller == null || taskOrganizer == null) {
                if (!captureDone || controller == null) {
                    captureDone = false
                }
                captureOnce(module, classLoader)
            }
        }.onFailure { Log.w(TAG, "onPrefsChanged failed", it) }
    }

    fun shutdown() {
        runCatching {
            val sm = sensorManager
            val sensor = hingeSensor
            if (sm != null && sensor != null) {
                sm.unregisterListener(listener, sensor)
            }
            hingeThread?.quitSafely()
            hingeThread = null
            sensorManager = null
            hingeSensor = null
            hingeRegistered = false
            hostCtxRef = null
            fgProbe = null
            installed = false
            Log.i(TAG, "SplitTrigger shutdown")
        }.onFailure { Log.w(TAG, "shutdown failed", it) }
    }

    // ---- capture ----

    private fun captureOnce(module: XposedModule, classLoader: ClassLoader?) {
        if (captureDone) return
        val ok = runCatching { installCapture(module, classLoader) }
            .onFailure { Log.e(TAG, "installCapture failed (swallowed)", it) }
            .getOrDefault(false)
        // Only latch success — a failed first try (classloader race) must be retriable.
        if (ok) {
            captureDone = true
            Log.i(TAG, "WMShell capture hooks installed")
        } else {
            Log.w(TAG, "WMShell capture failed — will retry on prefs / next enable")
        }
    }

    private fun installCapture(module: XposedModule, classLoader: ClassLoader?): Boolean {
        val loaders = buildList {
            classLoader?.let { add(it) }
            runCatching { add(ClassLoader.getSystemClassLoader()) }
        }.distinct()

        var n = 0
        val ctrlCls = resolve(CTRL_CLASS, loaders)
        if (ctrlCls == null) {
            Log.w(TAG, "class missing: $CTRL_CLASS")
        } else {
            var c = 0
            for (ctor in ctrlCls.declaredConstructors) {
                val ok = runCatching {
                    module.hook(ctor)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(object : XposedInterface.Hooker {
                            override fun intercept(chain: XposedInterface.Chain): Any? {
                                val r = chain.proceed()
                                runCatching { takeController(r ?: thisObject(chain)) }
                                return r
                            }
                        })
                }.isSuccess
                if (ok) c++
            }
            Log.i(TAG, "hooked $c ctor(s) of ${ctrlCls.simpleName}")
            n += c
        }

        val orgCls = resolve(ORG_CLASS, loaders)
        if (orgCls == null) {
            Log.w(TAG, "class missing: $ORG_CLASS")
        } else {
            var m = 0
            for (method in orgCls.declaredMethods) {
                if (method.name !in ORG_HOOK_NAMES) continue
                val ok = runCatching {
                    module.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(orgHooker)
                }.isSuccess
                if (ok) m++
            }
            Log.i(TAG, "hooked $m runtime method(s) on ${orgCls.simpleName}")
            n += m
        }
        return n > 0
    }

    private val orgHooker = object : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            runCatching {
                if (taskOrganizer == null) {
                    val self = thisObject(chain)
                    if (self != null && self.javaClass.name == ORG_CLASS) {
                        taskOrganizer = self
                        Log.i(TAG, "captured $ORG_CLASS via ${execName(chain)}")
                    }
                }
                if (controller == null) {
                    for (a in chain.args) if (a != null) takeController(a)
                }
            }
            return chain.proceed()
        }
    }

    private fun takeController(obj: Any?) {
        if (obj == null || controller != null) return
        if (obj.javaClass.name == CTRL_CLASS) {
            controller = obj
            Log.i(TAG, "captured ${obj.javaClass.simpleName}")
        }
    }

    private fun resolve(name: String, loaders: List<ClassLoader>): Class<*>? =
        loaders.firstNotNullOfOrNull { l ->
            runCatching { Class.forName(name, false, l) }.getOrNull()
        }

    private fun execName(chain: XposedInterface.Chain): String =
        runCatching { chain.executable.name }.getOrNull() ?: "?"

    private fun thisObject(chain: XposedInterface.Chain): Any? = runCatching {
        chain.javaClass.getMethod("getThisObject").invoke(chain)
    }.getOrNull()

    // ---- hinge ----

    private fun installHinge(hostCtx: Context) {
        if (hingeRegistered) return
        val sm = hostCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: run {
            Log.w(TAG, "SensorManager unavailable")
            return
        }
        val sensor = hingeSensor(sm) ?: run {
            Log.w(TAG, "TYPE_HINGE_ANGLE missing — light-fold unavailable")
            return
        }
        val thread = HandlerThread("miduo-hinge").apply { start() }
        val ok = runCatching {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME, Handler(thread.looper))
        }.getOrDefault(false)
        if (ok) {
            sensorManager = sm
            hingeSensor = sensor
            hingeThread = thread
            hingeRegistered = true
            Log.i(TAG, "hinge registered: ${sensor.name} minDelay=${sensor.minDelay}µs")
        } else {
            thread.quitSafely()
            Log.w(TAG, "hinge register rejected")
        }
    }

    @SuppressLint("NewApi")
    private fun hingeSensor(sm: SensorManager): Sensor? = runCatching {
        sm.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
    }.getOrNull()

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val a = event.values.firstOrNull() ?: return
            runCatching { onAngle(a, SystemClock.elapsedRealtime()) }
                .onFailure { Log.w(TAG, "onAngle failed", it) }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    // ---- judge ----

    private fun onAngle(angle: Float, nowMs: Long) {
        val th = SplitThresholds.DEFAULT
        val verdict = FoldJudge.judge(
            s = judgeState,
            angle = angle,
            nowMs = nowMs,
            lastTriggerMs = lastTriggerMs,
            th = th,
            openMin = OPEN_MIN,
            cooldownMs = COOLDOWN_MS,
        )
        judgeState = verdict.state
        val a0 = verdict.a0

        when (verdict.outcome) {
            FoldJudge.Outcome.NOTHING -> Unit
            FoldJudge.Outcome.REARM ->
                Log.i(TAG, "rearmed (angle=${fmt(angle)} > $OPEN_MIN)")
            FoldJudge.Outcome.ENTER ->
                Log.i(
                    TAG,
                    "enter fold angle=${fmt(angle)} A0=${fmt(a0)} " +
                        "delta=${fmt(a0 - angle)}",
                )
            FoldJudge.Outcome.CANCEL_CLOSE ->
                Log.i(TAG, "cancel close (min=${fmt(verdict.state.minDuringFold)})")
            FoldJudge.Outcome.CANCEL_TIMEOUT ->
                Log.i(
                    TAG,
                    "cancel timeout ${nowMs - verdict.state.foldStartMs}ms > ${th.winMs}ms",
                )
            FoldJudge.Outcome.TRIGGER -> {
                Log.i(
                    TAG,
                    "TRIGGER rebound min=${fmt(verdict.state.minDuringFold)} " +
                        "dur=${nowMs - verdict.state.foldStartMs}ms",
                )
                lastTriggerMs = nowMs
                val host = hostCtxRef ?: return
                runCatching { onTrigger(host) }
                    .onFailure { Log.e(TAG, "onTrigger failed", it) }
            }
        }
    }

    // ---- act ----

    private fun onTrigger(host: Context) {
        if (splitExemptHit()) return
        if (!isEnabled()) {
            Log.i(TAG, "enabled=false — observe-only skip")
            return
        }
        val pos = posOf(FoldPrefsHolder.get().splitSide)
        val ctrl = controllerOrNull() ?: run {
            Log.w(TAG, "no SoSc controller yet — skip")
            return
        }
        val h = wmShellMainHandler(ctrl) ?: run {
            Log.w(TAG, "no WMShell main Handler — skip (wrong thread would dirty SoSc)")
            return
        }
        if (appending) {
            Log.i(TAG, "append in flight — drop")
            return
        }
        appending = true
        val posted = h.post {
            try {
                runCatching { doSplit(ctrl, pos) }
                    .onFailure { Log.e(TAG, "doSplit failed", it) }
            } finally {
                appending = false
            }
        }
        if (posted) {
            Log.i(TAG, "posted split pos=$pos side=${FoldPrefsHolder.get().splitSide}")
        } else {
            appending = false
            Log.w(TAG, "Handler.post failed — released append gate")
        }
    }

    private fun doSplit(ctrl: Any, pos: Int) {
        val taskId = focusedTaskId()
        if (taskId <= 0) {
            Log.w(TAG, "no focused task — skip")
            return
        }
        val n = activeStageCount()
        if (n >= 2) {
            doAppend(taskId, n)
            return
        }
        Log.i(TAG, "precheck: ${precheck(ctrl, taskId)}")
        val r = runCatching {
            val m = ctrl.javaClass.getMethod(
                "splitPrimaryTask",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            m.invoke(ctrl, pos, taskId) as? Boolean
        }.onFailure { Log.e(TAG, "splitPrimaryTask invoke failed", it) }.getOrNull()
        Log.i(TAG, "splitPrimaryTask(pos=$pos, taskId=$taskId) → $r")
    }

    private fun doAppend(taskId: Int, n: Int) {
        val info = splitRootTaskInfoOrNull()
        if (info == null) {
            Log.w(TAG, "no split root RunningTaskInfo — skip")
            return
        }
        val max = maxStagesOrNull()
        if (max != null && n >= max) {
            Log.i(TAG, "at stage cap $n/$max — skip")
            reportLimitHit(n, max)
            return
        }
        val org = msplitOrganizerOrNull()
        if (org == null) {
            Log.w(TAG, "MultipleSplitRootTaskOrganizer missing — skip")
            return
        }
        if (isDockedNow(org)) {
            Log.i(TAG, "already dock-waiting — hint only")
            reportDockWait()
            return
        }
        Log.i(
            TAG,
            "append stage=$n${if (max != null) "/$max" else ""} " +
                "rootTask=${intField(info, "taskId")} (fg taskId=$taskId)",
        )
        val r = runCatching {
            val bundle = Bundle().apply {
                putParcelable(KEY_DOCK_TASKS, info as Parcelable)
            }
            org.javaClass.getMethod("dockMultipleSplitTasks", Bundle::class.java)
                .invoke(org, bundle)
        }.onFailure { Log.e(TAG, "dockMultipleSplitTasks failed", it) }.getOrNull()
        val after = activeStageCount()
        val docked = r is Bundle
        Log.i(TAG, "dock result=$docked stages $n → $after")
        if (after <= n) {
            reportDockWait()
        }
    }

    private fun splitExemptHit(): Boolean = runCatching {
        val pkg = probeOrNull()?.packageName()
        val exempt = FoldPrefsHolder.get().splitExempt
        val hit = pkg != null && pkg in exempt
        if (hit) {
            Log.i(TAG, "exempt foreground `$pkg` — skip split")
        } else if (pkg != null) {
            Log.i(TAG, "foreground `$pkg` not exempt")
        }
        hit
    }.onFailure { Log.w(TAG, "exempt check failed (treat as miss)", it) }
        .getOrDefault(false)

    private fun probeOrNull(): ForegroundProbe? {
        fgProbe?.let { return it }
        val host = hostCtxRef ?: return null
        return runCatching { ForegroundProbe(host).also { fgProbe = it } }.getOrNull()
    }

    private fun isEnabled(): Boolean =
        runCatching { FoldPrefsHolder.get().splitEnabled }.getOrDefault(false)

    private fun posOf(side: String): Int =
        if (FoldPrefs.normalizeSide(side) == FoldPrefs.SIDE_RIGHT) 1 else 0

    // ---- WMShell helpers ----

    private fun controllerOrNull(): Any? {
        controller?.let { return it }
        digControllerFromListeners()?.let { return it }
        digControllerFromTaskListeners()?.let { return it }
        return null
    }

    private fun digControllerFromListeners(): Any? = runCatching {
        val to = taskOrganizer ?: return null
        val list = readField(to, "mSplitScreenListener") ?: return null
        val size = listSize(list) ?: return null
        for (i in 0 until size) {
            val e = listGet(list, i) ?: continue
            if (e.javaClass.name == CTRL_CLASS) {
                controller = e
                Log.i(TAG, "dug controller from mSplitScreenListener[$i]")
                return e
            }
        }
        null
    }.getOrNull()

    private fun digControllerFromTaskListeners(): Any? = runCatching {
        val to = taskOrganizer ?: return null
        val arr = readField(to, "mTaskListeners") ?: return null
        val size = runCatching {
            arr.javaClass.getMethod("size").invoke(arr) as Int
        }.getOrDefault(0)
        val valueAt = runCatching {
            arr.javaClass.getMethod("valueAt", Int::class.javaPrimitiveType)
        }.getOrNull() ?: return null
        for (i in 0 until size) {
            val v = runCatching { valueAt.invoke(arr, i) }.getOrNull() ?: continue
            if (v.javaClass.name == CTRL_CLASS) {
                controller = v
                Log.i(TAG, "dug controller from mTaskListeners[$i]")
                return v
            }
        }
        null
    }.getOrNull()

    private fun listSize(list: Any): Int? = runCatching {
        list.javaClass.getMethod("size").invoke(list) as? Int
    }.getOrNull()

    private fun listGet(list: Any, index: Int): Any? {
        val candidates = listOf(Int::class.javaPrimitiveType, Int::class.java)
        for (arg in candidates) {
            if (arg == null) continue
            val got = runCatching {
                list.javaClass.getMethod("get", arg).invoke(list, index)
            }.getOrNull()
            if (got != null) return got
        }
        return null
    }

    private fun focusedTaskId(): Int = runCatching {
        val to = taskOrganizer ?: return -1
        val tasks = readField(to, "mTasks") ?: return -1
        val size = runCatching {
            tasks.javaClass.getMethod("size").invoke(tasks) as Int
        }.getOrDefault(0)
        val valueAt = tasks.javaClass.getMethod("valueAt", Int::class.javaPrimitiveType)
        var fallback = -1
        for (i in 0 until size) {
            val info = runCatching { valueAt.invoke(tasks, i) }.getOrNull() ?: continue
            val ti = runCatching {
                info.javaClass.getMethod("getTaskInfo").invoke(info)
            }.getOrNull() ?: continue
            val id = intField(ti, "taskId") ?: continue
            val focused = intField(ti, "isFocused") == 1
            val visible = intField(ti, "isVisible") == 1
            if (visible && fallback < 0) fallback = id
            if (focused && visible && id > 0) return id
        }
        fallback
    }.getOrDefault(-1)

    private fun activeStageCount(): Int {
        val byOrg = runCatching {
            msplitOrganizerOrNull()?.let {
                callObj(it, "getCurrentActiveStageCount") as? Int
            }
        }.getOrNull()
        if (byOrg != null && byOrg > 0) return byOrg
        val ctrl = controller ?: return 0
        val sosc = runCatching { callObj(ctrl, "isSplitScreenVisible") as? Boolean }.getOrNull()
        return if (sosc == true) 2 else 0
    }

    private fun splitRootTaskInfoOrNull(): Any? {
        val sosc = runCatching {
            val cls = resolveAny(arrayOf("com.android.wm.shell.sosc.SoScUtilsImpl"))
                ?: return@runCatching null
            val inst = callObj(cls, "getInstance") ?: return@runCatching null
            if (callObj(inst, "inSoScFullMode") != true) return@runCatching null
            callObj(inst, "getSplitRootTaskInfo")
        }.getOrNull()
        if (sosc != null) return sosc
        return msplitOrganizerOrNull()?.let { readField(it, "mSplitRootTaskInfo") }
    }

    private fun msplitOrganizerOrNull(): Any? {
        msplitOrganizer?.let { return it }
        val to = taskOrganizer ?: return null
        val arr = readField(to, "mTaskListeners") ?: return null
        val size = runCatching {
            arr.javaClass.getMethod("size").invoke(arr) as Int
        }.getOrDefault(0)
        val valueAt = runCatching {
            arr.javaClass.getMethod("valueAt", Int::class.javaPrimitiveType)
        }.getOrNull() ?: return null
        for (i in 0 until size) {
            val v = runCatching { valueAt.invoke(arr, i) }.getOrNull() ?: continue
            if (v.javaClass.name == MSPLIT_ORG_NAME) {
                msplitOrganizer = v
                Log.i(TAG, "captured ${v.javaClass.simpleName} from mTaskListeners[$i]")
                return v
            }
        }
        return null
    }

    private fun isDockedNow(org: Any): Boolean = runCatching {
        org.javaClass.getMethod("isDocked").invoke(org) as? Boolean
    }.getOrDefault(false) == true

    private fun maxStagesOrNull(): Int? {
        if (maxStagesCache >= 2) return maxStagesCache
        val host = hostCtxRef ?: return null
        val hits = listOf(
            runCatching {
                Settings.Global.getInt(host.contentResolver, KEY_MAX_STAGES, -1)
            }.getOrDefault(-1),
            runCatching {
                Settings.System.getInt(host.contentResolver, KEY_MAX_STAGES, -1)
            }.getOrDefault(-1),
        )
        for (v in hits) {
            if (v >= 2) {
                maxStagesCache = v
                Log.i(TAG, "max stages=$v")
                return v
            }
        }
        return null
    }

    private fun precheck(ctrl: Any, taskId: Int): String = runCatching {
        val visible = callObj(ctrl, "isSplitScreenVisible") as? Boolean
        val organizer = readField(ctrl, "mTaskOrganizer")
        val info = callObj(organizer, "getRunningTaskInfo", taskId)
        val supports = readField(info, "supportsSplitScreenMultiWindow") as? Boolean
        "visible=$visible task=${info != null} supportsSplit=$supports"
    }.getOrElse { "precheck err: $it" }

    private fun wmShellMainHandler(ctrl: Any): Handler? {
        val candidates = listOf<() -> Any?>(
            {
                readField(readField(ctrl, "mTransitions"), "mMainExecutor")
                    .let { readField(it, "mHandler") }
            },
            { readField(ctrl, "mMainHandler") },
            { readField(readField(ctrl, "mMainExecutor"), "mHandler") },
        )
        for (get in candidates) {
            val h = runCatching { get() }.getOrNull() as? Handler ?: continue
            return h
        }
        return null
    }

    private fun reportLimitHit(n: Int, max: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLimitNotifyMs < LIMIT_NOTIFY_MS) return
        lastLimitNotifyMs = now
        showHint("分屏数量已达上限 ($n/$max)")
    }

    private fun reportDockWait() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLimitNotifyMs < LIMIT_NOTIFY_MS) return
        lastLimitNotifyMs = now
        showHint("请先选一个应用补齐当前格")
    }

    private fun showHint(text: String) {
        val host = hostCtxRef ?: return
        runCatching {
            Handler(host.mainLooper).post {
                runCatching {
                    Toast.makeText(host, text, Toast.LENGTH_SHORT).show()
                }.onFailure { Log.w(TAG, "Toast failed", it) }
            }
        }.onFailure { Log.w(TAG, "showHint failed", it) }
    }

    private fun callObj(obj: Any?, name: String, vararg args: Any?): Any? {
        if (obj == null) return null
        return runCatching {
            // Passing a Class means "look for statics on that type" (SoScUtilsImpl.getInstance).
            val searchRoot: Class<*> = if (obj is Class<*>) obj else obj.javaClass
            val receiver: Any? = if (obj is Class<*>) null else obj
            var c: Class<*>? = searchRoot
            while (c != null) {
                val m = c.declaredMethods.firstOrNull {
                    it.name == name && it.parameterTypes.size == args.size
                }
                if (m != null) {
                    m.isAccessible = true
                    val static = java.lang.reflect.Modifier.isStatic(m.modifiers)
                    return m.invoke(if (static) null else receiver, *args)
                }
                c = c.superclass
            }
            null
        }.getOrNull()
    }

    private fun resolveAny(names: Array<String>): Class<*>? {
        val loaders = buildList {
            controller?.let { add(it.javaClass.classLoader) }
            taskOrganizer?.let { add(it.javaClass.classLoader) }
            runCatching { add(ClassLoader.getSystemClassLoader()) }
        }.distinct()
        for (n in names) for (l in loaders) {
            val c = runCatching { Class.forName(n, false, l) }.getOrNull()
            if (c != null) return c
        }
        return null
    }

    private fun intField(obj: Any, name: String): Int? = runCatching {
        var c: Class<*>? = obj.javaClass
        while (c != null) {
            val fld = runCatching { c!!.getDeclaredField(name) }.getOrNull()
            if (fld != null) {
                fld.isAccessible = true
                val v = fld.get(obj)
                return when (v) {
                    is Boolean -> if (v) 1 else 0
                    is Int -> v
                    else -> null
                }
            }
            c = c.superclass
        }
        null
    }.getOrNull()

    private fun readField(obj: Any?, name: String): Any? {
        if (obj == null) return null
        return runCatching {
            var c: Class<*>? = obj.javaClass
            while (c != null) {
                val fld = runCatching { c!!.getDeclaredField(name) }.getOrNull()
                if (fld != null) {
                    fld.isAccessible = true
                    return fld.get(obj)
                }
                c = c.superclass
            }
            null
        }.getOrNull()
    }

    private fun fmt(v: Float) = String.format(java.util.Locale.US, "%.1f", v)
}
