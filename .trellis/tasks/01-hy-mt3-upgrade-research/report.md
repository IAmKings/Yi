# Hy-MT3 升级可行性调研报告

| 项 | 值 |
|---|---|
| 版本 | **v2**（2026-12-03 修订，见文末修订记录） |
| 调研日期 | 2026-12-02（初版）/ 2026-12-03（补充官方承诺） |
| 触发原因 | Hy 系列模型重新发布，评估是否把内置模型从 Hy-MT2-1.8B-1.25Bit 迁移到 Hy-MT3 |
| 结论 | **暂不升级，等待官方 AngelSlim 版 1.25bit**（官方已承诺 2026-12 初发布） |
| 代码影响 | 无（本次仅调研，未改动任何代码） |
| 复评条件 | 见第 10 节「重新评估的触发条件」 |

---

## 1. 结论先讲

**Hy-MT3 是一次实质性的质量升级，但目前没有 1.25bit 极限量化版本。**
官方 GGUF 最小的是 Q4_K_M（1286 MB），是现在 440 MB 模型的 **2.92 倍**。

在 440 MB 已是端侧可接受上限的前提下，直接替换不具备现实可用性。

**同时，自研量化这条路已被实测证伪**（详见 6.4）：STQ1_0 对小尺寸模型只能走
QAT（量化感知训练），对 base 权重直接做 PTQ 会产出尺寸正确但输出乱码的文件。

**好消息是官方已明确承诺发布。** 2026-11-26 官方在 HF Discussion #1 回复：

> 「AngelSlim 预计下周就会发布 Hy-MT3-1.8B 2bit 与 1.25bit gguf」
> 「STQ 对于小 size 模型只能 QAT。大 size 比如 Hy4 可以用 PTQ」

因此决定：

> **保持现状，等官方 AngelSlim 版 1.25bit 发布后，按第 10 节重新评估并升级。**
> 架构与语言能力没有变化风险（见第 5 节），届时升级成本很低。

现有 Hy-MT2-1.8B-1.25Bit 继续使用，v0.1.0 及后续版本不受影响。

---

## 2. 现状基线（调研时的线上状态）

| 项 | 值 |
|---|---|
| 模型仓库 | `tencent/Hy-MT2-1.8B-1.25Bit-GGUF` |
| 文件 | `Hy-MT2-1.8B-1.25Bit.gguf` |
| 体积 | 461,860,800 bytes（≈440.5 MiB） |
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

> 质量提升是真实且显著的。暂不升级的唯一原因是体积。

---

## 5. 关键发现：架构与 Hy-MT2 完全一致

这一点决定了「未来升级的代码成本很低」——**替换是纯粹的权重替换**。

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

**截至 2026-12-02，Hy-MT3 的 1.25bit 版本不存在。**

### 6.3 官方已承诺发布（2026-11-26）

来源：[HF Discussion #1 — Hy-MT3-1.8B 1.25-bit (STQ1_0)](https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/discussions/1)

| 时间 | 角色 | 内容 |
|---|---|---|
| 2026-11-25 02:22 | 用户 `wxjmodel` | 报告对 base 权重直接 PTQ 量化 STQ1_0 产出 461,860,736 字节（尺寸正确）但输出乱码；bf16 对照正常。询问 AngelSlim 是否计划发布 |
| **2026-11-26 05:11** | **官方 `HongHuang`** | **「1&2. AngelSlim 预计下周就会发布 Hy-MT3-1.8B 2bit 与 1.25bit gguf 3. STQ 对于小 size 模型只能 QAT。大 size 比如 Hy4 可以用 PTQ」** |

按「下周」推算，预计窗口为 **2026-11-30 ~ 2026-12-07**。
（2026-12-03 00:36 复核：AngelSlim 组织下尚无 Hy-MT3 条目，尚未发布。）

**发布方会是谁**：1.25bit / 2bit 这类极限量化一直由 **AngelSlim** 组织发布，
不是 `tencent` 组织。历史证据：

| 仓库 | 文件 | 体积 |
|---|---|---|
| `AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF` | `Hy-MT2-1.8B-1.25Bit.gguf` | 440.5 MB |
| | `Hy-MT2-1.8B-1.25bit-v2.gguf` | 440.5 MB |
| `AngelSlim/Hy-MT2-1.8B-2Bit-GGUF` | `Hy-MT2-1.8B-2Bit.gguf` | 572.7 MB |
| `AngelSlim/Hy-MT1.5-1.8B-1.25bit-GGUF` | — | — |

> **重要**：监视线必须盯 `AngelSlim` 组织。只看 `tencent` 组织会漏掉真正的发布。

预计未来产物命名：`AngelSlim/Hy-MT3-1.8B-1.25Bit-GGUF`，
体积预计仍在 **440 MB 量级**（1.25bit）或 **~573 MB**（2bit）。

### 6.4 为什么「自己量化」走不通（v2 新增，有实测证据）

v1 曾把自研量化列为「2–4 人日、质量未知」的可行方案，**这个判断已被证伪**：

| 事实 | 来源 |
|---|---|
| 对 base 权重走 `convert_hf_to_gguf` + `llama-quantize STQ1_0`，产物 **461,860,736 字节**（尺寸与官方 MT2 版几乎一致），但**输出是乱码** | Discussion #1 用户实测 |
| 同流程下 **bf16 对照是正常翻译** ⇒ 排除工具链/格式问题，问题在权重本身 | 同上 |
| 官方定性：**「STQ 对于小 size 模型只能 QAT」**，1.8B 属小尺寸，必须量化感知训练；「大 size 比如 Hy4 可以用 PTQ」 | 官方 `HongHuang` |
| `hunyuan_v1_dense` 的 Sherry QAT 公开流程不存在（现有开源代码是 Llama/ParetoQ 改的，移植成本高） | Discussion #1 提问方 |

**结论：缺的不是量化工具，是 QAT 训练出来的权重。**
我们无法在本地补出这一步，只能等官方（或自己做 QAT 训练，本项目不做）。

> **对 v1 的一处更正**：v1 附录推测「`llama-quantize --type STQ1_0` 大概率不被识别」。
> 实测表明工具链能跑通并产出尺寸正确的文件，失败原因纯粹是权重未经 QAT。
> 该推断已作废。

---

## 7. 方案对比与成本评估

### 方案 A：保持现状 + 等官方 1.25bit（**已采纳**）

| 项 | 值 |
|---|---|
| 代码改动 | 0 |
| 工期 | 0（等待期） |
| 代价 | 暂时拿不到 -43% / -74% 的质量提升；语言停留在 39 种 |
| 风险 | 官方延期（可控，仅影响体验不改动现有功能） |

### 方案 B：直接换 MT3 Q4_K_M

| 项 | 值 |
|---|---|
| 代码改动 | `ModelSpec` 常量、引擎补 `repetition_penalty`、ctx 上限压回 8192、语言表 39→102 |
| 工期 | 0.5–1 人日 |
| 附带收益 | 可以**删掉 patch 0003**（不再需要 STQ 内核），消除最大的维护风险 |
| 致命代价 | 下载/存储 **2.92×**；CPU 推理速度按内存带宽估算降至 1/3（**未实测**，粗估 8–13 tok/s） |

> 在「440 MB 已是端侧可接受上限」的约束下，**此方案被否决**。

### 方案 C：自行把 MT3 量化成 1.25bit —— **已排除（实测证伪）**

见 6.4：STQ1_0 对 1.8B 必须 QAT，PTQ 直接产出乱码。不是工程投入问题，是路线不通。
唯一的本地绕法是自己做 QAT 训练，成本远超收益，**不做**。

### 方案 D：换 MT3-7B / 30B-A3B

直接排除。7B 移动端体积进一步失控；30B-A3B 即使 Q4 也需 18 GB 级内存。

---

## 8. 升级时必须处理的事项（未来清单）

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

> 换到 Hy-MT3-1.25bit 时，如果官方文件同样使用 type id 42，这个债会一起带过来。
> 需要确认官方发布版的 type id，以及上游 PR #22836（仍 open，未合并）的进展。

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

### 8.6 EOS 停止问题（v2 新增，来自 Discussion #1）

讨论中同时报告了一个转换期问题：

> 转换 GGUF 时提示 `special_eos_id is not in special_eog_ids`，
> bf16 推理**不会在 EOS（token 120020）停止**，会继续往后幻觉。

对我们的影响：

- 当前引擎有「EOS / stop 序列兜底截断」，**可能**覆盖该问题；
- 但不能假定一定安全——如果 eog 集合缺失，llama.cpp 的采样循环本身不会终止，
  只能靠外层截断兜底，表现为输出末尾多出拖尾。

**升级验收项需增加一条**：长句 / 短句都要确认输出在句末正常停止，无拖尾、无续写。

### 8.7 工作区状态

当前工作区 `libs/llama.kt` submodule 未初始化（`git status` 显示为删除状态）。
真要动手时，需先：

```bash
git submodule update --init --recursive
bash libs/llama.kt/scripts/build-opencl.sh
bash libs/llama.kt/scripts/bootstrap.sh
```

---

## 9. 决策

**暂不升级，等待官方 AngelSlim 版 1.25bit 发布后按其发布结果复评。**

理由按优先级：

1. Hy-MT3 现无 1.25bit，官方最小 Q4_K_M 为 1286 MB，是现状的 2.92 倍，端侧不可接受。
2. 端侧模型体积 440 MB 已是当前设备与用户预期下的可用性上限。
3. 自行量化路线被实测证伪：STQ1_0 对 1.8B 必须 QAT，PTQ 产出乱码（6.4）。
4. **官方已明确承诺 AngelSlim 将发布 1.25bit / 2bit GGUF（预计 2026-12 初）**，
   等待是有明确终点的高性价比策略。
5. 架构与 chat template 完全一致，届时升级属纯权重替换，代码改动集中在常量、
   采样参数与语言表，成本远低于现在去做方案 B 的体积妥协。

---

## 10. 重新评估的触发条件

**主触发条件（官方承诺项）**：

1. `AngelSlim/Hy-MT3-1.8B-1.25Bit-GGUF` 出现 —— 预期体积 ~440 MB，**这是首选目标**。
2. `AngelSlim/Hy-MT3-1.8B-2Bit-GGUF` 出现 —— 预期体积 ~573 MB，作为体积放宽时的备选。

**次触发条件**：

3. `tencent` 组织同步发布对应的极限量化仓库。
4. 社区出现经实测可用的 Hy-MT3 1.25bit GGUF（需自行验证质量与 EOS 行为）。
5. 目标设备内存/存储规格显著提升，使 ~1.3 GB 模型变得可接受。
6. Hy-MT4 发布且首发生态自带极限量化。

### 监测命令（注意必须查 AngelSlim 组织）

```bash
# ① 直接探测预期仓库（最灵敏，命中即发布）
#    判定规则：HTTP 200 = 仓库存在；HTTP 401 = 不存在
#    （HF 对未知仓库统一返回 401 Invalid username or password，不泄漏存在性）
#    必须带 -L：镜像会先给 308 重定向，不跟随的话永远只看到 308
for org in AngelSlim tencent; do
  for q in 1.25Bit 2Bit; do
    code=$(curl -sL -o /dev/null -w "%{http_code}" \
      "https://hf-mirror.com/api/models/$org/Hy-MT3-1.8B-$q-GGUF")
    if [ "$code" = "200" ]; then echo "✅ 已发布: $org/Hy-MT3-1.8B-$q-GGUF"; \
    else echo "✗  $org/Hy-MT3-1.8B-$q-GGUF (http=$code)"; fi
  done
done

# ② 列组织下全部模型再筛（可发现命名变体，如 -v2）
curl -s "https://hf-mirror.com/api/models?author=AngelSlim&limit=100" | grep -iE "Hy-MT3"
curl -s "https://hf-mirror.com/api/models?author=tencent&limit=100"   | grep -iE "Hy-MT3.*(1\.25|2Bit)"
```

> 发布后注意检查是否存在 `-v2` 变体（Hy-MT2 时代 1.25Bit 与 2Bit 都有 v2 版本，
> 通常是质量迭代版，应优先评估 v2）。

---

## 11. 附录：调研方法与数据来源

| 数据 | 来源 |
|---|---|
| 模型仓库元数据 / 文件树 / LFS oid | `https://hf-mirror.com/api/models/...`（HuggingFace API 镜像） |
| 架构参数对比 | 各仓库 `config.json` 原文 |
| chat template 一致性 | 从 `model_info.gguf.chat_template` 取出后逐字节比对 |
| 采样参数 / 语言数 / 能力声明 | 模型卡 `README.md` 原文 |
| 官方承诺与 PTQ 失败复现 | [HF Discussion #1](https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/discussions/1)（2026-11-25 / 11-26） |
| AngelSlim 历史量化产物体积 | `AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF`、`AngelSlim/Hy-MT2-1.8B-2Bit-GGUF` 文件树 |
| llama.cpp type id 占用 | `ggml-org/llama.cpp` master `ggml.h` + commits 搜索 |
| STQ1_0 补丁内容 | `IAmKings/llama.kt` 仓库 `patches/0003-stq1_0-support.patch`（32,834 字符） |
| PR 状态 | `ggml-org/llama.cpp` PR #22836：**仍为 open，未合并**，最后更新 2026-11-17 |

**仍未验证项（需实测才能确认）**：

- Hy-MT3-1.8B Q4_K_M 在目标真机上的实际 tok/s（本文的 8–13 t/s 为内存带宽推算）。
- 官方 Hy-MT3 1.25bit 发布后，其质量相对 MT2 1.25bit 的实际提升幅度。
- 官方 Hy-MT3 1.25bit 使用的 ggml type id 是否仍为 42（关系到 8.1 的技术债）。
- Hy-MT3 的 EOS 停止问题在 app 现有兜底逻辑下是否完全不可见（8.6）。

---

## 修订记录

| 版本 | 日期 | 变更 |
|---|---|---|
| v1 | 2026-12-02 | 初版：确认无 1.25bit，四方案对比，结论暂不升级 |
| v2 | 2026-12-03 | ① 补充官方承诺（AngelSlim 将于 2026-12 初发布 1.25bit / 2bit）；② 新增 6.4，用实测证据**推翻** v1 对「自研量化可行」的判断，方案 C 从「可行但成本高」改为「已排除」；③ 更正 v1 附录中关于 `llama-quantize` 不识别的推断；④ 新增 8.6 EOS 停止问题；⑤ 修正监测目标为 AngelSlim 组织（v1 只查 tencent 会漏），并给出预期仓库名与体积；⑥ 决策从「无限期等待」细化为「等待官方承诺版本」 |
