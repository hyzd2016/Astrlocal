# 端侧加速方向评估（以骁龙 778G 为例）

> 2027-01-01 · AstrLocal
> 一句话：这台 778G 上 CPU 已经贴着内存带宽上限跑（91%），GPU 有坑、NPU 要换栈且预期更差；
> 方向是「先算带宽账，再决定要不要换加速器」。
>
> 样本机：OPPO K10 活力版（PERM10）· SM7325 / 骁龙 778G · 12 GB · Android 14。
> 实测数据大多来自同 SoC 的参考机（Reno7 5G），不同机器/调度会有出入，看量级和方向。

## 结论

1. **decode 是内存带宽瓶颈，早已跑满**：CPU 4 线程下 3B Q4 模型 7.45 t/s，对应 15.6 GB/s ≈ 17 GB/s 峰值的 91%。
2. **GPU（Adreno 642L · OpenCL）**：同 SoC 实测把任何层 offload 到 GPU 都是负收益；上游 2026-12 的调度修复让 642L 的 tg 翻倍（7.63 → 16.73），但 642L 的驱动编译器问题还没修完。预估小模型（<1B）有机会 ~2×，3B 量级仍大概率无感或为负。
3. **NPU（Hexagon 770 · HTP V68 · QNN）**：QNN 官方支持 778G（SOC model 35 / V68）。但 AstrLocal 现在这条 llama.cpp/GGUF 栈没有可用后端（ggml-hexagon 要 v73+），要换整条推理栈（ExecuTorch / ORT QNN EP / LiteRT / MNN）；而且 QCM6490 的 NPU 预期只有 1B 2–4 t/s、3B 1–2 t/s —— 比 CPU 还差。**成本最大、收益最不划算**。
4. **对 AstrLocal**：保持 CPU-only 是对的。真要提速，换更小 / 更低位宽的模型，比换加速器更有效。

## 设备画像

| 项 | 值 |
| --- | --- |
| SoC | SM7325（骁龙 778G） |
| CPU | 4× Cortex-A78 @2.4 GHz + 4× Cortex-A55 @1.8 GHz |
| GPU | Adreno 642L（`max_compute_units = 2`） |
| NPU | Hexagon 770 → QNN 里 HTP V68，SOC model 35 |
| 内存 | 12 GB；同 SoC 参考机 LPDDR4x-4266 峰值 17.06 GB/s（2×16-bit） |
| 系统 | Android 14（API 34），arm64-v8a |

## 基线：CPU 实测（同 SoC 参考机）

模型 Qwen2.5-3B-Instruct Q4_K_M（2.09 GB），`llama-bench -fa off -p 256 -n 64 -t 4`：

| 配置 | prompt 256 (pp) | 生成 64 (tg) |
| --- | ---: | ---: |
| **CPU `-t 4`（只用 4 个 A78）** | **28.8 t/s** | **7.45 t/s** |
| CPU `-t 2` | 13.6 | 6.21 |
| CPU `-t 6` | 24.3 | 5.65 |
| CPU `-t 8` | 25.5 | 4.47 |
| GPU `-ngl 8`（37 层里放 8 层） | 25.5 | 5.25（−30%） |
| GPU `-ngl 14` | 22.7 | 4.14（−44%） |
| GPU `-ngl 20` | 20.74 | 3.32（−55%） |
| GPU `-ngl 37`（全放 GPU） | 17.37 | 2.24（−70%） |

几个要点：

- **4 个 A78 最优**；把 A55 加进来（`-t 6/8`）反而让 tg 掉 25–40%（迁移 / 内存争用）。
- **冷热差别**：36–41 °C 时 pp 40.47 / tg 7.53；45–47 °C 被厂商热控压频后 pp 28.9（−29%）/ tg 7.4（−2%）。
  decode 是带宽瓶颈，几乎不受降频影响；prefill 是算力瓶颈，被压得厉害。
- **带宽账**：

  ```text
  tg 上限 ≈ 内存带宽 ÷ 每 token 读到的权重字节数
          = 17.06 GB/s ÷ 2.09 GB ≈ 8.1 t/s
  实测 7.45 t/s → 已经是 91%
  ```

  这就是为什么换加速器的天花板很低：带宽不涨，谁读权重都一样。

## 三条路

### ① GPU · Adreno 642L（OpenCL 后端）

- 同 SoC 实测：**每多放一层到 GPU 都更慢**，没有交叉点（见上表）。原因：只有 2 个 compute unit；attention
  的 f16 kernel 在 642L 驱动上编不过，只能留在 CPU 并跨后端拷 KV；每层一堆小 dispatch + `clFinish`；
  GPU 驱动本身对低延迟单流推理不友好。
- **上游还在修 642L**：
  - `PR #26437`（已合并，2026-12-09）：把驱动的提交线程从 A55 钉到大核 → 642L tg 7.63 → **16.73（+119%）**，pp 不变；
  - `PR #35913`（开，2026-12-25）：为老 Adreno 编译器做 per-kernel program split，否则在 `mul_mv_iq2_xxs` 处加载失败；
  - 之前还有一批 642L 专属补丁（驱动 dlopen 路径、kernel 编译崩溃、本地工作组大小、Q6K/O4 参数等）——想在 AstrLocal 里复用得自己带 patch。
- **预估**：小模型（<1B）可能 ~2× 的 tg；3B 这种带宽卡死的模型，大概率 ±0 到负。

#### 本机 GPU 能力快照（2027-01-01，`adb shell cmd gpu vkjson` + 系统页面）

- Adreno 642L；驱动版本 **512.530.0**，构建日期 2025-05-19，编译器 EV031.35.0112（系统可更新 GPU 驱动）。
- Vulkan：`apiVersion` = **1.1.128**（旧编号 4206592），**74 个扩展**：
  - 有：`VK_KHR_timeline_semaphore`、`VK_EXT_descriptor_indexing`、`VK_KHR_buffer_device_address`、
    `VK_KHR_push_descriptor`、`VK_KHR_16bit_storage`、`VK_KHR_shader_float16_int8`、
    `VK_EXT_subgroup_size_control`、`VK_KHR_storage_buffer_storage_class`、`VK_EXT_index_type_uint8`
  - **没有 `VK_KHR_8bit_storage`**（ggml-vulkan 的量化 kernel 需要 `StorageBuffer8BitAccess`）；
    也**没有 Vulkan 1.3 的 `dynamic_rendering` / `synchronization2`**、没有 descriptor buffer、pipeline library、
    maintenance4+。
- OpenGL ES：3.2（V@0530.57），100 个扩展，compute shader 支持 —— 但 llama.cpp 没有 GLES 后端。
- 结论：**Vulkan 走不通**（缺 8bit storage 这条在真机上得到了确认）；GPU 侧唯一可试的还是 **OpenCL**
  （`/vendor/lib64/libOpenCL.so` 存在），但要跟 Adreno 6xx 的驱动坑缠斗。

### ② NPU · Hexagon 770（HTP V68 · QNN）

- **QNN 官方支持表**：778G（SM7325）→ aarch64-android、SOC model 35、Hexagon Arch **V68**。
- **llama.cpp 没有 778G 的 NPU 后端**：`ggml-hexagon` 只编 `v73 / v75 / v79 / v81 / v85` 的 HTP skel
  （对应骁龙 8 Gen 2/3、8 Elite 等）；V68 不在列，上游 PR 也写明目标就那几代。
- **ExecuTorch（QNN delegate）**：`backends/qualcomm/serialization/qc_schema.py` 的 `QcomChipset` 枚举没有
  SM7325（有 SM8350=30 V68、SM8450=36 V69、SM8550=43 V73 …）；官方文档说社区用户不能自己加 chipset。
  要用得 patch 枚举 + 从源码编（QNN SDK 2.51 + NDK 26c）。
- **其它 QNN 路线**：ONNX Runtime + QNN EP、LiteRT + QNN delegate、MNN 的 QNN 后端——都能跑，但都是
  **换栈**：模型要转成 ONNX / .tflite / .pte 并量化（INT8 / FP16 按 HTP 支持）。
- **性能预期**：Qualcomm 对同平台（QCM6490，778G 衍生）的 NPU 端侧 LLM 预期是
  **1B 2–4 t/s、3B 1–2 t/s、7B 0.5–1 t/s** —— 比 CPU 的 3B 7.45 t/s 还差。
- **预估**：收益差（甚至为负），成本最大。

### ③ CPU 侧

- 4 线程（4×A78）已是最优；加 A55 更慢；
- 已经吃到带宽 91%，参数层面没多少可挖；
- 热节流只明显影响 prefill，对生成影响小（−2%）。

## 通用判断（换其它 SoC 时怎么套）

1. **先算带宽账**：`tg 上限 ≈ 内存带宽 ÷ 模型文件大小`。如果当前 CPU 已经跑到这个上限的 70–90%，
   换加速器基本没戏——decode 是“读权重竞赛”。
2. **看 NPU 支持谁**：
   - llama.cpp `ggml-hexagon`：HTP **v73+**（骁龙 8 Gen 2 / 8 Gen 3 / 8 Elite 等）；
   - QNN 官方支持表更宽（V68 起，包含 778G），但 QNN 只是运行时，用起来还得换栈
     （ExecuTorch / ORT QNN EP / LiteRT / MNN）；
   - ExecuTorch 的 `QcomChipset` 枚举要查有没有你的 SoC（没有就得 patch）。
3. **看 GPU**：Adreno 6xx 驱动老、OpenCL 坑多；7xx/8xx 好得多。Vulkan 先看驱动有没有
   `VK_KHR_8bit_storage`（缺了就是死路）。GPU 对 decode 的收益取决于内存带宽是否共享。
4. **模型侧更划算**：量化每降一档就少读 30–50% 的权重字节，速度直接涨——比换硬件稳得多。
5. **只有在「换栈可接受」+「SoC 在支持列表」+「模型已量化」三条都满足时，NPU 才值得考虑**。

## 数据来源

- 同 SoC（778G / Adreno 642L，OPPO Reno7 5G）CPU vs GPU 实测：
  [vovaxa55/snapdragon778g-llama-cpp-opencl-bench](https://github.com/vovaxa55/snapdragon778g-llama-cpp-opencl-bench)
- llama.cpp OpenCL 修复：[PR #26437](https://github.com/ggml-org/llama.cpp/pull/26437)（合并）、
  [PR #35913](https://github.com/ggml-org/llama.cpp/pull/35913)（开）
- QNN 支持设备表（778G / SM7325 → SOC 35 / V68）：
  [QNN General Overview](https://docs.qualcomm.com/nav/home/QNN_general_overview.html?product=1601111740009302)
- QCM6490（778G 平台 IoT 版）NPU 性能预期：
  [Qualcomm QCM6490 NPU and Hardware Utilization Guide](https://gist.githubusercontent.com/sethcnelson/c8b2f352d56dc95a54e956ac0a569dde/raw/989f82a1a323fdcd5bbe749077572d7a1d81688a/Qualcomm%2520QCM6490.md)
- ExecuTorch Qualcomm 后端与 `QcomChipset` 枚举：
  [pytorch/executorch · backends/qualcomm](https://github.com/pytorch/executorch/tree/main/backends/qualcomm)
- llama.cpp Hexagon 支持的 HTP 版本：`ggml/src/ggml-hexagon/CMakeLists.txt`（v73/v75/v79/v81/v85）
