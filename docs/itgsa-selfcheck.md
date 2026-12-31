# ITGSA 金标能力自查（AstrLocal）

> 状态：内部自查基线，不是联盟认证结论
> 参考 cadroid / CA-Reforged 的 `docs/itgsa/`（compliance-matrix / open-capabilities）
> 基线：targetSdk 37 · compileSdk 37 · minSdk 26

状态：✅ 已落实　🟡 部分/待验证　⚪ 未开始　➖ 不适用　🔴 风险
验证列：「设备 · 日期」= 真机验证过；「—」= 仅编译 / 静态检查，还没上真机。

## 开放能力

| 能力 | 状态 | 说明 / 证据 | 验证设备 / 日期 |
| --- | --- | --- | --- |
| 公平运行内存 | ✅ | `core/FairMemoryAdapter.kt` + `docs/fair-memory.md`；TRIM/KILL 广播 + 落盘 | OPPO PERM10 · 2026-12-28（adb 扁平广播 TRIM/KILL；Binder 回执段需厂商系统，未测） |
| 预测性返回 | 🟡 | `AndroidManifest` 的 `enableOnBackInvokedCallback` + `AppRoot.kt` 的 `PredictiveBackHandler`（跟手缩放/淡出、抽屉右滑） | —（仅编译通过，未真机试手势） |
| 安全粘贴控件 | ⚪ | 代码里没有剪贴板**读取**（只有 `rememberClipText()` 复制）；输入框粘贴走 Compose 默认；未引入 `SecurityPasteView.aar` | — |
| 4D 震感 | ⚪ | 全项目无 `Vibrator` / `Haptic` 调用（cadroid 口径：可选，不做） | — |
| 碰一碰分享 | ⚪ | 无分享场景 | — |
| 一镜到底 / 无缝动画 | ➖ | 单 Activity + Compose 内 `screen` 状态切页，没有 Activity 转场 | — |
| 大屏 / 折叠屏 | 🟡 | 不锁方向、`configChanges` 含 orientation/screenSize/screenLayout/smallestScreenSize；AppRoot 用 `BoxWithConstraints` 看窗口宽度：**≥ 600dp 时侧栏常驻（Row 布局）、内容限宽 860dp 居中、隐藏菜单按钮与抽屉**；< 600dp 维持原抽屉。待真机/平板/折叠回归 | —（未真机：手机 adb 离线，无平板/折叠设备） |
| 沉浸式 edge-to-edge | ✅ | `enableEdgeToEdge()` + `safeDrawingPadding()`（Android 15 强制 edge-to-edge 也满足） | —（代码沿用，未单独截图） |
| 照片视频选择器 | 🟡 | 3 处选图已换 `ActivityResultContracts.PickVisualMedia(ImageOnly)`：`ChatScreen`、`SettingsExtra`（背景图）、`StickerScreen`；不支持系统 Photo Picker 的旧系统由 activity 自动回退 `ACTION_OPEN_DOCUMENT`；不依赖存储权限 | —（仅编译通过，未真机点选） |

## 16KB Page Size

| 检查 | 结果 |
| --- | --- |
| APK zip 16KB 对齐 | ✅ `zipalign -c -P 16 4 app-debug.apk` → rc=0 |
| arm64-v8a LOAD 对齐 | ✅ 全量扫描 120 个 .so（含 Chaquopy Python 扩展）：arm64 18+12 全 ≥ 0x4000 |
| x86_64 LOAD 对齐 | 🟡 17/18：`libcloudflared.so` 仅 0x1000（官方 cloudflared x86_64 二进制） |
| 32 位 ABI | armeabi-v7a/x86：自己编的 `libastrl.so` 已通过 CMake `max-page-size=16384` 对齐；剩 proot 套件 4 个 + ML Kit 2 个 + Chaquopy 2 个 + cloudflared x86 仍 0x1000（第三方预编译，改不了）；16KB 设备不跑 32 位 |
| 扫描记录 | `docs/evidence/16kb-so-scan-20261229.txt` |

> 2026-12-28：`text-recognition-chinese` 16.0.0 → **16.0.1**（会带 `text-recognition-bundled-common` 17.0.0），
> `libmlkit_google_ocr_pipeline.so` 的 LOAD 对齐从 0x1000 变成 0x4000，问题已解。

## 兼容性 / 安全 / 权限

- ABI：四 ABI（arm64-v8a / armeabi-v7a / x86_64 / x86）；2.1.0 起 Release 发 arm64-v8a。
- 权限（Manifest）：`INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE`、`WAKE_LOCK`、
  `RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS`、`FOREGROUND_SERVICE`、
  `FOREGROUND_SERVICE_DATA_SYNC`、`FOREGROUND_SERVICE_SPECIAL_USE`、`QUERY_ALL_PACKAGES`（侧载，
  带 `tools:ignore` 与说明）、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`REQUEST_INSTALL_PACKAGES`、
  `com.termux.permission.RUN_COMMAND`
- 导出组件：`MainActivity`（launcher）、`KeepAliveReceiver`（BOOT_COMPLETED 等）、
  `AstrAccessService`（`android:permission=BIND_ACCESSIBILITY_SERVICE` 保护）
- 🟡 明文 HTTP 已收窄（仅 OkHttp）：manifest 去掉 `usesCleartextTraffic`；`network_security_config` 只信系统 CA（去掉 user）；
  NSC 里仍 `cleartextTrafficPermitted="true"`（局域网 IP 不固定，系统配置没法按网段配白名单），
  应用层 `CleartextPolicy` 拦截器拒绝非本机/局域网的 http（含 ws）——回环/10./192.168./172.16-31./
  169.254./.local/无点主机名才放行，公网必须 https。
  ⚠️ 只覆盖 OkHttp（App 自己的 13 个客户端）：**Chaquopy 的 Python 脚本（requests）、proot 沙箱里的工具
  （curl 等）、用户自定义脚本不经过它，仍可发公网 http://**。系统层 NSC 也仍是 cleartextTrafficPermitted="true"。
  所以不能写成「全 App 禁明文」
- ⚪ 没有隐私政策 / 用户协议 / 同意页（代码与 strings 里都没有相关内容）——人员信息保护条款的缺口
- 🟡 非 SDK 接口：启发式扫描（dexdump，无 veridex）——自身代码 0 条隐藏 API 引用；三方库命中：
  AndroidX `ActivityRecreator`(ActivityThread)、GMS dynamite(DelegateLastClassLoader)、
  ML Kit(libcore.io.Memory / sun.misc.Unsafe)、R8 desugar(Unsafe)、kotlinx coroutines(Unsafe/Signal)；
  见 `docs/evidence/non-sdk-scan-20261229.txt`
- ⚪ 未量化冷启动/内存/功耗数据

## 建议补齐顺序（参照 cadroid compliance-matrix 第 12 节口径）

```text
1. 安全粘贴控件（引 SecurityPasteView.aar，用 Compose AndroidView 封装；API 36+ 厂商系统才亮）
2. 隐私政策 / 同意页
3. 大屏/折叠屏真机回归（布局已加 600dp 断点）
4. 冷启动/内存/功耗量化（非 SDK 扫描已做，见 docs/evidence/non-sdk-scan-20261229.txt）
```
（16KB 已在 2026-12-28 通过升级 ML Kit 16.0.1 解决，2026-12-29 全量扫 120 个 .so：arm64 全过、x86_64 剩 libcloudflared.so；libastrl 32 位已用 CMake max-page-size 对齐；照片选择器已在 2026-12-29 换成 PickVisualMedia；明文 HTTP 已在 2026-12-29 收窄）

