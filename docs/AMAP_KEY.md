# 申请高德地图 Key（Android 平台）

**每个开发者都必须自己申请。** 高德 Android Key 在创建时就绑定了：

1. **应用包名** —— 本项目是 `dev.locationlab`（写死在 `app/build.gradle.kts` 的 `namespace`/`applicationId`）
2. **签名证书的 SHA-1** —— 每个人电脑上的 debug 证书都不同

所以别人的 Key 拿来用一定会鉴权失败（白屏 / 网格 / 只显示"高德地图"水印），反之亦然。
重新打包正式版（换签名）也要重新申请一个 Key。

---

## 0. 不想申请也能用

地图是本项目唯一的联网功能：**注入、轨迹、计时、定点完全不受影响**。
没有 Key 时，在地图选点界面可以选择 **OpenStreetMap 底图**（无需 Key，但国内加载较慢）。

---

## 1. 注册与实名

1. 打开 <https://lbs.amap.com/> → 右上角「登录/注册」
2. 注册个人开发者账号
3. 控制台 → **账号管理 → 开发者认证**，完成实名（个人：身份证 + 人脸；企业：营业执照）
   - 未实名无法创建 Key

---

## 2. 创建应用 + Key

1. 控制台 → **应用管理 → 我的应用 → 创建新应用**
   - 应用名称：随意，例如 `Liberun`
   - 应用类型：选「出行」或「其他」都可以
2. 在该应用下点 **添加 Key**
   - Key 名称：`Liberun-debug`
   - **服务平台：Android 平台** ← 选错会直接鉴权失败
   - **发布版安全码 SHA1**：见第 3 节
   - **PackageName**：`dev.locationlab`
   - 勾选同意条款 → 提交
3. 列表里会出现一串 32 位十六进制 Key，复制它

> 高德要求填的是 **SHA1**（部分页面写「安全码」）。只填 SHA1，不带冒号、不带 `SHA1:` 前缀。

---

## 3. 取你本机的 SHA-1

### 调试签名（本项目默认用 debug 证书）

```bash
# Windows（Git Bash / PowerShell）
keytool -list -v -keystore "$HOME/.android/debug.keystore" -alias androiddebugkey -storepass android -keypass android | findstr SHA1
# macOS / Linux
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android | grep SHA1
```

输出形如：

```
SHA1: A1:B2:C3:...:9F    →  申请时填 A1B2C3...9F（去掉冒号）
```

`debug.keystore` 不存在时，随便构建一次 App（`./gradlew :app:assembleDebug`）就会生成。
换了电脑 / 重装过 Android Studio 的同学，SHA-1 会变，需要重新申请。

### 正式签名（自己签的 release 包）

```bash
keytool -list -v -keystore your-release.jks -alias your-alias | grep SHA1
```

高德控制台同一个 Key 只能填一个 SHA1；要同时支持 debug 与 release，就**创建两个 Key**，
用构建配置切换（本项目只读 `local.properties` 里的一个 Key，够用即可）。

---

## 4. 写进项目并构建

`local.properties`（**已在 .gitignore 中，不会入库**）：

```properties
sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk
AMAP_API_KEY=你申请的32位Key
```

重新构建安装：

```bash
./gradlew :app:assembleDebug
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
```

`build.gradle.kts` 会把 Key 写进 `BuildConfig.AMAP_CONFIGURED` 与清单的
`com.amap.api.v2.apikey`；未填 Key 时 App 会自动提示「高德地图尚未配置」。

---

## 5. 验证是否生效

正常表现：打开地图选点界面 → 出现「高德开放平台隐私政策」→ 点同意 → **能看到街道与建筑底图**，
状态栏文字变成「高德地图已加载」。

日志侧：

```bash
adb logcat -d | grep -iE 'amap|auth|KEY'
```

---

## 6. 鉴权失败对照表

| 现象 / 日志关键字 | 含义 | 处理 |
|---|---|---|
| `INVALID_USER_SCODE` | 签名 SHA-1 与 Key 不匹配 | 重新取 SHA-1，确认填的是**当前这台机器 build 用的证书** |
| `USERKEY_PLAT_NOMATCH` | Key 的平台选错了（选成了 iOS/Web 服务） | 重新创建 Android 平台 Key |
| `INVALID_USER_KEY` | Key 不存在 / 复制的不是 Key / 刚创建还没生效 | 重新复制；新建 Key 通常 10 分钟内生效 |
| `SERVICE_NOT_AVAILABLE` / 完全白屏 | 网络限制、代理、或域名被拦 | 换普通 Wi-Fi/蜂窝；关闭代理后重试 |
| 只显示"高德地图"水印，无底图 | 鉴权通过但瓦片被拦 | 同上；或改用 OpenStreetMap 底图先验证功能 |
| 地图正常但选点后坐标偏移 | WGS-84 / GCJ-02 混用 | 本项目内部统一 WGS-84，AMap 绘制时用 `CoordinateConverter` 转换，勿手动改 |

---

## 7. 配额与合规提示

- 个人开发者有免费日调用量限制（地图展示类通常足够个人测试）
- Key 属于敏感信息，不要提交到公开仓库（本项目只读 `local.properties`）
- 底图版权归高德，请遵守其服务条款；仅用于个人/内部测试
