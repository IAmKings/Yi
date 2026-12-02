# Hy-MT3 升级可行性调研报告

| 项 | 值 |
|---|---|
| 调研日期 | 2026-12-02 |
| 触发原因 | Hy 系列模型重新发布，评估是否把内置模型从 Hy-MT2-1.8B-1.25Bit 迁移到 Hy-MT3 |
| 结论 | **暂不升级**。官方未提供 Hy-MT3 的 1.25bit 量化版，移动端体积不可接受 |
| 代码影响 | 无（本次仅调研，未改动任何代码） |
| 复评条件 | 见文末「重新评估的触发条件」 |

---

## 1. 结论先讲

**Hy-MT3 是一次实质性的质量升级，但它目前没有 1.25bit 极限量化版本。**
官方 GGUF 最小的是 Q4_K_M（1286 MB），是现在 440 MB 模型的 **2.92 倍**。

在 440 MB 已经是端侧可接受上限的前提下，这个替换**不具备现实可用性**，因此决定：

> **在官方（或 AngelSlim 等官方工具链）放出 Hy-MT3 的 1.25bit / STQ 量化版本之前，不进行升级。**

现有 Hy-MT2-1.8B-1.25Bit 继续使用，v0.1.0 及后续版本不受影响。

---

## 2. 现状基线（调研时的线上状态）

| 项 | 值 |
|---|---|
| 模型仓库 | `tencent/Hy-MT2-1.8B-1.25Bit-GGUF` |
| 文件 | `Hy-MT2-1.8B-1.25Bit.gguf` |
| 体积 | 461,860,800 bytes（≈440 MiB） |
| SHA-256 | `cc497fe8f033b52b3b8b00a7669e9661435432f9d4cd43f7ed24400c01507a93` |
| 架构 | `hunyuan-dense` / `HunYuanDenseV1ForCausalLM` |
| 参数总量 | 1,791,080,448 |
| 量化方案 | AngelSlim Sherry / STQ1_0（1.3125 bpw ternary，ggml type id 42） |
| 真机性能 | CPU 大核 tg ≈ 23–27 tok/s（PJZ110 / 骁龙 8s） |

---

## 3. 模型是否「有更新」——两个问题要分开看

### 3.1 我在用的那个文件变了吗？→ **没变**

`tencent/Hy-MT2-1.8B-1.25Bit-GGUF` 仓库的 `lastModified` 显示为 2026-12-01，
容易误判为「模型更新了」。实际核查文件树：

```
.gitattributes                 1693 bytes    oid=43e49464...
Hy-MT2-1.8B-1.25Bit.gguf   461860800 bytes  LFS sha256=cc497fe8f033b52b...
LICENSE.txt                   11655 bytes    oid=22505bdf...
README.md                     15700 bytes    oid=7210a707...   ← 变了
README_CN.md                  14840 bytes    oid=096f544c...   ← 变了
```

**结论：只有 README 文件被编辑，权重文件的 LFS oid 与原值完全一致。**
因此不需要重新下载、不需要重新校验，已发布版本的模型指纹依然有效。

### 3.2 Hy 系列出新一代了吗？→ **出了，Hy-MT3**

官方 News 时间线：

| 日期 | 事件 |
|---|---|
| 2025.09.01 | Hunyuan-MT-7B / Chimera-7B 开源 |
| 2025.12.30 | HY-MT1.5-1.8B / 7B 开源 |
| 2026.05.21 | **Hy-MT2-1.8B / 7B / 30B-A3B / IFMTBench 开源**（当前在用） |
| 2026.11.17 | Hy-MT3 GGUF 仓库建立 |
| **2026.11.24** | **Hy-MT3-1.8B / 7B / 30B-A3B + TransRubric 开源** |

Hy-MT3 提供三个尺寸（1.8B / 7B / 30B-A3B MoE），每个都有原始 / FP8 / GGUF 三种形态。

---

## 4. Hy-MT3 的能力提升（官方数据）

官方相对 Hy-MT2 给出的真实场景数据对比：

| 指标 | 变化 |
|---|---|
| 语言覆盖 | 38 → **102** 种 |
| 错译（mistranslation）占比 | **-43%** |
| 漏译 / 增译（omission & addition） | **-74%** |
| 指令遵循错误 | **-40%** |

其他要点：

- **Hy-MT3-1.8B** 在通用翻译上超过讯飞翻译、微软翻译、Qwen-MT-Flash 等商业 API。
- **Hy-MT3-30B-A3B**（仅 3B 激活）在 non-thinking 模式下综合表现超过 Qwen3.8-Max、
  Kimi-K3.1-Pro、DeepSeek-V4.1-Flash，并接近 GPT-6.1-Sol / Gemini-4-Argon 等闭源思考模型。
- 专项优化了**游戏本地化**（配套 TiMiHOKGameTranslator 工具链）与**图片翻译**
  （提升对 OCR 错误的容忍度，VISTA-Bench 同尺寸最佳）。
- 附带开源评测套件 **TransRubric**。

> 质量提升是真实且显著的。本次不升级的唯一原因是体积，不是能力。

---

## 5. 关键发现：架构与 Hy-MT2 完全一致

这一点决定了「如果要做，代码成本很低」——**替换是纯粹的权重替换**。

| 参数 | Hy-MT2-1.8B | Hy-MT3-1.8B | 是否一致 |
|---|---|---|---|
| architectures | `HunYuanDenseV1ForCausalLM` | `HunYuanDenseV1ForCausalLM` | ✅ |
| num_hidden_layers | 32 | 32 | ✅ |
| hidden_size | 2048 | 2048 | ✅ |
| num_attention_heads | 16 | 16 | ✅ |
| num_key_value_heads | 4 | 4 | ✅ |
| intermediate_size | 6144 | 6144 | ✅ |
| vocab_size | 120818 | 120818 | ✅ |
| max_position_embeddings | 262144 | 262144 | ✅ |
| rope_theta | 10000.0 | 10000.0 | ✅ |
| tie_word_embeddings | true | true | ✅ |
| GGUF 参数总量 | 1,791,080,448 | 1,791,080,448 | ✅ |
| chat_template | 596 字符 | 596 字符 | ✅ **逐字节相同** |
| BOS | `<｜hy_begin▁of▁sentence｜>` | 同左 | ✅ |
| EOS | `<｜hy_place▁holder▁no▁2｜>` | 同左 | ✅ |

**推论**：tokenizer、chat template、`LlamaEngine.formatChat` 这条 R2 修复后的路径、
`TranslationPrompts` 的指令构造，全部可以原样复用。引擎侧不需要架构级改动。

---

## 6. 核心阻碍：没有 1.25bit 量化版本

### 6.1 官方 GGUF 只有两个量化

`tencent/Hy-MT3-1.8B-GGUF` 文件清单：

| 文件 | 体积 | 相对现状 |
|---|---|---|
| `Hy-MT3-1.8B-Q4_K_M.gguf` | 1286.0 MB | **2.92×** |
| `Hy-MT3-1.8B-Q8_0.gguf` | 1820.1 MB | **4.13×** |

没有 Q2_K、没有 IQ2、**没有 1.25bit / STQ1_0**。

### 6.2 全 HuggingFace 范围核查：无人量化过

搜索 `STQ1_0`、`Hy-MT3 1.25Bit`、`Hy-MT3 GGUF 1bit`，全站仅有两个 STQ1_0 模型，
均与 Hy-MT3 无关：

- `Rapides19/Qwen3.6-35B-A3B-STQ1_0`（1 次下载）
- `anemll/Hy4-preview-FlashMoE-STQ1_0`（308 次下载）

**结论：Hy-MT3 的 1.25bit 版本目前不存在，社区也没有人做出来。**

---

## 7. 方案对比与成本评估

### 方案 A：保持现状（已采纳）

| 项 | 值 |
|---|---|
| 代码改动 | 0 |
| 工期 | 0 |
| 代价 | 拿不到 -43% / -74% 的质量提升；语言停留在 39 种 |

### 方案 B：直接换 MT3 Q4_K_M

| 项 | 值 |
|---|---|
| 代码改动 | `ModelSpec` 常量、引擎补 `repetition_penalty`、ctx 上限压回 8192、语言表 39→102 |
| 工期 | 0.5–1 人日 |
| 附带收益 | 可以**删掉 patch 0003**（不再需要 STQ 内核），消除最大的维护风险 |
| 致命代价 | 下载/存储 **2.92×**；CPU 推理速度按内存带宽估算降至 1/3（**未实测**，粗估 8–13 tok/s） |

> 在「440 MB 已是端侧可接受上限」的约束下，**此方案被否决**。

### 方案 C：自行把 MT3 量化成 1.25bit

理论上是最优解（440 MB + MT3 质量），但**不是一条命令能完成的**：

- 现有 patch 0003 只做了 STQ1_0 的**读取**链路：
  - `ggml_type_traits` 注册（`.from_float_ref = quantize_row_stq1_0_ref`）
  - `ggml_quantize_chunk` 的类型分发
  - `LLAMA_FTYPE_MOSTLY_STQ1_0 = 42`
- **但补丁文件清单里没有 `llama-quant.cpp`**：

  ```
  ggml-common.h / ggml-cpu/arch-fallback.h / ggml-cpu/arch/arm/quants.c
  ggml-cpu/ggml-cpu.c / ggml-cpu/ops.cpp / ggml-cpu/quants.c / ggml-cpu/quants.h
  ggml-quants.c / ggml-quants.h / ggml.c / ggml.h
  llama-model-loader.cpp / llama.h
  ```

  缺少 llama-quant 的 ftype 映射，因此 `llama-quantize --type STQ1_0` 大概率不被识别。

两条可能路径：

1. **补 `llama-quant.cpp` 的 ftype 分发**（约 30–60 行），再用 `llama-quantize` 自行量化。
2. **直接用 AngelSlim**（腾讯官方压缩工具，即 MT2-1.25bit 的生产者）跑 Sherry 量化。

| 项 | 值 |
|---|---|
| 工期 | **2–4 人日** + 桌面质量验证 |
| 风险 | MT2 的 1.25bit 是 Sherry 针对该模型调优的，MT3 权重直接套同一方案质量未知，必须自行评测 |
| 前置 | 需要先拿到 MT3 的 bf16 权重（约 3.6 GB）并转 GGUF |

> AngelSlim 仓库 `Tencent/AngelSlim` 截至 2026-11-30 仍在活跃更新（1.8k stars），
> 说明官方量化工具链没有停止维护，未来放出版本的可能性存在。

### 方案 D：换 MT3-7B / 30B-A3B

直接排除。7B 移动端体积进一步失控；30B-A3B 即使 Q4 也需 18 GB 级内存。

---

## 8. 隐藏风险清单（若未来升级必须处理）

### 8.1 type id 42 冲突（技术债）

llama.cpp 上游已在 2026 年 9–10 月把 **`GGML_TYPE_Q2_0` 分配为 42**：

| 日期 | 提交 |
|---|---|
| 2026-09 前后 | webgpu: add Q2_0 support (#30914) |
| 2026-10-16 | gguf-py: add numpy Q1_0 and Q2_0 de/quantization support (#30630) |
| 2026-10-17 | hexagon: add support for Q1_0 and Q2_0 (#30122) |
| 2026-10-29 | opencl: add initial q2_0 support (#31340) |
| 2026-11-15 | ggml-cpu: add x86 VNNI Q2_0 dot product (#26348) |

影响：

- 只要**不升级 vendored llama.cpp**，当前实现不受影响。
- 一旦升级，STQ1_0 必须换号；**且现存的 MT2 1.25bit 文件里张量写死是 42，
  会被读成 Q2_0 导致输出完全错乱**。

> 这是一个迟早要清掉的债。走方案 B（改用标准量化）可以顺带彻底消除。

### 8.2 上下文上限收缩

Hy-MT3 模型卡标注 `max_context: 8192`（GGUF 元数据 `context_length` 仍写 262144）。
当前 App 设置里允许到 16k，升级时需压回 8192。

### 8.3 采样参数变更

| 参数 | Hy-MT2 推荐 | Hy-MT3-1.8B 推荐 |
|---|---|---|
| temperature | 0.7 | 0.7 |
| top_p | 0.6 | 0.6 |
| top_k | 20 | 20 |
| min_p | 0.05 | **移除** |
| repetition_penalty | — | **1.05** |
| max_tokens | — | 4096 |

当前设置面板只暴露 temperature / maxTokens / contextSize，`min_p` 等硬编码在引擎中，
升级时需要改动 `TranslationEngine` 的采样参数装配。

### 8.4 语言表扩充

`Languages.kt` 当前 39 种语言，Hy-MT3 支持 102 种。需要整表重写。
注意 prompt 中使用的是**语言全名**（Chinese / English / …），中英文显示名都要对齐官方清单。

### 8.5 指令措辞微调

Hy-MT3 默认指令为「将以下文本翻译**为** `{target_lang}`」，
Hy-MT2 为「翻译**成**」。差异极小，但升级后必须重跑回归。

### 8.6 工作区状态

当前工作区 `libs/llama.kt` submodule 未初始化（`git status` 显示为删除状态）。
若未来真要动手，需先 `git submodule update --init --recursive` 并重跑
`scripts/build-opencl.sh` + `scripts/bootstrap.sh`。

---

## 9. 决策

**不升级。** 维持 `tencent/Hy-MT2-1.8B-1.25Bit-GGUF` 作为内置模型。

理由按优先级：

1. Hy-MT3 无 1.25bit 量化版，最小官方版本 1286 MB，是现状的 2.92 倍，端侧不可接受。
2. 端侧模型体积 440 MB 已是当前设备与用户预期下的可用性上限。
3. 自行量化（方案 C）成本 2–4 人日且质量未知，投入产出比不足。
4. 架构一致意味着**未来升级成本很低**——一旦官方放出 1.25bit（或只需自行量化），
   代码侧只需改常量、采样参数与语言表。等待是低成本策略。

---

## 10. 重新评估的触发条件

出现以下任一情况时，重跑本调研并考虑升级：

1. `tencent/Hy-MT3-1.8B-1.25Bit-GGUF` 之类的官方极限量化仓库出现。
2. AngelSlim 明确支持 Hy-MT3 的 Sherry / STQ 量化，并产出可复现的 1.25bit 权重。
3. 社区出现高质量的 Hy-MT3 1.25bit GGUF（需自行评测质量）。
4. 目标设备内存/存储规格显著提升，使 ~1.3 GB 模型变得可接受。
5. Hy-MT4 或更高版本发布，且首发生态自带极限量化（即官方吸取本次教训）。

监测方式（均为无依赖的公开接口）：

```bash
# 是否有 1.25Bit 仓库
curl -s "https://hf-mirror.com/api/models?author=tencent&limit=100" \
  | grep -iE "1\.25Bit|STQ|Sherry"
# 已知仓库是否有新文件
curl -s "https://hf-mirror.com/api/models/tencent/Hy-MT3-1.8B-GGUF/tree/main"
```

---

## 11. 附录：调研方法与数据来源

| 数据 | 来源 |
|---|---|
| 模型仓库元数据 / 文件树 / LFS oid | `https://hf-mirror.com/api/models/...`（HuggingFace API 镜像） |
| 架构参数对比 | 各仓库 `config.json` 原文 |
| chat template 一致性 | 从 `model_info.gguf.chat_template` 取出后逐字节比对（u 未用 difflib 输出差异，因完全相同） |
| 采样参数 / 语言数 / 能力声明 | 模型卡 `README.md` 原文 |
| llama.cpp type id 占用 | `ggml-org/llama.cpp` master `ggml.h` + commits 搜索 |
| STQ1_0 补丁内容 | `IAmKings/llama.kt` 仓库 `patches/0003-stq1_0-support.patch`（32,834 字符） |
| PR 状态 | `ggml-org/llama.cpp` PR #22836：**仍为 open，未合并**，最后更新 2026-11-17 |

**未验证项（需实测才能确认）**：

- Hy-MT3-1.8B Q4_K_M 在目标真机上的实际 tok/s（本文中的 8–13 t/s 为内存带宽推算）。
- 自行把 MT3 量化为 STQ1_0 后的译文质量。
- `llama-quantize --type STQ1_0` 是否真的失败（基于补丁文件清单的推断，未实际执行）。
