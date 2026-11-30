# AGENTS.md

本仓库是一个 Android 应用（包名 `dev.locationlab`，显示名 **Liberun**）：
把 `gps` / `network` / `fused` 三个定位源顶替成"一条跑圈轨迹"或"一个固定坐标"。

## 如果你是 agent，被要求部署 / 配置 / 验证

按顺序读：

1. **`docs/AGENT_RUNBOOK.md`** — 可直接执行的步骤：前置检查 → 状态快照 → 安装 → 配置 →
   验证（门禁 G1–G6）→ 还原。含错误矩阵与一键脚本（bash / PowerShell）。
2. **`docs/HARMONYOS_SETUP.md`** — 目标是华为/鸿蒙设备时必读（纯净模式、应用启动管理、任务加锁）。
3. **`docs/AMAP_KEY.md`** — 需要地图时才读；高德 Key 每人必须自己申请（绑定包名 + 签名 SHA-1）。

人类向说明：`docs/USER_GUIDE.md`。历史实测数据：`docs/LONGTEST.md`。

## 硬事实

```
PACKAGE            dev.locationlab
LAUNCHER ACTIVITY  dev.locationlab/.MainActivity
SERVICE            dev.locationlab/.TrackInjectService （未导出，通过 Activity intent 启动）
BUILD              ./gradlew :app:assembleDebug
APK                app/build/outputs/apk/debug/app-debug.apk
REQUIRED APPOS     android:mock_location = allow  (+ settings put secure mock_location 1)
MIN SDK            26 ; ABI arm64-v8a / armeabi-v7a（高德无 x86 .so）
SECRETS            local.properties 存 AMAP_API_KEY —— 绝不入库
PROVIDERS          顶替 gps / network / fused
```

## 非交互控制面（adb）

```bash
# 定点（坐标 + 计时）
adb shell am start -n dev.locationlab/.MainActivity --ez pin true --es pinLatStr 22.54 --es pinLonStr 114.05

# 跑圈（speed 单位 km/h，latsStr/lonsStr 为闭合折线）
adb shell am start -n dev.locationlab/.MainActivity --ez run true --es speed 12 \
  --es latsStr "22.5397,22.5399,22.5407,22.5405,22.5397" --es lonsStr "114.0497,114.0506,114.0506,114.0494,114.0497"

# 停止并清理
adb shell am start -n dev.locationlab/.MainActivity --ez stop true
```

校验：

```bash
adb shell dumpsys location | grep -c "provider \[mock\]"     # 运行中 3 / 停止后 0
adb shell logcat -d -s LocationLabInject:I | tail -3         # start ... gps:OK ... / stop ... 已移除
```

## 规则

- **必须**以 `--ez stop true` 结束，并确认 `mock provider = 0`
- 改全局状态（appops / settings / 电池白名单）前先快照原值，结束按 RUNBOOK §7 还原
- 不要在用户主力机上长时间保持注入；验证完立刻停
- 目标的"接收端自己判 mock"不在本仓库范围内；本项目只保证系统层定位
- 不要提交 `local.properties`、签名文件、`build/`
