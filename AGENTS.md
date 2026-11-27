# AGENTS.md

This repository is an Android app (`dev.locationlab`, display name **Liberun**) that shadows the
device's `gps` / `network` / `fused` providers with a generated running-track lap or a pinned point.

## If you are an agent asked to install / configure / verify it

1. Read **`docs/AGENT_RUNBOOK.md`** — it is written to be executed step by step, with expected
   outputs and six acceptance gates (G1–G6).
2. Human-facing explanation lives in **`docs/USER_GUIDE.md`**.

## Hard facts

```
PACKAGE            dev.locationlab
LAUNCHER ACTIVITY  dev.locationlab/.MainActivity
BUILD              ./gradlew :app:assembleDebug
APK                app/build/outputs/apk/debug/app-debug.apk
REQUIRED APPOS     android:mock_location = allow   (+ settings put secure mock_location 1)
MIN SDK            26 ; ABI arm64-v8a / armeabi-v7a (no x86 AMap native lib)
SECRETS            local.properties holds AMAP_API_KEY — never commit it
```

## Non-interactive control (adb)

```bash
# pin the location
adb shell am start -n dev.locationlab/.MainActivity --ez pin true --es pinLatStr 30.3245 --es pinLonStr 120.151
# run a track (speed is km/h; polyline = closed loop)
adb shell am start -n dev.locationlab/.MainActivity --ez run true --es speed 12 --es latsStr "..." --es lonsStr "..."
# stop + remove test providers
adb shell am start -n dev.locationlab/.MainActivity --ez stop true
```

Verify with `adb shell dumpsys location | grep -c "provider \[mock\]"` → `3` while running, `0` after stop.

## Rules

- Always finish with `--ez stop true`; never leave test providers installed.
- Record original `appops` / `settings` values before changing them, and restore afterwards.
- Consult `docs/USER_GUIDE.md` §8 before touching the AMap key: keys are per-package and
  per-signature, so a new user must register their own.
