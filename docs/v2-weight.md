# v2 权重为什么还没启用

`AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF` 里的 `Hy-MT2-1.8B-1.25bit-v2.gguf` 与 v1
同尺寸（461,860,800 字节）、同架构（`hunyuan-dense`，32 层 / 2048 hidden /
16:4 GQA / vocab 120818），GGUF 头部逐字段比对后只发现两处实质差异：

| 字段 | v1 `Hy-MT2-1.8B-1.25Bit.gguf` | v2 `Hy-MT2-1.8B-1.25bit-v2.gguf` |
| --- | --- | --- |
| `general.name` | `HyMT2 1.8B 2bit Stride16` | `HyMT2 1.8B 1.25bit New` |
| `general.file_type` | 41 | 39 |
| 量化张量类型号 | **42** ×224 | **40** ×224 |
| 每 128 元素字节数 | 21（1.3125 bpw） | 21（1.3125 bpw，完全一致） |

块几何一致说明布局大概率没变，但**类型号 40 在本树不是 STQ1_0**：

- 本树 `ggml.h:430` 里 40 是 `LM_GGML_TYPE_NVFP4`（41 是 `Q1_0`，42 才是 `STQ1_0`），
  且 NVFP4 是真实实现过的类型，`ggml.c:741` 有完整 traits 表项
- v2 的 `general.file_type = 39` 在本树正好是 `LLAMA_FTYPE_MOSTLY_NVFP4`

也就是说上游已把 42 占给 `Q2_0`，AngelSlim 那份源码的编号相对本树整体位移。因此
**不能**把 `STQ1_0` 再注册一个 40 —— 那会覆盖掉 NVFP4，而且真实的 NVFP4 模型与
STQ-v2 模型声明出的文件头一模一样，只看类型号根本无法区分。

`patches/0004-stq1_0-v2-type40-alias.patch` 改成**读取时归一**：在
`llama-model-loader.cpp` 的 `create_tensor()` 里，当 `type == LM_GGML_TYPE_NVFP4`
且两个文件级特征同时成立时才改写类型号：

```
general.file_type    == 39
general.architecture == "hunyuan-dense"
```

真正的 NVFP4 模型不会是 `hunyuan-dense`，所以这两个条件同时成立时不存在歧义。
归一发生在 `lm_ggml_type_size(type)` 之前，因此 `nb[]`、`row_size`、kernel 全部按
`STQ1_0` 走；`ggml.h` 枚举、`type_traits` 表、NEON kernel、quantize 入口一个都没动。

## 归一位置：必须在 `nb[]` 计算之前

第一版把归一放在 `llama-model-loader.cpp` 的 `create_tensor()` 里（patch 0004），
**不足以解决问题**：`lm_ggml_nbytes()` 算的是 `type_size + Σ(ne[i]-1)*nb[i]` 的组合，
而 `nb[]` 早在 `gguf.cpp` 解析张量条目时就按当时的 `type_size` 定型了。只改 `type`
不重算 `nb`，得到的是「类型 42、步长 NVFP4」的混合体，偏移校验照样失败：

```
tensor 'blk.0.attn_k_norm.weight' has offset 203154464, expected 203572256
```

（`gguf.cpp` 里 `info.t.nb[0] = type_size;` 那一行就是定型点。）

真正的修复是 `patches/0005-stq1_0-v2-type40-alias-gguf.patch`：在 `gguf.cpp` 里读完
类型号、取 `type_size`/`blck_size` **之前**就归一，让 `nb[]` 一开始就按 42 算。改完后
v2 能正常加载：

```
TensaiJNI: loadModel OK, ptr=0xb400007d85110800
nativeActiveBackend: CPU: CPU
```

## 实测结论：能加载，但输出是错的

同一台机器、同一个包、同一句输入，只换权重文件：

| 权重 | 输出 |
| --- | --- |
| v1（类型号 42） | `今天的天气真的很不错。` |
| v2（类型号 40，经归一） | `你的任务是你的任务是你的任务是 gere cons雷诺… cons cons cons…` |

**块几何相同不等于码本语义相同。** 两个文件都是 21 字节 / 128 元素 = 1.3125 bpw，
354 个张量的偏移按「40→42、42 字节/256 元素」算全部自洽 —— 光看文件无法区分。
但归一之后 v2 的输出是退化重复，说明 AngelSlim 那套 40 型张量的码本或步长与本树的
`STQ1_0` 并不是同一套编码。

所以启用 v2 不是「改个类型号」能解决的，需要实现它真正的反量化内核。在此之前
`models-v1` 继续托管 v1 清单，客户端拿到的仍是已验证的权重。

## 还要做的

1. 向权重发布方确认 40 型张量的块布局（码本、元素到比特的映射），确认是同一套
   编码后用真实输出复验；若确实不同，再实现对应反量化。
2. 桌面评测（质量 + 速度）通过后再改 `YiModel.ENTRY` / `PACKAGE_DIGEST`，重新生成
   清单发布到 `models-v1`。
