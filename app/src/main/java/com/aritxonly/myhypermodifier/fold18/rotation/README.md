# fold18/rotation — Mi Duo semi-auto (no face)

Ported from HyperPlus SEMI path for Xiaomi 18 Fold SystemUI.

## Modes

| Mode | Behavior |
|------|----------|
| `SEMI` | Tilt → settle debounce → bottom-right hint → tap writes `USER_ROTATION` (accel locked to 0) |
| `AUTO_ON` | Force `ACCELEROMETER_ROTATION=1`; no hint |
| `AUTO_OFF` | Force `ACCELEROMETER_ROTATION=0`; no hint |
| exempt package | No intervention |

Resolver: **exempt → per-app → global** (`ModeResolver` + `FoldPrefsHolder`).

## Known gaps vs HyperPlus

- **No face / CameraX / ML Kit / AdaptiveEngine** by design.
- Hint sizing is fixed ~56dp (no `HintSizePolicy` / inner-outer fold scaling).
- Display rotation uses `Display.DEFAULT_DISPLAY` (no `ActiveDisplay` / `ScreenForm`).
- No HyperOS per-display `accelerometer_rotation_{inner,outer}` / `user_rotation_*` slot sync.
- No semi readback Toast / “rotation failed” UX.
- No QS tile (`RotateTileService`).
- Gyro + TYPE_27 + gravity trigger retained; face-sign gravity ruler omitted.

## Log tag

`MiDuoRotate`
