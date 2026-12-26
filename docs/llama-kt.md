# llama.kt 集成与本地补丁

推理引擎是 [llama.kt](https://github.com/hokanosekai/llama.kt)（底层 llama.cpp）。
这一页记录为跑通 1.25-bit 权重而做的五件事，都是「不这么做就跑不起来」的那种。
现役 Hy-MT3 的 1.25bit GGUF 换号到 type 44，靠补丁 0006 归一，见第 1 节与文末清单。

## 1. STQ1_0 内核（ggml type id 42）

该 1.25bit GGUF 依赖上游 [PR #22836](https://github.com/ggml-org/llama.cpp/pull/22836)
（Sherry 1.3125 bpw 三值量化 + ARM NEON `vqtbl2q`/`vdotq` vec_dot 内核），截至
撰写时 llama.cpp master **未合并**。`libs/llama.kt/patches/0003-stq1_0-support.patch`
把 PR 的 C 侧改动移植到 vendored 改名体系：

- `LM_GGML_TYPE_STQ1_0 = 42`（vendored llama.cpp 无 `GGML_TYPE_Q2_0`，42 正好是
  空槽，与 AngelSlim GGUF 里的张量 type id 42 对齐）、TYPE_COUNT 43、
  `LLAMA_FTYPE_MOSTLY_STQ1_0 = 42`；
- 现役 `AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF` 用的是 PR #22836 合回上游 master 后的
  编号：上游已占 42（Q2_0）、43（F8_E4M3），所以它的 STQ1_0 张量声明为 type **44**、
  `general.file_type=43`。补丁 0006 在 `file_type==43 && arch=="hunyuan-dense"` 时把
  44 归一为 `STQ1_0`（`gguf.cpp` 范围检查之前 + `llama-model-loader.cpp` 各一处）；
- block 布局（ggml-common.h）/ 码本（quantize + dequantize）/ CPU vec_dot
  （ARM NEON 内核 + arch-fallback 兜底）/ llama-model-loader ftype。
- 桌面验证（Mac）：与 vendored 同源代码跑 `llama-cli`，
  *"The weather is really nice today."* → 「今天天气真的很不错。」 tg ≈ 48 t/s。

## 2. macOS bootstrap 适配

- llama.kt 的 `sed -i -e`（GNU）与 `nproc` 在 macOS 原生断裂；本地经 GNU sed
  （`brew install gnu-sed`）与 `nproc` shim（`.dsh/bin/`）解决，符号改名
  （`ggml_` → `lm_ggml_`）才真正生效。
- `tensai_jni.cpp` 是**已手工改名**的胶水印，故在 sweep 中跳过（否则重复前缀
  `lm_lm_ggml…`）。

## 3. ggml version macros

vendored CMakeLists 补 `-DLM_GGML_VERSION / LM_GGML_COMMIT`（patch 0002）——
上游由 build 系统注入，而 vendored CMake 缺失，编译期报「未声明」。

## 4. Vulkan UMA 补丁重生（patch 0001）

以 vendored 源码现状重新生成，逻辑与上游 llama.kt 相同（64-bit CEIL_DIV）。
本 app 固定 CPU 推理，Vulkan 仅用于保持编译完整性。实测（Adreno 830，`ngl=all`）
tg 仅 ~9 tok/s，比 CPU 慢 2–3 倍 —— UMA 设备上 dense 模型 CPU 优于 Vulkan，与上游结论
一致。**因此 app 默认 CPU-only**，GPU/NPU 暂不启用。

## 5. 离线推理的正确姿势（一次调试实录）

最初用「官方翻译指令直连 completion」在真机上产出退化文本（英文闲聊、杂语重复、
`<｜hy_begin…` 特殊字符泄漏）—— 同引擎参数的 llama.kt bench 复现 ⇒ 与 STQ1_0 内核
无关；根因是 raw prompt **缺少 Hunyuan 的 chat 包络**，模型退化为 base-LM 行为
（桌面 `llama-cli -st` 内部自带模板所以干净）。

最终方案：走 **GGUF 内置 chat template**
（`LlamaEngine.formatChat(messages, enableThinking=false)`）生成包络 prompt 再
`completion()` 流式输出。详见 `.trellis/spec/backend/llm-inference-contract.md`。

## 补丁清单

| 补丁 | 作用 |
|---|---|
| `0001-vulkan-uma-descriptor-ceildiv.patch` | Vulkan UMA 64-bit CEIL_DIV |
| `0002-vendored-ggml-version-defines.patch` | 补 `LM_GGML_VERSION` / `LM_GGML_COMMIT` |
| `0003-stq1_0-support.patch` | STQ1_0 量化类型（移植 PR #22836） |
| `0004-stq1_0-v2-type40-alias.patch` | v2 类型号 40 → 42（loader 层） |
| `0005-stq1_0-v2-type40-alias-gguf.patch` | v2 类型号 40 → 42（gguf 解析层，真正生效的那个） |
| `0006-stq1_0-hymt3-type44-alias.patch` | Hy-MT3 类型号 44 → 42（gguf 解析层 + loader 层） |

补丁在 `bootstrap.sh` 里应用，且断言必须能干净打上 —— 源码漂移时会直接报错而不是
静默跳过。改完 cpp 一定要写成 patch 文件，因为 bootstrap 会重新生成 `src/main/cpp`。

v2 那两个补丁为什么只解决了「能加载」而不解决「算得对」，见
[v2-weight.md](v2-weight.md)。
