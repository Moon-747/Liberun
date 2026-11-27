# Liberun

A small Android app that replays a **running-track laps** as the device's location, built on the
Android test-provider APIs (`gps` / `network` / `fused`), with an AMap picker to fit a real track
from two curve centres.

一个把「跑圈轨迹」当作本机定位的 Android 小工具：在高德地图上点两个弯道弯心，拟合出约 400 米的
闭合跑道，然后持续顶替 `gps` / `network` / `fused` 三个定位源，并提供一个计圈运行页。

> 仅用于自有设备的定位能力测试。注入期间本机所有 App 读到的定位都会改变，停止后自动清理测试源。

## 文档

| 文档 | 给谁看 |
|---|---|
| [`docs/USER_GUIDE.md`](docs/USER_GUIDE.md) | 用户：安装、首次配置、跑圈/定点用法、参数校准、FAQ、高德 Key 申请 |
| [`docs/AGENT_RUNBOOK.md`](docs/AGENT_RUNBOOK.md) | 自动化 agent：带预期输出的安装/配置/验证步骤与 6 个验收门（G1–G6） |
| [`AGENTS.md`](AGENTS.md) | agent 入口：项目事实与 adb 控制方式 |

## 系统要求

```
Android 8.0+ (API 26) · arm64-v8a / armeabi-v7a · 非纯血鸿蒙(NEXT)
```

高德 Android Key 绑定「包名 + 签名 SHA-1」，**每个开发者必须自己申请**（见 USER_GUIDE §8）；
不申请也能测注入，地图可退化为 OpenStreetMap 底图。

## 功能

- **弯心拟合**：点两个弯道圆心 → 生成两直道 + 两弯道的闭环；单圈长度、半径、直道、弯道形状都可覆盖
- **真实感轨迹**：横向摆动（±0.7 m）+ 双频配速波动（±5.5%），箭头朝向按实际位移方向计算
- **顶替系统定位源**：`gps` / `network` / `fused`，并写入 `satellites` / `maxCn0` / `meanCn0` / `speed` / `bearing`
- **计圈页**：公里数 / 时长 / 平均配速 + 实时高德地图（轨迹 + 位置箭头）+ 圆形结束键
- **后台稳定**：前台服务 + 唤醒锁 + 报警看门狗 + `START_STICKY`，进程被杀后按上次跑道自动续跑
- **自愈清理**：建源前先清理残留测试源，停止时无条件移除三个 provider
- **液态玻璃 UI**：Compose + Haze 背景模糊，玻璃只用于顶栏，内容层保持不透明卡片

## 构建

```bash
# JDK 21 + Android SDK 35 + Build Tools 35.0.0
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
echo "AMAP_API_KEY=your_amap_key" >> local.properties   # 高德 Key 需绑定本包名与签名 SHA-1
./gradlew :app:assembleDebug
```

`local.properties` 不入库（含 Key）。

## 运行前提

1. 开发者选项 → 选择模拟位置信息应用 → Liberun
2. 授予精确位置权限
3. 建议加入电池优化白名单，并在应用启动管理里设为「手动管理」

## 结构

```
app/src/main/java/dev/locationlab/
  MainActivity.kt            单页入口
  TrackInjectScreen.kt       主界面：选弯心 / 参数 / 开始计圈
  RunScreen.kt               计圈页：统计 + 实时地图 + 结束
  GuideScreen.kt             使用说明
  StandardTrack.kt           两弯心 → 闭环拟合
  CampusRun.kt               折线闭环与按弧长取点
  TrackInject.kt             前台服务：顶替三源、配速波动、自愈清理
  InjectWatchdogReceiver.kt  看门狗
  MapPicker.kt / AmapPanel.kt  高德选点与绘制
  Glass.kt                   液态玻璃组件
```

## License

Private project, no license granted.
