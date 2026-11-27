# Liberun — Agent Runbook (install / configure / verify)

Audience: an autonomous agent (or a human following commands verbatim) that must install Liberun,
configure mock-location permission, run a deterministic injection test, verify it, and clean up.

Everything below is non-interactive except the two UI-gated steps marked **[HUMAN]** (map privacy
consent and, on some ROMs, the USB-debugging authorization dialog).

---

## 0. Facts you need

```
PACKAGE            dev.locationlab
LAUNCHER ACTIVITY  dev.locationlab/.MainActivity
SERVICE            dev.locationlab/.TrackInjectService   (not exported; start via the activity intent)
MIN SDK            26 (Android 8.0+)
ABI                arm64-v8a, armeabi-v7a  (x86 emulators cannot load the AMap native lib)
PROVIDERS SHADOWED gps, network, fused
```

Built-in adb entry points (all handled by `MainActivity.handleInjectIntent`):

| Intent extra | Meaning |
|---|---|
| `--ez run true --es latsStr "lat1,lat2,..." --es lonsStr "lon1,..." --es speed 9.23` | start track injection (speed is **km/h**) |
| `--ez pin true --es pinLatStr 30.3245 --es pinLonStr 120.151 --ez pin true` | open pin screen + pin the location at that coordinate |
| `--ez stop true` | stop injection and remove the test providers |
| `--ez pin true` | open the pin screen (without pinning) |

Note: `am` on Android 12 has **no `--ed`** (double extras). Use `--es` string extras.

---

## 1. Build (skip if you only have an APK)

```bash
# prerequisites: JDK 17/21, Android SDK Platform 35, Build Tools 35.0.0
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
# optional map key; without it the app still injects, only the map tiles fail
[ -n "$AMAP_API_KEY" ] && printf 'AMAP_API_KEY=%s\n' "$AMAP_API_KEY" >> local.properties

./gradlew :app:assembleDebug          # add --offline if deps are already cached
APK=app/build/outputs/apk/debug/app-debug.apk
```

Gate G1 — the APK exists and declares the right package:

```bash
$ANDROID_HOME/build-tools/35.0.0/aapt2 dump badging "$APK" | head -1
# expect: package: name='dev.locationlab' ... minSdkVersion:'26'
```

---

## 2. Install

```bash
adb install -r -t "$APK"          # expect: Success
adb shell dumpsys package dev.locationlab | grep -E 'versionName|lastUpdateTime'
```

Gate G2 — package present.

---

## 3. Configure mock location (no UI needed)

```bash
adb shell pm grant dev.locationlab android.permission.ACCESS_FINE_LOCATION
adb shell pm grant dev.locationlab android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant dev.locationlab android.permission.POST_NOTIFICATIONS     # API 33+
adb shell appops set dev.locationlab android:mock_location allow
adb shell settings put secure mock_location 1
adb shell cmd deviceidle whitelist +dev.locationlab                          # battery whitelist
adb shell appops set dev.locationlab RUN_IN_BACKGROUND allow
```

Gate G3 — AppOps says `allow`:

```bash
adb shell appops get dev.locationlab android:mock_location
# expect: android:mock_location: allow
```

On Huawei/EMUI the same effect is what "开发者选项 → 选择模拟位置信息应用" writes; the appops command
above is equivalent and survives reboots.

---

## 4. Deterministic verification (no map, no taps)

### 4.1 Pin mode — the cheapest end-to-end check

```bash
echo clear > /dev/null
adb logcat -c
adb shell am start -n dev.locationlab/.MainActivity \
  --ez pin true --es pinLatStr 30.324500 --es pinLonStr 120.151000
sleep 5
adb shell dumpsys location 2>&1 | grep -cE 'provider \[mock\]'
# expect: 3
```

Read back what the system now hands to apps:

```bash
adb shell dumpsys location 2>&1 | sed -n '/^    gps provider/,+4p'
# expect a line containing:  mock {Bundle[{satellites=9, maxCn0=25, meanCn0=16}]}
# AND `enabled=true`
```

Gate G4 — the coordinate is frozen (two samples, 6 s apart, same value):

```bash
adb shell uiautomator dump /sdcard/u.xml >/dev/null && adb shell cat /sdcard/u.xml \
  | grep -o '30\.[0-9]*, 120\.[0-9]*' | head -1
sleep 6
adb shell uiautomator dump /sdcard/u.xml >/dev/null && adb shell cat /sdcard/u.xml \
  | grep -o '30\.[0-9]*, 120\.[0-9]*' | head -1
# both lines identical  →  pin works
# the on-screen clock (00:00:xx) must increase
```

### 4.2 Track mode — verify the lap engine

```bash
# 9 points around a 400 m stadium is enough; any closed polyline works
LATS='22.540000,22.540300,22.540600,22.541000,22.541300,22.541000,22.540600,22.540300,22.540000'
LONS='114.050000,114.049700,114.049500,114.050000,114.050500,114.051000,114.051200,114.051000,114.050000'
adb shell am start -n dev.locationlab/.MainActivity \
  --ez run true --es speed 12 --es latsStr "$LATS" --es lonsStr "$LONS"
sleep 6
adb logcat -d -s LocationLabInject:* | tail -3
# expect: start gps:OK network:OK fused:OK lap=<metres> pin=false
adb shell dumpsys notification --noredact 2>&1 | grep -E 'android.title=|android.text=' | grep -E '米|配速'
# expect: "… 米 · N 圈" and "配速 5'00"" (12 km/h → 5:00 /km)
```

Gate G5 — bearing follows motion (three samples ~10 s apart, values change):

```bash
for i in 1 2 3; do adb shell dumpsys location 2>&1 \
  | grep -A3 '^    gps provider' | grep -o 'vel=[0-9.]* bear=[0-9.]*'; sleep 10; done
```

### 4.3 Stop and prove cleanup

```bash
adb shell am start -n dev.locationlab/.MainActivity --ez stop true
sleep 3
adb shell dumpsys location 2>&1 | grep -cE 'provider \[mock\]'
# expect: 0
adb logcat -d -s LocationLabInject:* | tail -1
# expect: stop gps:已移除 network:已移除 fused:已移除
```

Gate G6 — no residue, no crash:

```bash
adb logcat -d -b crash | tail -20        # expect empty
```

---

## 5. Visual verification (optional, needs a human or input injection)

```bash
adb shell am start -n dev.locationlab/.MainActivity          # main screen
adb shell screencap -p /sdcard/s1.png && adb pull /sdcard/s1.png
```

Map flows need one consent tap the first time: `dumpsys window` shows the dialog, then

```bash
adb shell uiautomator dump /sdcard/u.xml && adb shell cat /sdcard/u.xml   # find bounds of 同意并加载高德地图
adb shell input tap <cx> <cy>
```

Acceptance for the run screen: stats card shows 公里/时长/配速, the map shows a faint planned track
plus a **thick** travelled trail, the arrow rotates along the curve, and the round button reads 结束.

If the phone screen is off, `mCurrentFocus` is `null` and screenshots are black — wake it first:

```bash
adb shell input keyevent KEYCODE_WAKEUP
```

---

## 6. Acceptance checklist

| Gate | Check | Pass criterion |
|---|---|---|
| G1 | `aapt2 dump badging` | `package name='dev.locationlab'`, `minSdkVersion:'26'` |
| G2 | `dumpsys package` | versionName present, `lastUpdateTime` is now |
| G3 | `appops get … mock_location` | `allow` |
| G4 | pin mode | 3 mock providers, coordinate frozen, clock increases |
| G5 | track mode | 3 mock providers, `lap≈` printed, notification shows 米/圈 + 配速, bearing changes |
| G6 | stop | 0 mock providers, providers removed in log, crash buffer empty |

All six green → installation is complete and injection works on this device.

---

## 7. Troubleshooting matrix

| Symptom | Diagnosis command | Fix |
|---|---|---|
| `install ... INSTALL_FAILED_ABORTED: User rejected permissions` | — | the ROM asked for confirmation on screen; retry `adb install` and tap allow |
| `am start` → `Unknown option: --ed` | `adb shell am` | use `--es` string extras (this runbook already does) |
| 0 mock providers after start | `adb logcat -d -s LocationLabInject:*` | see the printed per-provider error: `SecurityException` → G3 not done; `跑道点不足` → extras empty |
| `测试源已存在，请检查上次清理状态` in UI | `adb shell dumpsys location \| grep 'provider \['` | a stale test provider survived; reboot, or toggle the mock-location app once |
| Mock providers disappear after a while | `adb shell dumpsys notification \| grep 停顿` | battery/background not configured → section 3 + launcher "手动管理" + lock task |
| Map blank / grid only | `adb logcat -d \| grep -i amap` | AMap key missing or bound to a different package/signature; see USER_GUIDE §8 |
| Screen black in screenshots | `adb shell dumpsys window \| grep mCurrentFocus` → `null` | `input keyevent KEYCODE_WAKEUP`, unlock |
| App killed by system | `adb shell pidof dev.locationlab` empty | restart with the same intent; the service resumes the saved track (mileage restarts at 0) |

---

## 8. Cleanup / rollback

```bash
adb shell am start -n dev.locationlab/.MainActivity --ez stop true
adb shell appops set dev.locationlab android:mock_location default
adb shell settings put secure mock_location 0
adb shell appops set dev.locationlab RUN_IN_BACKGROUND default
adb shell cmd deviceidle whitelist -dev.locationlab
adb uninstall dev.locationlab
```

Verify the device is back to real GPS:

```bash
adb shell dumpsys location 2>&1 | grep -cE 'provider \[mock\]'    # 0
```

---

## 9. Notes for the agent

- **Do not** start injection and leave it running: always finish with `--ez stop true` and check G6.
- The service, appops and preferences are global device state. If you are not on a throw-away test
  device, record the original state before section 3:
  ```bash
  adb shell appops get dev.locationlab android:mock_location
  adb shell settings get secure mock_location
  adb shell appops query-op android:mock_location allow
  ```
- `local.properties` holds the AMap key and must never be committed.
- Track injection publishes at 500 ms; expect `vel` ≈ `speed/3.6` and `bear` to change when the path
  bends. A frozen `bear` is normal in pin mode (0°).
- Long `--es latsStr` values are fine, but very long shell commands can be truncated by some ADB
  front-ends: keep the polyline under ~40 points for automated tests, or drive the UI instead.
