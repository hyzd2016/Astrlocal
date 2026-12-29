# 公平运行内存机制（ITGSA）适配

AstrLocal 接入了 ITGSA 金标联盟「公平运行内存机制」客户端广播（依据：T/TAF 358—2026
《移动智能终端内存管理技术要求》与 `itgsa-docs` 中的内存管理要求）。系统在应用内存占用
到达阈值时发广播通知，应用释放内存（或保存现场）后通过广播里的 Binder 回调回传处理结果。

## 系统广播

| Action | 含义 | 应用动作 |
| --- | --- | --- |
| `itgsa.intent.action.TRIM` | 内存预警 | 尽快释放可回收资源，3 秒内回调（回执里带释放量） |
| `itgsa.intent.action.KILL` | 结束进程通知 | 保存现场，3 秒内回调后由系统结束进程 |

广播结构：

```text
common:  notifyType / notifyId / reason / action / callback（IBinder）
extra:   pss / pssLimit / heapSize / heapCapacity
```

`notifyType`：

```text
1000  物理内存异常
2000  Java 堆内存异常
```

## 回调

通过 `common.callback` 的 `IBinder` 回传（`IBinder.FIRST_CALL_TRANSACTION`，oneway）：

```text
notifyType
notifyId
result      0 = 已处理，1 = 未处理
extra       reply: 处理说明（如 trimmed ~12MB / saved）
```

## 实现

代码：`app/src/main/java/com/astrlocal/ai/core/FairMemoryAdapter.kt`

- `App.onCreate()` 里 `FairMemoryAdapter.initialize(this)` 注册动态广播接收器（仅主进程）
- Android 13+ 用 `RECEIVER_EXPORTED`，旧系统用 `ContextCompat.registerReceiver`
- 广播在独立 `HandlerThread` 上处理，不阻塞主线程
- `TRIM` → `AppContainer.onFairMemoryTrim()`：
  - 丢掉知识库可重建的内存索引（`KnowledgeStore.trimMemory()`，下次检索时自动 `reindex()`）
  - 显式 `System.gc()`，回执里带上从 `Runtime` 量出的释放量（`trimmed ~NMB`）
  - 模型与沙箱进程不在 TRIM 里强拆（TRIM 是预警，不是查杀）
- `KILL` → `AppContainer.onFairMemoryKill()`：
  - `BotCore.flushMemory()` 把会话记忆落盘（`bot-memory.json`）
  - 聊天记录（ChatStore）/设置本身每次改动即落盘
  - 回执 `saved`
- 处理结果同时写进引擎日志（控制台可见）

## 调试

只有 **debug 包**接受 adb 发来的「扁平 extras」广播（正式包只认系统的 `common` Bundle）：

```bash
adb shell am broadcast -a itgsa.intent.action.TRIM -p com.astrlocal.ai \
  --ei notifyType 1000 --ei notifyId 1 --es action TRIM --es reason test
adb shell am broadcast -a itgsa.intent.action.KILL -p com.astrlocal.ai \
  --ei notifyType 1000 --ei notifyId 2 --es action KILL --es reason test
adb logcat -s FairMemory
```

预期日志：`Fair memory broadcast: itgsa.intent.action.TRIM` → `Fair memory handled: trimmed ~NMB`；
`KILL` → `Fair memory handled: saved`。

> 说明：adb 广播带不了系统的 Binder callback，3 秒回执那条链路要在厂商系统触发时验证；
> 没有 callback 时接收、处理、日志这条主链路仍会走完。
