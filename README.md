# ShakeFlashlight 摇一摇手电筒

**Hold the phone and flick it quickly 2 times (within 0.5 seconds) to turn the flashlight on; flick 2 times again to turn it off. Works with the screen on or off.**
手持手机在半秒内快速甩动两下打开手电筒，再甩两下关闭。亮屏、黑屏状态下均可使用。

---

## English Documentation

### Features

- Shake detection works with the **screen off** (foreground service + partial wake lock keep the accelerometer active)
- Flashlight controlled via the system `CameraManager.setTorchMode` — **no camera permission required**
- Audible feedback tone on every toggle (higher pitch = on, lower = off), plus a persistent notification showing the current state
- **Auto-off protection**: the flashlight switches itself off 5 minutes after being turned on
- **In-app language selector**: Follow system / Chinese / English
- **Anti-false-trigger design** (WeChat-Shake-style impulse detection): only a fast double-flick (2 times within 0.5s) counts — walking, pockets, single bumps and flips do not trigger it
- Boot auto-restore (requires autostart permission on MIUI)
- Zero third-party dependencies, pure native Kotlin

### How to get an APK (GitHub Actions online build)

No Android development environment needed on your machine:

1. Fork or clone this repository on GitHub
2. Push any commit to `main` — the **Build Debug APK** workflow runs automatically
3. When it finishes (green ✓), open the run page and download `shake-flashlight-debug-apk` under **Artifacts** (unzip to get `app-debug.apk`)
4. Tagged releases (`v*`) are published automatically under **Releases** with the APK attached — permanent download, no expiry

### Install & setup (Xiaomi / Redmi)

1. Copy `app-debug.apk` to the phone and install; allow "unknown sources" when prompted
2. Open the app, tap **Enable shake flashlight**, allow the notification permission
3. Tap **Ignore battery optimization** → Allow
4. **Required on MIUI**: tap **MIUI autostart settings** and allow autostart; also set the app's battery saver policy to **No restrictions** (Settings → Apps → ShakeFlashlight)
5. Use: with screen on or off, flick the phone quickly 2 times within half a second → flashlight on; 2 flicks again → off. The notification has a **Stop** action to disable everything.

### Usage notes & FAQ

| Issue | Fix |
|---|---|
| Nothing happens with screen off | Check autostart allowed and battery policy = No restrictions; on some MIUI versions lock the app in Recents |
| Toggle fails | The camera app may be holding the torch; close it and retry |
| Too sensitive | Raise `eventDelta` (default 2.0) or shrink `windowMs` (default 500ms) in `ShakeDetector.kt` |
| Too hard to trigger | Lower `eventDelta` (try 1.5) or raise `windowMs` (try 700ms), then push to rebuild |
| Change how many flicks | `requiredFlicks` in `ShakeDetector.kt` (default 2) |

### Battery & technical notes

- A foreground service holds a partial wake lock so the accelerometer keeps delivering events with the screen off; expect a small battery cost (roughly 1–3% per hour)
- Detection algorithm (v3.1, WeChat-Shake-style impulse detection): each accelerometer sample's change vs. the previous frame (`|Δx|+|Δy|+|Δz|`) spikes only during a fast flick (typ. 3–16) and stays small for walking, pockets and slow motions (typ. <1); a crossing above the amplitude threshold (2.0) counts as one flick, and 2 flicks within 500ms trigger the toggle; a gravity-orientation guard (>70° sweep between the two flicks) rejects flips. Direction-agnostic like WeChat: any fast double-flick counts
- `minSdk 26` (Android 8.0) / `targetSdk 34`; foreground service type `specialUse`
- Key files: `ShakeDetector.kt` (gesture logic), `TorchController.kt` (torch), `ShakeService.kt` (service + wake lock + auto-off), `MainActivity.kt` (UI + permissions + language), `LocaleHelper.kt` (in-app locale), `BootReceiver.kt` (boot restore)
- The APK is debug-signed and intended for personal use; the app has **no internet permission** and stores no data

---

## 中文文档

### 功能特点

- 黑屏状态下也能检测摇晃（前台服务 + 局部唤醒锁保持传感器工作）
- 手电筒通过系统 `CameraManager.setTorchMode` 控制，**无需任何相机权限**
- 切换成功时播放提示音反馈（开灯/关灯音高不同），通知栏实时显示手电筒状态
- **超时保护**：手电筒点亮超过 5 分钟自动关闭，防止忘关烧屏/耗电
- **应用内语言切换**：跟随系统 / 中文 / English
- **防误触设计**（微信摇一摇同款脉冲检测）：只有半秒内的快速两甩才计数——走路、口袋、单次磕碰、翻转都不会触发
- 开机自动恢复（需系统允许自启动）
- 零第三方依赖，纯原生 Kotlin

### 如何获得 APK（GitHub Actions 在线编译）

本机无需安装任何安卓开发环境：

1. 在 GitHub 上 fork 或克隆本仓库
2. 向 `main` 推送任意提交，**Build Debug APK** 工作流自动运行
3. 编译完成（绿色 ✓）后进入该次运行页面，底部 **Artifacts** 处下载 `shake-flashlight-debug-apk`（解压得到 `app-debug.apk`）
4. 打 `v*` 标签推送后会自动发布 **Release** 并附带 APK，永久可下载

### 手机安装与设置（小米/红米重点）

1. 将 `app-debug.apk` 传到手机点击安装，提示"未知来源"时允许
2. 打开应用 → 点 **「开启摇一摇手电筒」** → 允许通知权限
3. 点 **「忽略电池优化」** → 允许
4. **小米必做**：点 **「小米自启动设置」** 允许自启动；另建议到 设置 → 应用管理 → 本应用 → 省电策略设为**无限制**
5. 使用：亮屏或黑屏下，手持手机半秒内快速甩动两下 → 开手电筒；再甩两下 → 关。通知栏有**停止**按钮可关闭全部功能

### 常见问题

| 问题 | 解决 |
|---|---|
| 黑屏后摇不动 | 检查是否允许自启动、电池策略是否"无限制"；部分 MIUI 版本需在最近任务中给应用上锁 |
| 切换失败 | 手电筒可能正被相机占用，关闭相机后重试 |
| 误触较多 | 调大 `ShakeDetector.kt` 中 `eventDelta`（默认 2.0）或调小 `windowMs`（默认 500ms） |
| 甩动没反应 | 调小 `eventDelta`（可试 1.5）或调大 `windowMs`（可试 700ms），改后重新 push 编译 |
| 想改甩几下触发 | `ShakeDetector.kt` 中 `requiredFlicks`（默认 2） |

### 电池消耗与技术说明

- 为在黑屏下持续监听加速度计，应用持有局部唤醒锁；实测一般每小时增加约 1~3% 电量，不需要时点通知栏"停止"
- 检测算法（v3.1，微信摇一摇同款脉冲检测）：每帧加速度相对上一帧的变化量 `|Δx|+|Δy|+|Δz|` 只有在快速甩动时才会瞬间冲高（典型 3~16），走路、口袋、慢速动作都很小（典型 <1）；超过幅度门槛（2.0）记为一下，半秒（500ms）内凑满两下即触发；两下之间重力方向扫过 >70° 判为翻转予以拒绝。与方向无关（同微信），任何方向的快速两甩都算
- `minSdk 26`（Android 8.0）/ `targetSdk 34`；前台服务类型 `specialUse`
- 关键文件：`ShakeDetector.kt`（手势逻辑）、`TorchController.kt`（手电筒）、`ShakeService.kt`（服务+唤醒锁+自动关）、`MainActivity.kt`（界面+权限+语言）、`LocaleHelper.kt`（应用内语言）、`BootReceiver.kt`（开机恢复）
- APK 为 debug 签名、供个人使用；应用**无网络权限**、不存储任何数据