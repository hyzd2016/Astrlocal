# AstrLocal · 手机本地 AI（含机器人）

[![](https://img.shields.io/badge/powered_by-dsh-4D6BFE?style=flat-square&logo=deepseek&logoColor=white)](https://github.com/deepseek-ai/deepseek-harness)
[![](https://img.shields.io/badge/License-Apache_2.0-blue?style=flat-square)](LICENSE)
[![](https://img.shields.io/github/v/release/hyzd2016/Astrlocal?style=flat-square&label=release)](https://github.com/hyzd2016/Astrlocal/releases)
[![](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fraw.githubusercontent.com%2Fhyzd2016%2FAstrlocal%2Fmain%2Fapp%2Fversion.json&query=%24.version&label=version&style=flat-square)](https://github.com/hyzd2016/Astrlocal/blob/main/app/version.json)

把大模型完整跑在 Android 手机上的应用：模型从 ModelScope 下载，推理在 App 进程内由 llama.cpp 完成。
机器人能力（消息平台接入、插件、人格、知识库、定时任务、子代理、会话管理）由本项目用 Kotlin
**从零独立实现**，不依赖、也不包含 AstrBot 的任何代码或资源。装好之后，手机本身就是一台
AI 机器人主机，并对局域网/公网暴露 OpenAI 兼容接口。

- 包名：`com.astrlocal.ai`
- 版本：2.3.0（versionCode 30）
- 最低系统：Android 8.0（API 26），支持 **arm64-v8a / armeabi-v7a / x86_64 / x86**
- 推理：llama.cpp b13880 静态库 + JNI 进程内运行（CPU，纯离线）
- 脚本：内置 CPython 3.11（Chaquopy 17.2.0，libpython3.11.so 在 APK 内，四 ABI 都有），机器人里用 `/py` 直接跑
- 沙箱：内置 PRoot 5.1 + Alpine 3.20 minirootfs（4 MB，随包）
- 构建：AGP 9.5.3（内置 Kotlin）· Gradle 9.9.4 · Kotlin 2.5.0 · JDK 17


> 各版本更新日志见 [docs/CHANGELOG.md](docs/CHANGELOG.md)。

## 与 AstrBot 的关系

本项目的机器人功能是**独立实现**，不是 AstrBot 的分支、移植或衍生作品：

- 仓库内不含、也未复用 AstrBot 的任何源代码、资源文件、提示词、文档或插件格式；
- 全部源码为 Kotlin，工程里没有 `.py` 文件；插件是自己定义的 JSON 配置（指令 + 数据源 + 回答风格，不执行代码），**和 AstrBot 的 Python 插件不兼容**（装不了）；
- 全项目唯一提到 AstrBot 的位置是 `WebChatPlatform.kt` 里的一行注释，用词是“对标”（功能对齐），不是“移植”；
- 功能范围参考了 AstrBot 的公开功能清单，性质等同于读了一份同类产品的用户手册。

名字 `AstrLocal` 是对 AstrBot 的致意，但代码归属是本项目自己的。
## 界面

| 分组   | 页面     | 作用                                                                                                                                                         |
|--------|----------|--------------------------------------------------------------------------------------------------------------------------------------------------------------|
| —      | 首次引导 | 介绍离线能力，读取本机内存/大核/存储，给出适配推荐，一键进入模型库                                                                                           |
| 工作区 | 模型     | 设备画像 → 推荐横幅（一键下载）→ 已安装模型（载入/删除）→ **云端 / 局域网**（添加云端模型 / 配对码添加 / 搜索局域网模型）→ 模型库（推荐·可运行·吃力·不支持） |
| 工作区 | 对话     | 流式输出、停止、清空、错误提示；右上角菜单滑出**右侧边栏**（分组导航 + 会话列表 + 引擎状态 + 接口地址）                                                      |
| 工作区 | 接口     | HTTP 服务开关、端口、局域网/公网/本机地址、API Key 增删复制、**配对码（6 位/10 分钟/一次性）**、Cloudflare Tunnel、curl 示例                                 |
| 工作区 | 控制台   | 引擎阶段、上下文/词表/模型描述、生成速度、实时日志                                                                                                           |
| 工作区 | 设置     | 上下文/线程/输出上限、采样参数、系统提示词、本机接口摘要、机器人端口、恢复默认、关于                                                                         |
| 机器人 | 消息平台 | 机器人总开关（前台常驻服务）、16 种平台接入、实时消息流、回调地址                                                                                            |
| 机器人 | 插件     | 11 个内置能力开关（指令、知识库锚定、时间/重复等短语触发）                                                                                                   |
| 机器人 | 人格     | 多套人格（system prompt），可设默认、可按平台绑定                                                                                                            |
| 机器人 | 知识库   | 导入 txt/md，切块 + 中文 bigram + BM25 检索，回答时自动引用                                                                                                  |
| 机器人 | 定时任务 | 5 段 cron 表达式，到点主动向指定会话发消息                                                                                                                   |
| 机器人 | 子代理   | 多角色配置，聊天里用 `/ask 名字 问题` 直接调用                                                                                                               |
## 消息平台

| 平台                                                         | 方向    | 配置                                                                |
|--------------------------------------------------------------|---------|---------------------------------------------------------------------|
| QQ 官方机器人                                                | 收 + 发 | `appId` / `appSecret`（q.qq.com 创建应用，申请群聊/单聊权限后发布） |
| Telegram                                                     | 收 + 发 | `token`（@BotFather）                                               |
| Discord                                                      | 收 + 发 | `token`（Bot，需开 Message Content 权限）                           |
| OneBot v11                                                   | 收 + 发 | `apiBase` + `token`（对接 Lagrange / LLOneBot 等实现）              |
| QQ / SnowLuma                                                | 收 + 发 | `wsUrl` + `token`（SnowLuma 的 WS 服务端，OneBot v11 正向 WebSocket） |
| 内置网页聊天                                                 | 收 + 发 | 无需配置，浏览器打开 `http://手机IP:8200/`                          |
| 飞书 / Slack / 钉钉 / 企业微信 / LINE / Mattermost / Webhook | 收 + 发 | 事件订阅地址填 `http://IP:8200/<route>`                             |
| KOOK / Satori / Misskey                                      | 收 + 发 | WebSocket 实现                                                      |

> 注意：QQ 个人号请不要用非官方协议客户端，风险自担；本应用默认推荐走 **QQ 官方机器人** 接口。
## 机器人指令

`/help` `/ping` `/reset` `/persona [名字]` `/kb 关键词` `/stats` `/agents`
`/model` `/time` `/calc 表达式` `/ask 子代理 问题` `/whoami`
`/sh 命令` 在手机内置 Alpine 沙箱里执行 · `/py 代码` 用内置 CPython 跑一段 Python
## Cloudflare Tunnel

- **临时地址**：接口页 → 公网访问 → 「一键开启临时地址」，几十秒后拿到 `https://xxx.trycloudflare.com`，直接转发到本机 API 端口。关闭应用即失效，适合临时分享。
- **自己的域名**：Cloudflare Zero Trust → Networks → Tunnels 建隧道 → 复制 token 粘进应用 → Public Hostname 的 Service 填 `http://127.0.0.1:8100`（端口以接口页为准）→ 保存并连接。
## HTTP 接口

OpenAI 兼容（端口默认 8100，可设 Bearer Key）：

```bash
curl http://127.0.0.1:8100/v1/chat/completions \
  -H 'Content-Type: application/json' \
  -H 'Authorization: Bearer sk-astr-xxxx' \
  -d '{"model":"local","messages":[{"role":"user","content":"你好"}],"stream":true}'
```

机器人入口（端口默认 8200）：

- `POST /onebot` — OneBot v11 上报
- `POST /hook` — 通用 Webhook
- `POST /webchat/send`、`GET /webchat/poll?conv=` — 内置网页聊天
- 各平台回调：`/lark` `/slack` `/dingtalk` `/wecom` `/line` `/mattermost` `/qq` …
## 构建

环境要求：JDK 17+（Gradle 9.9.4 + AGP 9.5.3 实测 JDK 25 也能编；若你的环境在配置阶段报
`25.0.5.1`，改用 JDK 17 并在 `~/.gradle/gradle.properties` 写 `org.gradle.java.home=…` 或
`export JAVA_HOME=…`）、Android SDK（platform 37.2 / build-tools 38.0.0-rc2）、NDK `30.0.16248370`、CMake `4.4.5`，
以及构建期用的 Python 3.11（带 pip，Chaquopy 要用它跑 `pip install`）。Gradle 由仓库自带的 wrapper
负责（9.9.4），`distributionUrl` 指向腾讯镜像，本机 `~/.gradle/wrapper/dists` 已有对应解压包时零下载。

机器相关的路径不进仓库，统一放在已被 `.gitignore` 忽略的 `local.properties` 里（`sdk.dir` 本来就在那）：
若要自己指定 Chaquopy 用的 Python，加一行 `astr.chaquopyPython=/path/to/python3.11`；也可以临时用环境变量
`BUILD_PYTHON` / `CHAQUOPY_PYTHON` 覆盖（BUILD_PYTHON 优先），都没有就找 PATH 里的 `python3.11`
（`uv python install 3.11` 是最省事的装法）。

```bash
./gradlew :app:assembleDebug     # → app/build/outputs/apk/debug/app-debug.apk   （约 56 MB）
./gradlew :app:assembleRelease   # → app/build/outputs/apk/release/app-release.apk（约 47 MB）
```

debug 与 release 共用仓库外的 `keystore/astr-debug.jks`（口令见 `app/build.gradle.kts`），
该文件不入库；换机器时按同样口令重新生成一份即可。

依赖解析走 `settings.gradle.kts` 里的阿里云镜像（google / public / gradle-plugin）；
构建缓存与配置缓存都开着，配置缓存命中后 `assembleDebug` 通常 10 秒内结束。

依赖与插件版本集中在 `gradle/libs.versions.toml`（AGP / Kotlin / 各依赖各占一行），
build 脚本里只写 `libs.xxx` 别名，加依赖时先在那里登记，别在模块里写死版本号。
NDK / CMake 的版本不走 catalog，在 `gradle.properties` 的 `astr.ndkVersion` / `astr.cmakeVersion` 里。

### 预编译库（不在仓库里）

`app/src/main/cpp/prebuilt/<abi>/*.a`（llama.cpp / ggml 静态库，四个 ABI 合计约 373 MB）与
`app/src/main/jniLibs/<abi>/libcloudflared.so`（四个 ABI 合计约 154 MB）合计约 530 MB，超出仓库该有的体积，
所以放在 Release 的 `libs-1.9.0.zip` 里。解压后按原目录结构放回去即可编译；也可以按下一节自己重新编译。

### 重新编译 llama.cpp 静态库

```bash
cmake -S /path/to/llama.cpp-b13880 -B build-android -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_HOME/ndk/30.0.16248370/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_SHARED_LIBS=OFF -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=OFF \
  -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF -DGGML_OPENMP=OFF -DGGML_NATIVE=OFF
cmake --build build-android --target llama -j 8
```

产物复制到 `app/src/main/cpp/prebuilt/<abi>/`（`libllama.a`/`libggml*.a`），头文件放 `app/src/main/cpp/prebuilt/include/`。
换 `-DANDROID_ABI=armeabi-v7a` / `x86` / `x86_64` 即可编其它架构；其中 armeabi-v7a 和 x86 需要再加 `-DGGML_LLAMAFILE=OFF`（否则 `sgemm.cpp` 会因缺少 ARMv8 的 fp16 向量内建而编译失败）。

32 位 ABI（armeabi-v7a / x86）上 b13880 还有两处 `size_t` 常量截断：`llama-quant.cpp` 的 8 GiB 和 `llama-model-loader.cpp` 的 4 GiB 常量会变成 0（编译器报 `-Wconstant-conversion`）。本仓库的 32 位预编译库是把两处按 `#if SIZE_MAX > 0xFFFFFFFFu` 分支、32 位改取 1 GiB 与 `size_t(-1)` 后编的。
## 已知限制

- 四个 ABI 的原生库都已带齐，但除 arm64 外的三种架构（armeabi-v7a / x86 / x86_64）还未在实机或模拟器上实测
- 推理是 CPU 单进程，4B 以上模型在 8GB 机器上会明显慢；7B/8B 建议只在 12GB+ 设备尝试
- 知识库用 BM25 关键词检索，不是向量检索
- 插件为内置能力开关，不支持加载 Python 插件包
- 微信公众号、企业微信智能机器人（主动拉取型）暂未接入
- 未在本仓库环境做真机自动化测试（无 adb 设备），验证到编译/签名/结构层面
## 许可证

本项目以 **Apache License 2.0** 发布，全文见 [LICENSE](LICENSE)。

选它有两条实际考虑：内含专利授权条款（本项目静态链接了 llama.cpp / ggml 一整套），以及商标条款
（别人可以基于本项目做分发版，但不能用 `AstrLocal` 这个名字冒充官方）。

### 第三方组件

| 组件                                                          | 用途                 | 许可证     |
|---------------------------------------------------------------|----------------------|------------|
| [llama.cpp](https://github.com/ggml-org/llama.cpp)（含 ggml） | 进程内推理，静态链接 | MIT        |
| [cloudflared](https://github.com/cloudflare/cloudflared)      | 公网隧道             | Apache-2.0 |
| AndroidX / Jetpack Compose / ML Kit                           | UI 与端侧 OCR        | Apache-2.0 |

`libllama.a` / `libggml*.a` / `libcloudflared.so` 为上游预编译产物，许可证随上游，本项目未修改其代码。
