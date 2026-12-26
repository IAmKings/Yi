# Hy-MT3 升级可行性调研报告

| 项 | 值 |
|---|---|
| 版本 | **v3**（2026-12-26 更新：发布实测、升级落地与清单切换，见文末新增章节） |
| 调研日期 | 2026-12-02（初版）/ 2026-12-03（补充官方承诺）/ 2026-12-26（升级验证） |
| 触发原因 | Hy 系列模型重新发布，评估是否把内置模型从 Hy-MT2-1.8B-1.25Bit 迁移到 Hy-MT3 |
| 结论 | **已升级**：Hy-MT3-1.8B-1.25bit 通过 type 44 归一补丁与真机验证，模型清单已切换；§8.2–8.5 质量项待做 |
| 代码影响 | 有：`llama.kt` patch 0006、模型清单 `models/hy-mt3-1.8b-1.25bit/1/manifest.json`、App 型号常量/文案与工作流路径 |
| 复评条件 | 已触发并完成，见第 10 节与文末「升级落地（2026-12-26）」 |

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
| v3 | 2026-12-26 | 追加「升级落地（2026-12-26）」：确认 Hy-MT3 的 STQ1_0 type id 为 44（非 42）；落地 llama.kt patch 0006 并真机验证；模型清单切换到 MT3；记录仍待处理的 §8.2–8.5 |

---

## 发布实测（2026-12-18）

> 2026-12-18 23:25（+0800）`scripts/watch-hy-mt3-release.sh` 返回 `RESULT: RELEASED ...`。
> 本节仅为监测记录，前文章节未改动。原始快照：`.dsh/hy-mt3-watch/released-20261218-232530.md`（数据源 `hf-mirror.com`）。

### 监测结果

- AngelSlim 组织下已出现 Hy-MT3-1.8B 极限量化仓库（4 个候选名命中，按大小写去重后为 2 个 GGUF 仓库），另有 2 个非 GGUF 的 BF16 源权重仓库。
- `tencent` 组织下无对应极限量化仓库：`tencent/Hy-MT3-1.8B-1.25Bit-GGUF`、`tencent/Hy-MT3-1.8B-2Bit-GGUF` 均返回 HTTP 401（未发布；该组织下 6 个 Hy-MT3 仓库均非极限量化）。

### 仓库元数据（`https://hf-mirror.com/api/models/<repo>`）

| 仓库 | createdAt | lastModified | gguf.total | gguf.architecture | gguf.context_length | 类型 |
| --- | --- | --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit` | 2026-12-14T13:20:45.000Z | 2026-12-17T08:11:12.000Z | — | — | — | BF16 源权重（`model.safetensors` 3,582,202,056 bytes，无 GGUF） |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-17T08:09:03.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 | GGUF |
| `AngelSlim/Hy-MT3-1.8B-1.25Bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-17T08:09:03.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 | GGUF（与上一行为同一仓库，repo sha `0d4aab47…`） |
| `AngelSlim/Hy-MT3-1.8B-2bit` | 2026-12-17T03:18:25.000Z | 2026-12-17T08:10:15.000Z | — | — | — | BF16 源权重（`model.safetensors` 3,582,202,056 bytes，无 GGUF） |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-17T08:08:45.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 | GGUF |
| `AngelSlim/Hy-MT3-1.8B-2Bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-17T08:08:45.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 | GGUF（与上一行为同一仓库，repo sha `a749811f…`） |

两个 GGUF 仓库的 `gguf.bos_token` 均为 `<｜hy_begin▁of▁sentence｜>`，`gguf.eos_token` 均为 `<｜hy_place▁holder▁no▁2｜>`；`gguf.chat_template` 均为 654 字节，与现役 `tencent/Hy-MT2-1.8B-1.25Bit-GGUF` 逐字节相同（新 1.25bit、新 2bit、现役三者一致）。

### GGUF 文件与下载地址

| 仓库 | 文件 | 体积 | LFS sha256 | 下载地址 |
| --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | `Hy-MT3-1.8B-1.25bit.gguf` | 440.5 MB（461,860,960 bytes） | `ee49647762285b7febad4cfa91b00ad0dcce08de7adc4e4645acb2740cf326cf` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF/resolve/main/Hy-MT3-1.8B-1.25bit.gguf |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | `Hy-MT3-1.8B-2bit.gguf` | 572.7 MB（600,535,168 bytes） | `e31af55485fc56411d18b6616388579bc3dc6f7b88be3c0f68d1ca6fbdf24c88` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-2bit-GGUF/resolve/main/Hy-MT3-1.8B-2bit.gguf |

### 同构判定与结论

- **与现役同构：是。** 新 1.25bit 与 2bit GGUF 的 `gguf.total` 均为 1,791,080,448（与现役 `tencent/Hy-MT2-1.8B-1.25bit-GGUF` 的 1,791,080,448 一致），`gguf.architecture` 均为 `hunyuan-dense`（与现役一致），`gguf.context_length` 均为 262144；chat_template 逐字节相同（654 bytes）。
- **能否直接替换：** 结构上属于纯权重替换，可按报告 §6 的路线用新 1.25bit 权重平替现役；§6.1「没有 1.25bit」的阻碍已被填补，产物落在 §6.3 预期的 ~440 MB 量级。体积对比：新 1.25bit 440.5 MB（461,860,960 bytes）vs 现役 440.5 MB（461,860,800 bytes，仅多 160 bytes）；sha256 由 `cc497fe8f033b52b…` 变为 `ee49647762285b7f…`。2bit 为 572.7 MB（600,535,168 bytes），同构，可作备选。
- **注意（实测元数据未覆盖、仍需验证）：** 新 GGUF 的 README 明确要求使用包含 [ggml-org/llama.cpp PR #22836](https://github.com/ggml-org/llama.cpp/pull/22836) STQ1_0 三元量化内核的 llama.cpp 构建，同为 ~1.31 bpw ternary STQ1_0；报告 §8.1 的 ggml type id（是否仍为 42）无法从 API 元数据取得，需在集成时确认；§8.2–§8.6（上下文按模型卡压回 8192、采样参数、102 语言表、指令措辞、EOS 停止验收）仍按报告清单处理。

---

## 发布实测（2026-12-19）

> 2026-12-19 20:00（+0800）`scripts/watch-hy-mt3-release.sh` 返回 `RESULT: RELEASED ...`。本节仅为监测记录，前文章节未改动。原始快照：`.dsh/hy-mt3-watch/released-20261219-200024.md`（数据源 `hf-mirror.com`）。

### 监测结果

- AngelSlim 组织下已发布 Hy-MT3-1.8B 极限量化（6 个候选名命中，按大小写去重后为 2 个 GGUF 仓库 + 2 个 BF16 源权重仓库）。
- `tencent` 组织下无对应极限量化仓库：`tencent/Hy-MT3-1.8B-1.25Bit-GGUF`、`tencent/Hy-MT3-1.8B-2Bit-GGUF` 均返回 HTTP 401（未发布）。

### 仓库元数据（`https://hf-mirror.com/api/models/<repo>`）

| 仓库 | createdAt | lastModified | gguf.total | gguf.architecture | gguf.context_length | 备注 |
| --- | --- | --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 | sha `469fb4f8…`（`…1.25Bit-GGUF` 为同一仓库） |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 | sha `b00d5c27…`（`…2Bit-GGUF` 为同一仓库） |
| `AngelSlim/Hy-MT3-1.8B-1.25bit` | 2026-12-14T13:20:45.000Z | 2026-12-18T17:53:45.000Z | — | — | — | BF16 源权重（无 GGUF） |
| `AngelSlim/Hy-MT3-1.8B-2bit` | 2026-12-17T03:18:25.000Z | 2026-12-17T08:10:15.000Z | — | — | — | BF16 源权重（无 GGUF） |

两个 GGUF 仓库的 `gguf.bos_token` 均为 `<｜hy_begin▁of▁sentence｜>`，`gguf.eos_token` 均为 `<｜hy_place▁holder▁no▁2｜>`；`gguf.chat_template` 均为 596 字符 / 654 UTF-8 字节，与现役 `tencent/Hy-MT2-1.8B-1.25Bit-GGUF` 逐字节相同（SHA-256 前缀 `b7491ec0e9c869df`）。

### GGUF 文件与下载地址

| 仓库 | 文件 | 体积 | LFS sha256 | 下载地址 |
| --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | `Hy-MT3-1.8B-1.25bit.gguf` | 440.5 MB（461,860,960 bytes） | `ee49647762285b7febad4cfa91b00ad0dcce08de7adc4e4645acb2740cf326cf` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF/resolve/main/Hy-MT3-1.8B-1.25bit.gguf |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | `Hy-MT3-1.8B-2bit.gguf` | 572.7 MB（600,535,168 bytes） | `e31af55485fc56411d18b6616388579bc3dc6f7b88be3c0f68d1ca6fbdf24c88` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-2bit-GGUF/resolve/main/Hy-MT3-1.8B-2bit.gguf |

### 同构判定与结论

- **与现役同构：是。** 新 1.25bit 与 2bit GGUF 的 `gguf.total` 均为 1,791,080,448、`gguf.architecture` 均为 `hunyuan-dense`、`gguf.context_length` 均为 262144，三项与现役 `tencent/Hy-MT2-1.8B-1.25Bit-GGUF` 逐一相同；chat_template 逐字节相同 ⇒ 属纯权重替换（tokenizer 与 chat template 可原样复用）。
- **能否按报告 §6 直接替换：** §6.1「没有 1.25bit」的阻碍已被填补，可按 §6.3 预期路线替换现役 1.25bit 权重。新 1.25bit 440.5 MB（461,860,960 bytes）比现役 440.5 MB（461,860,800 bytes）仅多 160 bytes；sha256 由 `cc497fe8…` 变为 `ee496477…`。2bit 为 572.7 MB，同构，可作备选。
- **仍需验证（元数据未覆盖）：** 新 GGUF 仍为 STQ1_0 三元量化，需确认 ggml type id 是否仍为 42（报告 §8.1）；§8.2–§8.6（上下文压回 8192、采样参数、102 语言表、指令措辞、EOS 停止验收）仍按报告清单处理。

---

## 发布实测（2026-12-21）

> 2026-12-21 20:00（+0800）`scripts/watch-hy-mt3-release.sh` 返回 `RESULT: RELEASED ...`。本节仅为监测记录，前文章节未改动。原始快照：`.dsh/hy-mt3-watch/released-20261221-200019.md`（数据源 `hf-mirror.com`）。

### 监测结果

- AngelSlim 组织下命中 6 个候选名（大小写去重后为 2 个 GGUF 仓库 + 2 个 BF16 源权重仓库）。
- `tencent/Hy-MT3-1.8B-1.25Bit-GGUF`、`tencent/Hy-MT3-1.8B-2Bit-GGUF` 仍返回 HTTP 401（未发布）。

### 仓库元数据（`https://hf-mirror.com/api/models/<repo>`）

| 仓库 | createdAt | lastModified | gguf.total | gguf.architecture | gguf.context_length |
| --- | --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 |
| `AngelSlim/Hy-MT3-1.8B-1.25Bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 |
| `AngelSlim/Hy-MT3-1.8B-2Bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 |
| `AngelSlim/Hy-MT3-1.8B-1.25bit` | 2026-12-14T13:20:45.000Z | 2026-12-18T17:53:45.000Z | — | — | — |
| `AngelSlim/Hy-MT3-1.8B-2bit` | 2026-12-17T03:18:25.000Z | 2026-12-17T08:10:15.000Z | — | — | — |

大/小写 GGUF 名称指向同一仓库（sha 分别为 `469fb4f8…`、`b00d5c27…`）；两款 BF16 仓库无 GGUF 字段。

### GGUF 文件与下载地址

| 仓库 | 文件 | 体积 | LFS sha256 | 下载地址 |
| --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | `Hy-MT3-1.8B-1.25bit.gguf` | 440.5 MB（461,860,960 bytes） | `ee49647762285b7febad4cfa91b00ad0dcce08de7adc4e4645acb2740cf326cf` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF/resolve/main/Hy-MT3-1.8B-1.25bit.gguf |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | `Hy-MT3-1.8B-2bit.gguf` | 572.7 MB（600,535,168 bytes） | `e31af55485fc56411d18b6616388579bc3dc6f7b88be3c0f68d1ca6fbdf24c88` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-2bit-GGUF/resolve/main/Hy-MT3-1.8B-2bit.gguf |

### 同构判定与结论

- **与现役同构：是。** 两款新 GGUF 的 `gguf.total`=1,791,080,448、`gguf.architecture`=`hunyuan-dense`、`gguf.context_length`=262144，与现役 `tencent/Hy-MT2-1.8B-1.25Bit-GGUF`（1,791,080,448 / `hunyuan-dense` / 262144）逐项一致 ⇒ 属纯权重替换（tokenizer 与 chat template 可原样复用）。
- **能否按报告 §6 直接替换：** 可以——§6.1「没有 1.25bit」的阻碍已被填补，可按 §6.3 预期路线替换现役 1.25bit 权重。体积对比：新 1.25bit 440.5 MB（461,860,960 bytes）vs 现役 440.5 MB（461,860,800 bytes，仅多 160 bytes），sha256 由 `cc497fe8…` 变为 `ee496477…`；2bit 为 572.7 MB，同构，可作备选。
- **仍需验证（元数据未覆盖）：** STQ1_0 的 ggml type id 是否仍为 42（§8.1），以及 §8.2–§8.6（上下文、采样参数、语言表、指令措辞、EOS 停止验收）按报告清单处理。

---

## 发布实测（2026-12-23）

> 2026-12-23 20:00（+0800）执行 `bash scripts/watch-hy-mt3-release.sh`，返回 `RESULT: RELEASED ...`。本节为监测记录，仅追加，前文章节未改动。原始快照：`.dsh/hy-mt3-watch/released-20261223-200018.md`（数据源 `hf-mirror.com`）。

### 监测结果

- AngelSlim 组织已发布（列表命中）：`AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF`（含大小写变体 `…1.25Bit-GGUF`）、`AngelSlim/Hy-MT3-1.8B-2bit-GGUF`（含大小写变体 `…2Bit-GGUF`），以及两个无 GGUF 的 BF16 源权重仓库 `AngelSlim/Hy-MT3-1.8B-1.25bit`、`AngelSlim/Hy-MT3-1.8B-2bit`。
- `tencent/Hy-MT3-1.8B-1.25Bit-GGUF`、`tencent/Hy-MT3-1.8B-2Bit-GGUF` 仍返回 HTTP 401（未发布）；tencent 组织下 7 个 Hy-MT3 仓库均非极限量化。

### 仓库元数据（`https://hf-mirror.com/api/models/<repo>`）

| 仓库 | createdAt | lastModified | gguf.total | gguf.architecture | gguf.context_length |
| --- | --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 |

大小写仓库名指向同一仓库（sha 分别为 `469fb4f8…`、`b00d5c27…`）；`gguf.bos_token` 均为 `<｜hy_begin▁of▁sentence｜>`，`gguf.eos_token` 均为 `<｜hy_place▁holder▁no▁2｜>`，chat_template 与现役一致。

### GGUF 文件与下载地址

| 仓库 | 文件 | 体积 | LFS sha256 | 下载地址 |
| --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | `Hy-MT3-1.8B-1.25bit.gguf` | 440.5 MB（461,860,960 bytes） | `ee49647762285b7febad4cfa91b00ad0dcce08de7adc4e4645acb2740cf326cf` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF/resolve/main/Hy-MT3-1.8B-1.25bit.gguf |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | `Hy-MT3-1.8B-2bit.gguf` | 572.7 MB（600,535,168 bytes） | `e31af55485fc56411d18b6616388579bc3dc6f7b88be3c0f68d1ca6fbdf24c88` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-2bit-GGUF/resolve/main/Hy-MT3-1.8B-2bit.gguf |

### 同构判定与结论

- **与现役同构：是。** 新 1.25bit 与 2bit GGUF 的 `gguf.total` 均为 1,791,080,448、`gguf.architecture` 均为 `hunyuan-dense`、`gguf.context_length` 均为 262144，与现役 `tencent/Hy-MT2-1.8B-1.25Bit-GGUF`（1,791,080,448 / `hunyuan-dense` / 262144）逐项相同；chat_template 逐字节相同 ⇒ 属纯权重替换，tokenizer 与 chat template 可原样复用。
- **能否按报告 §6 直接替换：** 可以——§6.1「没有 1.25bit」的阻碍已被填补，可按 §6.3 预期路线替换现役 1.25bit 权重。对比现役 440.5 MB（461,860,800 bytes，sha256 `cc497fe8…`）：新 1.25bit 440.5 MB（461,860,960 bytes，仅多 160 bytes），sha256 为 `ee496477…`；2bit 为 572.7 MB，同构，可作备选。
- **仍需验证（元数据未覆盖）：** STQ1_0 的 ggml type id 是否仍为 42（§8.1），以及 §8.2–§8.6（上下文压回 8192、采样参数、102 语言表、指令措辞、EOS 停止验收）按报告清单处理。

---

## 发布实测（2026-12-25）

> 2026-12-25 20:00（+0800）执行 `bash scripts/watch-hy-mt3-release.sh`，返回 `RESULT: RELEASED ...`。本节为监测记录，仅追加，前文章节未改动。原始快照：`.dsh/hy-mt3-watch/released-20261225-200041.md`（数据源 `hf-mirror.com`）。

### 监测结果

- AngelSlim 组织下已发布 Hy-MT3-1.8B 极限量化：1.25bit 与 2bit GGUF 均已上线（含大小写别名，按仓库 sha 去重后为 2 个 GGUF 仓库）；另有两个无 GGUF 的 BF16 源权重仓库。
- `tencent/Hy-MT3-1.8B-1.25Bit-GGUF`、`tencent/Hy-MT3-1.8B-2Bit-GGUF` 仍返回 HTTP 401（未发布）；tencent 组织下 7 个 Hy-MT3 仓库均非极限量化。

### 仓库元数据（`https://hf-mirror.com/api/models/<repo>`）

| 仓库 | createdAt | lastModified | gguf.total | gguf.architecture | gguf.context_length |
| --- | --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | 2026-12-17T03:18:25.000Z | 2026-12-18T17:53:43.000Z | 1,791,080,448 | `hunyuan-dense` | 262144 |

大小写别名（`…1.25Bit-GGUF`、`…2Bit-GGUF`）分别指向同一仓库（repo sha 前缀 `469fb4f8…`、`b00d5c27…`）。两款 GGUF 的 `gguf.bos_token` 均为 `<｜hy_begin▁of▁sentence｜>`，`gguf.eos_token` 均为 `<｜hy_place▁holder▁no▁2｜>`，chat_template 与现役一致。

### GGUF 文件与下载地址

| 仓库 | 文件 | 体积 | LFS sha256 | 下载地址 |
| --- | --- | --- | --- | --- |
| `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` | `Hy-MT3-1.8B-1.25bit.gguf` | 440.5 MB（461,860,960 bytes） | `ee49647762285b7f…` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF/resolve/main/Hy-MT3-1.8B-1.25bit.gguf |
| `AngelSlim/Hy-MT3-1.8B-2bit-GGUF` | `Hy-MT3-1.8B-2bit.gguf` | 572.7 MB（600,535,168 bytes） | `e31af55485fc5641…` | https://huggingface.co/AngelSlim/Hy-MT3-1.8B-2bit-GGUF/resolve/main/Hy-MT3-1.8B-2bit.gguf |

### 同构判定与结论

- **与现役同构：是。** 新 1.25bit 与 2bit GGUF 的 `gguf.total` 均为 1,791,080,448、`gguf.architecture` 均为 `hunyuan-dense`、`gguf.context_length` 均为 262144，与现役 `tencent/Hy-MT2-1.8B-1.25Bit-GGUF`（1,791,080,448 / `hunyuan-dense` / 262144）相同 ⇒ 属纯权重替换，tokenizer 与 chat template 可原样复用。
- **能否按报告 §6 直接替换：** 可以——§6.1「没有 1.25bit」的阻碍已被填补，可按 §6.3 预期路线替换现役 1.25bit 权重。对比现役 440.5 MB（461,860,800 bytes，sha256 `cc497fe8…`）：新 1.25bit 440.5 MB（461,860,960 bytes，仅多 160 bytes），sha256 为 `ee496477…`；2bit 为 572.7 MB，同构，可作备选。
- **仍需验证（元数据未覆盖）：** STQ1_0 的 ggml type id 是否仍为 42（§8.1），以及 §8.2–§8.6（上下文压回 8192、采样参数、102 语言表、指令措辞、EOS 停止验收）按报告清单处理。

---

## 升级落地（2026-12-26）

> 发布核对 + llama.kt 补丁 + 真机实测 + 清单切换记录。前文 v2 的「暂不升级」是 2026-12-03 的阶段性结论；本节起以切换后的仓库清单为准；真正发布到线上需与新版 APK 配套。

### 1. 目标模型与文件头实测

- 选用仓库：`AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF`（HF repo sha `469fb4f878f01d88f600eefc38de71b4f527ebca`，license Apache-2.0）
- 文件：`Hy-MT3-1.8B-1.25bit.gguf`
  - 体积：**461,860,960 bytes**（440.5 MiB，比现役 MT2 的 461,860,800 多 160 bytes）
  - sha256：`ee49647762285b7febad4cfa91b00ad0dcce08de7adc4e4645acb2740cf326cf`（整文件下载到本机后 `shasum -a 256` 核对一致）
  - 三个下载源 HEAD 均返回 200 且 `Content-Length=461860960`：ModelScope（国内直连）、`huggingface.co`、`hf-mirror.com`
- GGUF 文件头（自写解析器读取前 8 MB）与 MT2 v1 对比：

| 项 | 现役 MT2 1.25bit | Hy-MT3 1.25bit |
|---|---|---|
| 张量总数 | 354（129 F32 + 1 Q6_K + 224 量化） | 354（同左） |
| 张量名 / 维度 / 数据偏移 | — | **逐项完全一致** |
| 量化张量类型 | ggml type **42** | ggml type **44** |
| `general.file_type` | 41 | **43** |
| 量化块几何 | 42 B / 256 权重（1.3125 bpw） | 同左（首个量化张量 4096 块 scale 全为正、nibble 分布一致） |
| tokenizer tokens / merges / token_type | 120818 / 119758 / 120818 | 逐项 sha256 一致 |
| `tokenizer.chat_template` | 596 字符 | 逐字节一致（sha256 前缀 `b7491ec0e9c869df`） |
| 额外元数据 | — | `general.sampling.penalty_repeat=1.05`、`add_bos/eos=False`、`clean_spaces=True` |

- **type id 结论：新模型不是 42。** 上游 `ggml-org/llama.cpp` master 已把 42 占给 `Q2_0`、43 占给 `F8_E4M3`；PR #22836（仍 open，最后更新 2026-11-17，原始 diff 里写 `GGML_TYPE_STQ1_0=43` / `MOSTLY_STQ1_0=42`）合回 master 重新编号后，STQ1_0 落在 **44**，`general.file_type` 落在 **43**。载荷本身仍是同一套 STQ1_0（张量偏移与块大小逐字节对齐 MT2）。
- 因此 §8.1 的悬念已解：结构同构成立，但当时 vendored `llama.kt` 的 `LM_GGML_TYPE_COUNT=43` 不认 44，原样加载会在 `gguf.cpp` 报 `tensor '...' has invalid ggml type 44`，**不能免补丁直接用**。

### 2. 引擎补丁（llama.kt patch 0006）

- 子模块 `libs/llama.kt` 提交 `7406383`（父 `9e8b0c3`），外层仓库提交 `4ec7de7`；新增补丁文件 `patches/0006-stq1_0-hymt3-type44-alias.patch`，在干净的 `9e8b0c3` 上 `git apply --check` 通过。
- 判定与改动：
  - 条件：`general.file_type == 43` **且** `general.architecture == "hunyuan-dense"`；
  - `gguf.cpp`：在张量类型范围检查**之前**把 type 44 归一为 `LM_GGML_TYPE_STQ1_0(42)`（与既有 type 40 归一同样先于 `type_size / blck_size / nb[]` 计算）；
  - `llama-model-loader.cpp`：`create_tensor()` 里同步做一次 44→STQ1_0 映射；
  - `ggml.h` 枚举、`type_traits`、NEON kernel 均未动。
- 编译注意：本地工作树缺被 `.gitignore` 忽略的 Vulkan 生成 shader（`ggml-vulkan/shaders/*.cpp`），首次 `:app:assembleDebug` 链接报 `matmul_f32_f32_data` 等未定义；用 `third_party/llama.cpp` + `glslc` 重新生成 136 个 shader 后编译通过（1m26s）。这与补丁无关，但新机器首次构建需要先 bootstrap 或重跑 shader 生成。

### 3. 真机验证（2026-12-26，23078PND5G / Android 14 / arm64-v8a / 0.3.3 debug）

- 加载：日志 `llama_model_loader: - type stq1_0: 224 tensors` → `TensaiJNI: loadModel OK` → 后端 `CPU: CPU`；metadata `fileType=43`、`file_size_bytes=461860960`、`param_count=1791080448`；加载耗时 1613 ms。
- 走 App 正式引擎路径（内置 chat template + 现有 MT2 采样参数 `temp=0.7 / top_k=20 / top_p=0.6 / min_p=0.05`）的仪器测试结果：

| 用例 | 输出 | 采样 token / 上限 | 耗时 |
|---|---|---|---|
| EN→ZH 短句 `The weather is really nice today.` | `今天天气真不错。` | 4 / 256 | 4460 ms |
| EN→ZH 长段（设计评审会议通知，3 句） | `设计评审定于周四下午在三楼的大会议室进行。请确保投影仪已连接，且幻灯片是最新的。如无法出席，请在周三中午前将您的意见发送给设计团队，以便他们在会议前予以采纳。` | 44 / 512 | 11829 ms |
| ZH→EN 短句 `今天的天气真好。` | `The weather is really nice today.` | 6 / 256 | 8841 ms |

- 真实 UI 路径（侧载同一份 GGUF、点「翻译」）短句实测亦正常输出 `今天天气真好。`。
- **EOS / 停止验收**：长段 44 tokens 明显小于 512 上限且自然停在句号，未出现 §8.6 担心的不停止继续幻觉；三个用例均无 `<｜hy_Assistant｜>` 等模板片段泄漏、无 `U+FFFD` 乱码、无指令回显。
- 回归：恢复现役 MT2 权重后重新加载 `loadModel OK`；`:app:testDebugUnitTest` 通过。上述耗时来自 debug 原生构建，不能当作性能基准。
- 备注：验证用 `connectedDebugAndroidTest` 跑完后 Gradle 自动卸载了 App，清掉了真机上该 App 的私有数据（历史/设置）；已重装主 debug APK、恢复「所有文件访问权限」并切回共享默认目录，共享目录里的 MT2 权重未受影响且重新加载成功。测试用临时仪器测试与侧载模型均已清理。

### 4. 模型清单与 App 切换

- 清单路径：`models/hy-mt2-1.8b-1.25bit/1/manifest.json` → **`models/hy-mt3-1.8b-1.25bit/1/manifest.json`**
  - `modelId = hy-mt3-1.8b-1.25bit`，`compatVersion = 1`（tokenizer / chat template 未变，不需要递增）
  - `entry = Hy-MT3-1.8B-1.25bit.gguf`，`totalBytes = 461860960`
  - `urls` 顺序：ModelScope → huggingface.co → hf-mirror（三家均已探测可达；派生 hf-first 清单仍由 `models.yml` 自动生成）
  - `engine.version = 7406383`
  - 新内容指纹（contentId）＝ **`2577295f493454fa6811abe83e4b71833bb8f453d389488d9c3226a9d490e154`**（由 `{path,size,sha256}` 规范化算得；旧值 `a53bbbef…298f` 对应 MT2）
- App 常量同步：`YiModel.ID / PACKAGE_DIGEST / ENTRY / SIZE_BYTES`（`ModelShelfInstaller.kt`）；`ModelSpec` 默认 repo/revision/fileName/sizeBytes/sha256 与 `Models.HY_MT3_1_8B_1_25BIT`（`ModelRepository.kt`）；debug 下载源探针（`MainViewModel.kt`）；UI 型号文案（`MainScreen.kt`）。
- 工作流路径同步：`.github/workflows/models.yml`（`SRC` 与 release notes 说明）、`.github/workflows/release.yml`（`MODEL_MANIFEST`）。
- 其他文档：README 模型权重链接改指 Hy-MT3；`docs/llama-kt.md` 补 patch 0006 说明；CHANGELOG `[Unreleased]` 记录本次切换。
- **兼容性提示**：旧版（0.3.3 及以前）APK 硬编码旧 `PACKAGE_DIGEST`，线上清单一旦换成 MT3 会因 contentId 不一致拒绝下载；已装好的 MT2 仍可离线使用。本次仅改仓库文件，未提交推送、未触发 `models-v1` 发布，真正上线需与新版 APK 配套发版。

### 5. 本次未做（后续项）

- §8.2 上下文上限：设置里仍可按 MT2 习惯选到更高值，尚未压回 8192。
- §8.3 采样参数：引擎/App 仍用 MT2 参数（保留 `min_p=0.05`，未加 `repetition_penalty=1.05`；`SamplingParams`/JNI 目前没有 repetition penalty 入参，需要扩接口）。
- §8.4 语言表：`Languages.kt` 仍为 MT2 的 38 种，未扩到 102 种。
- §8.5 指令措辞：`TranslationPrompts` 仍为 MT2 的 `Translate the following text into …` 句式，未切换 Hy-MT3 模型卡推荐措辞。
- 版本号 / CHANGELOG 版本小节尚未切到新版本；MT3 与 MT2 的更大规模质量对比、真机速度基准未做。

### 6. 真机下载流程验证（2026-12-26，staging 清单）

> 目的：在不动线上 `models-v1`（仍托管 MT2，避免旧版客户端立即失配）的前提下，把「拉清单 → 选源探测 → 下载 → 校验 → 安装 → 加载 → 翻译」整条链路在真机上跑通。

- 方式：临时创建 GitHub release `models-staging-verify`（上传同一份 MT3 `manifest.json` 与派生 `manifest-hf-first.json`，因 gh-proxy 对旧 404 有缓存，staging URL 带 `?stg=1` 绕过），把 debug APK 的两条清单地址临时指向 staging；验证后立即删除该 release 并恢复 `YiModel.MANIFEST_URL*` 重新构建。
- 真机结果（23078PND5G / Android 14 / 安装 0.3.3 debug，`MANAGE_EXTERNAL_STORAGE=allow`，共享默认目录）：
  - 初态：`模型未安装 — Hy-MT3-1.8B (1.25bit, 440MB)`（旧 MT2 包不匹配新 id/digest）；
  - 探测：ModelScope CDN `206`（可续传，首字节 0x47='G'）；hf-mirror 在手机上 DNS 失败、huggingface.co 与 gh-proxy 探针超时（仅 debug 诊断探针；真正下载走 ModelScope 成功）；
  - 下载：日志 `YiModel : ensure ready, bytes=461860960 network=461860960`，界面从「下载中 311.0 MB / 440.5 MB」变为「就绪 · 后端：CPU: CPU」；耗时约 30 秒（22:47:56→22:48:27，按设备网络波动）；
  - 落盘与校验：文件位于 `/sdcard/Documents/ModelLibrary/packages/2577295f493454fa6811abe83e4b71833bb8f453d389488d9c3226a9d490e154/payload/Hy-MT3-1.8B-1.25bit.gguf`，大小 461,860,960；设备端 `sha256sum` 结果 `ee49647762285b7febad4cfa91b00ad0dcce08de7adc4e4645acb2740cf326cf` 与清单一致；`manifest.json` / `ready.json` 已生成；
  - 自动加载：`type stq1_0: 224 tensors` → `loadModel OK` → `nativeActiveBackend: CPU: CPU`；界面文案 `Hy-MT3-1.8B · CPU · 4096 ctx`；
  - 翻译：在 App 输入框输入 `The weather is really nice today.` → 输出 `今天天气真好。`；未手动重载模型。
- 恢复与复验：staging release 已删除，代码已还原为正式 `models-v1` 地址并重新构建；重装正式 debug APK 后，App 直接复用已下载的 MT3 包（路径同上）加载成功，输入 `I love Reading books.` 输出 `我喜欢读书。`。`:app:testDebugUnitTest` 通过。设备上旧 MT2 包仍在共享库中（rollback 可留），但新 App 的 `ModelRef` 指向 MT3。
- 仍未做：**没有推送 commits，也没有发布线上 `models-v1` 新清单**。线上当前仍是 MT2；要正式放开下载，需要把 `libs/llama.kt` 的 `7406383` 与外层 `master` 推送到 GitHub（或手动更新 `models-v1` 资产），并发布带新 `PACKAGE_DIGEST` 的 APK。旧版 App 不兼容新清单。
