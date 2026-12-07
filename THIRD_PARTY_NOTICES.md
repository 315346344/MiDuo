# Third-party notices — Mi Duo

Mi Duo (`com.insis.miduo.fold18`) is a derived LSPosed module. The **combined work is distributed under AGPL-3.0** (see `LICENSE`) because HyperPlus contributions are AGPL-3.0; MIDUO’s GPL-3.0 base is compatible under the stricter Affero terms for network/corresponding-source obligations that AGPL adds.

This file records provenance and attribution. Bundled license texts live under `app/src/main/assets/licenses/` where noted.

---

## MIDUO (GPL-3.0)

Template, soft-glass bottom navigation adapters, desktop / camera / wallpaper HyperGlassFOLD integration path, settings shell, and related packaging conventions come from
[MIDUO-Complete-the-plan](https://github.com/wuchen170/MIDUO-Complete-the-plan) (GPL-3.0).

Copyright and authorship remain with the MIDUO / HyperGlassFOLD upstream authors for those portions. Mi Duo rebrands `applicationId` / display name and continues under AGPL-3.0 for the merged tree.

Upstream glass desktop/camera/wallpaper lineage also references
[HyperGlassFOLD](https://github.com/wuchen710/HyperGlassFOLD) (GPL-3.0).

---

## HyperPlus (AGPL-3.0)

Semi-automatic rotation (SEMI path, no face / CameraX) and light-fold → split-screen SystemUI hooks are **ported** from
[HyperPlus](https://github.com/213DEE/HyperPlus) (AGPL-3.0) into `com.aritxonly.myhypermodifier.fold18.rotation` / `.split`.

Not ported (out of scope for Mi Duo): face rotation, QS tile, DPI / 8-pane stage UI, thermal override settings.

Copyright (c) HyperPlus authors; see HyperPlus `LICENSE`. Mi Duo keeps corresponding source for the ported files in this repository.

---

## HyperModifier (GPL-3.0)

Floating soft-glass navigation runtime, module settings store / remote-pref bridge, and per-app host hooks are based on
[HyperModifier](https://github.com/AritxOnly/HyperModifier) (GPL-3.0). Sources under `com.aritxonly.myhypermodifier` (runtime, settings, ui, systemui, etc.) were restored / retained from that lineage via the MIDUO template.

---

## Deadliner soft-glass navigation (MIT)

The maintained `com.aritxonly.deadliner` material / navigation fork is synchronized for bottom navigation with local Deadliner revision `5499df09383e84a120e19bd0c629c6e6ffa7ef0d`.
Copyright (c) 2024 Aritx Zhou, MIT License, included in
`app/src/main/assets/licenses/Deadliner-MIT.txt`. Source paths, local integration changes
and the runtime conventions are described in `docs/ARCHITECTURE.md`.

The optional official material dependency closure is vendored under
`third_party/miuix-glass`, from MIUIX PR 423 commit
`ec4c96963abf206ab2f2b0253a5efca71ba28043`, Apache-2.0. Copyright headers,
upstream hashes, and license are retained. The license is also included in
`app/src/main/assets/licenses/miuix-glass-Apache-2.0.txt`.

---

## Google Material Symbols (Apache-2.0)

The `ic_home_*.xml` vectors in `app/src/main/res/drawable` are adapted from
[Google Material Symbols Rounded](https://github.com/google/material-design-icons/tree/master/symbols/android)
with Fill enabled. The vectors are licensed under the
[Apache License 2.0](https://github.com/google/material-design-icons/blob/master/LICENSE).
Their theme tint was removed so the home screen can render them in white on colored backgrounds.

---

## HyperOS4SwipeGate (MIT) — runtime broadcast ABI reference

The native desktop clock settings carrier references the HyperOS Runtime broadcast ABI
verified by [HyperOS4SwipeGate](https://github.com/PzHown/HyperOS4SwipeGate),
Copyright (c) 2026 PzHown, MIT License. The MIT license text is bundled in
`app/src/main/assets/licenses/HyperOS4SwipeGate-MIT.txt`. The clock Hook and
formatting profile are independently implemented for this project's target device.

---

## AndroidLiquidGlass shader design reference (Apache-2.0)

The self-developed soft-glass pipeline references shader design from
[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass),
licensed under Apache-2.0. This attribution describes a design reference;
our material recipes, sampling adapters and host integrations are maintained locally.
The Apache-2.0 license text is bundled in
`app/src/main/assets/licenses/AndroidLiquidGlass-Apache-2.0.txt`.

---

## Native libraries

`app/src/main/jniLibs/arm64-v8a/libhgshim.so` is intended to be built from `jni/shim.c` in this repository
(build instructions in `jni/README.md`). After the `applicationId` rename to `com.insis.miduo.fold18`,
the C source needle was updated; **the checked-in `.so` may still embed the old `duo18.plan` string until NDK rebuild**. Desktop glass can fail silently until then.

`app/src/main/jniLibs/arm64-v8a/libhyperglass.so` is a **prebuilt payload from upstream
HyperGlassFOLD**; its source is not included here. If you redistribute this repository,
verify upstream license / source availability first, or remove that library and the
`native_init.list` entry from your release. See `docs/PUBLISHING.md`.
