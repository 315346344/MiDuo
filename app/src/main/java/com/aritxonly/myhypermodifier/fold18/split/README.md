# fold18/split — Mi Duo light-fold split

Port of HyperPlus light-fold → split for Xiaomi 18 Fold SystemUI.

## Behavior

When `split.light_fold_enabled` is true (and DeviceGate already passed):

1. `TYPE_HINGE_ANGLE` samples feed [FoldJudge] (same thresholds as HyperPlus `SplitThresholds.DEFAULT`).
2. On light-fold rebound → invoke MIUI SoSc / MultipleSplit APIs:
   - Fullscreen → `SoScSplitScreenController.splitPrimaryTask(pos, taskId)`
   - Already split → `MultipleSplitRootTaskOrganizer.dockMultipleSplitTasks(Bundle)`
3. `split.current_app_side` `LEFT`→pos `0`, `RIGHT`→pos `1` (HyperPlus mapping).
4. Foreground package in `split.exempt_packages` → no split (no latch).

Prefs: [FoldPrefsHolder] / `modifier_settings` keys under `split.*`.

## Entry

[FoldSystemUiEntry] starts [SplitHost] alongside [RotationHost] after the 18 Fold gate.

## Known gaps vs HyperPlus

- **No Split settings UI** (Task 9) — enable via prefs / future page only.
- **No thermal override hooks** (`MultiTaskingTemperatureObserver` / high-temp exit) — system defaults remain.
- **No 8-pane stage-limit raise** (`SplitStageLimit` / `SplitStageGate`) — reads system `miui_multiple_split_resolved_max_stages` for the append cap only.
- **No adb observe mode** (`Settings.Global` 0/1/2) — boolean `split.light_fold_enabled` only.
- **No AppToast / EngineText / BootReport / PrefsBridge bus** — Toast for limit/dock-wait only; diagnostics via logcat.
- **No FoldJudge JVM unit tests** in this module yet (logic copied from HyperPlus).
- **Capture timing**: hooks may miss early ctor; runtime `ShellTaskOrganizer` hooks are the primary path (same as HyperPlus).

## Log tag

`MiDuoSplit`

## Device test note

Needs Xiaomi 18 Fold + LSPosed + SystemUI scope: toggle `split.light_fold_enabled`, light-fold while non-exempt app focused, confirm pane + side; exempt package should no-op; disable switch → no split.
