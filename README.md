# ShakeFlashlight 摇一摇手电筒

**Hold the phone upright and flick it left-right 2 times quickly (within 0.5 seconds) to turn the flashlight on; flick 2 times again to turn it off. Works with the screen on or off.**
竖屏持机，手腕在半秒内快速左右切动两下打开手电筒，再切两下关闭。亮屏、黑屏状态下均可使用。

https://github.com/user-attachments/assets/b6bc0f26-660c-427c-9740-8c413f0ff599

---

## English Documentation

### Features

- Shake detection works with the **screen off** (foreground service + partial wake lock keep the accelerometer active)
- Flashlight controlled via the system `CameraManager.setTorchMode` — **no camera permission required**
- Audible feedback tone on every toggle (higher pitch = on, lower = off), plus a persistent notification showing the current state
- **Auto-off protection**: the flashlight switches itself off 5 minutes after being turned on
- **In-app language selector**: Follow system / Chinese / English
- **Anti-false-trigger design** (X-axis pulse + direction-dominance detection): only a fast left-right double-cut counts — tapping a table, walking, up-down cuts, handling the phone and flips do not trigger it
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
5. Use: hold the phone upright (portrait). With screen on or off, flick left-right 2 times quickly within half a second → flashlight on; 2 flicks again → off. The notification has a **Stop** action to disable everything.

### Usage notes & FAQ

| Issue | Fix |
|---|---|
| Nothing happens with screen off | Check autostart allowed and battery policy = No restrictions; on some MIUI versions lock the app in Recents |
| Toggle fails | The camera app may be holding the torch; close it and retry |
| Too sensitive | Raise `pulseThreshold` (default 18.0) / `pulseMinMs` (default 50ms) / `directionRatio` (default 0.6), or shrink `windowMs` (default 500ms) in `ShakeDetector.kt` |
| Too hard to trigger | Lower `pulseThreshold` (try 14.0), relax `pulseMinMs` (try 30ms) / `directionRatio` (try 0.4), or raise `windowMs` (try 700ms), then push to rebuild |
| Change how many cuts | `requiredBeats` in `ShakeDetector.kt` (default 3 = a fast left-right double-cut) |

### Battery & technical notes

- A foreground service holds a partial wake lock so the accelerometer keeps delivering events with the screen off; expect a small battery cost (roughly 1–3% per hour)
- Detection algorithm (v3.7, wrist left-right-cut detector): watches the left-right axis (device X) linear-acceleration pulses (`lx = x − gravity`). A counted pulse must exceed 18.0 m/s² (≈1.8g) AND last ≥50ms — real cuts push with sustained force for 80~200ms, while pocket-edge bumps and impacts are single-frame spikes that fail the duration filter; each stroke of a cut produces two pulses (push out + brake back), so a fast left-right double-cut yields 3 alternating beats within a 500ms window; a direction-dominance check (X-axis energy ≥60% of Y+Z combined) rejects up-down cuts and wrist-twist motions; table taps are vertical impulses (no X pulses), and a >70° orientation sweep between beats rejects flips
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
- **防误触设计**（X 轴脉冲 + 方向能量优势检测）：只有快速的左右切动两下才计数——敲台面、走路、上下切动、口袋、拿放手机、翻转都不会触发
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
5. 使用：竖屏持机，亮屏或黑屏下手腕在半秒内快速左右切动两下 → 开手电筒；再切两下 → 关。通知栏有**停止**按钮可关闭全部功能

### 常见问题

| 问题 | 解决 |
|---|---|
| 黑屏后摇不动 | 检查是否允许自启动、电池策略是否"无限制"；部分 MIUI 版本需在最近任务中给应用上锁 |
| 切换失败 | 手电筒可能正被相机占用，关闭相机后重试 |
| 误触较多 | 调大 `ShakeDetector.kt` 中 `pulseThreshold`（默认 18.0）/ `pulseMinMs`（默认 50ms）/ `directionRatio`（默认 0.6），或调小 `windowMs`（默认 500ms） |
| 切动没反应 | 调小 `pulseThreshold`（可试 14.0）、放宽 `pulseMinMs`（可试 30ms）/ `directionRatio`（可试 0.4），或调大 `windowMs`（可试 700ms），改后重新 push 编译 |
| 想改切几下触发 | `ShakeDetector.kt` 中 `requiredBeats`（默认 3 = 左右切两下） |

### 电池消耗与技术说明

- 为在黑屏下持续监听加速度计，应用持有局部唤醒锁；实测一般每小时增加约 1~3% 电量，不需要时点通知栏"停止"
- 检测算法（v3.7，手腕左右切动专用）：看左右轴（设备 X）的线性加速度脉冲（lx = x − 重力分量）。计拍的脉冲必须同时满足：幅度超过 18.0 m/s²（约 1.8g）**且**持续 ≥50ms——真实切动是持续发力 80~200ms，而袋口磕碰、撞击类误触是单帧尖峰，被时长过滤挡掉。切动一下包含两个脉冲（甩出去 + 刹车回），左右切两下在 500ms 窗口内产生 3 个交替拍即触发；触发前做方向能量优势校验（X 轴能量 ≥ Y+Z 合计的 60%），上下切动和带手腕转动的动作被拒绝。敲台面是垂直冲量、X 轴无脉冲；拍与拍之间朝向扫过 >70° 判为翻转拒绝
- `minSdk 26`（Android 8.0）/ `targetSdk 34`；前台服务类型 `specialUse`
- 关键文件：`ShakeDetector.kt`（手势逻辑）、`TorchController.kt`（手电筒）、`ShakeService.kt`（服务+唤醒锁+自动关）、`MainActivity.kt`（界面+权限+语言）、`LocaleHelper.kt`（应用内语言）、`BootReceiver.kt`（开机恢复）
- APK 为 debug 签名、供个人使用；应用**无网络权限**、不存储任何数据
