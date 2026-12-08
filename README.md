# 譯 — Android 纯离线翻译（Compose + llama.kt + Hy-MT2-1.8B @ 1.25-bit）

**譯** 是一台装进口袋的离线翻译机：权重就在机身里，翻译全程不经云端。
底层是 [AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF](https://huggingface.co/AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF)
——腾讯 Hunyuan「快思考」翻译模型家族的 1.8B 版本，经 AngelSlim **Sherry 1.25-bit
（STQ1_0, 1.3125 bpw）极限量化后单文件仅 440MB**。
同期发布的 `v2` 权重（`Hy-MT2-1.8B-1.25bit-v2.gguf`）容器几何与 v1 完全相同，
但把张量类型号从 42 改成了 **40**。patch 0004/0005 已能在读取时归一、让 v2 正常
加载，但 A/B 实测输出退化（码本并不等价），**0.3.x 仍然发布 v1**，详见文末
「v2 权重为什么还没启用」。当前发布基线：

| 项目 | 值 |
| --- | --- |
| 模型文件 | `Hy-MT2-1.8B-1.25Bit.gguf` · 461,860,800 bytes |
| SHA-256 | `cc497fe8f033b52b3b8b00a7669e9661435432f9d4cd43f7ed24400c01507a93` |
| 内容指纹 | `a53bbbef38cb0ecc02d6611a09a385d206498a8eff83de9d99bc8413545e298f`（ModelShelf packageDigest；改权重必须同步 code 常量） |
| 模型清单 | [`models-v1` Release](https://github.com/IAmKings/Yi/releases/download/models-v1/manifest.json) · 应用内 ModelShelf 按此下载 |
| 推理引擎 | [llama.kt](https://github.com/hokanosekai/llama.kt)（LLM 运行时为 llama.cpp，git submodule 绑定） |
| 后端 | CPU（arm64-v8a，钉大核），minSdk 29 / targetSdk 36 |
| UI | Jetpack Compose · Material 3 · 深海靛蓝主题（indigo × sky blue） |
| 语言 | 38 种语言互译（中 / 英 / 繁中 / 粤 / 日 / 韩 …，清单见文末） |

---

## 功能总览

- **完全离线翻译**：模型与推理全部在本地完成，不联网（仅首次模型下载需要网络）。
- **模型由 ModelShelf 托管**：清单驱动的内容寻址下载 / 续传 / 校验 / 删除，
  换模型只改清单不用重发 APK；权重可放应用内部或用户指定的共享目录，零拷贝时
  `nativePath()` 直接给出真实路径，不额外复制 440MB。
- **应用内更新由 ReleaseKite 负责**：检查 / 下载 / 校验 / 拉起安装器。
  Release 资产固定叫 `app-release.apk`（＋可选的 `app-release.apk.sha256`），
  不随版本号改名——已装的旧版本才认得新包。
- **自带权重也能加载**：已装模型直接进翻译；没有模型时主入口是按清单下载
  （断点续传 + SHA-256 校验），也可以手动选一个 SAF 目录导入自己的 `.gguf`。
- **流式生成 UI**：源语言/目标语言实时切换 + `⇄` 交换 + 「自动检测」源（含
  `识别为：xx` 的实时提示）；译文边生成边上屏。
- **历史**：最近 50 条会话持久化到 `filesDir/history.json`（原子替换写入），
  支持回填、单条删除、清空。
- **会话语义**：原文与译文成对保存（DataStore 快照），跨进程冷启动仍恢复；
  编辑原文即作废旧译文。
- **设置面板**：模型库信息 / 模型存放位置（三档）/ 应用更新 / 生成参数
  （temperature、max tokens、上下文长度 2k/4k/8k/16k，改 ctx 自动重载模型）。
- **上下文预算守卫**: envelope + source + maxTokens > nCtx 时直接排错误
  （不静默截断源文，避免"翻译完成但内容缺失"）。
- **双语测试通道**：`am start --es source "<text>"` 直接注入输入框（绕过 IME），
  方便自动化验收。

---

## 模型存放位置（应用内部 / 共享目录）

设置里可以选三档：

| 选项 | 实际位置 | 卸载后 | 需要什么 |
|---|---|---|---|
| 应用内部（默认） | `files/ModelLibrary/packages/<contentId>/payload/` | 一起删掉 | 无 |
| 共享目录 · 默认位置 | `/storage/emulated/0/Documents/ModelLibrary/` | 保留 | 「所有文件访问权限」 |
| 共享目录 · 自选文件夹 | 用户挑的任意 SAF 目录 | 保留 | 「所有文件访问权限」+ 目录授权 |

共享目录的意义是**重装不用重下 440MB**：把权重放进公共目录，重装后依然能读到。

「默认位置」不需要用户挑目录 —— 授权之后点一下就生效，目录不存在时 App 自己
`mkdirs()`（ModelShelf 的 `openSharedAtDefaultPath()` 只认已存在的目录，被改名或
删掉会报 `DIRECTORY_UNAVAILABLE`，不会替你建）。路径本身来自 ModelShelf 0.1.2 的
`DefaultLocation`：`/storage/emulated/0/Documents/ModelLibrary`。

「自选文件夹」下再点「选择文件夹/更换文件夹」才弹 SAF 选择器，起点优先落在上次选过
的目录，没有上次记录就停在默认位置。取消则退回应用内部，不留"标签说共享、实际存私有"。

共享目录能不能零拷贝，取决于一个系统权限：

ModelShelf 的 `SafPathStore.realPath()` 在 API 30+ 会先查
`Environment.isExternalStorageManager()`。拿到「所有文件访问权限」时它能把
`treeUri` 还原成真实路径，`openModel().nativePath()` 就直接是可用路径；拿不到时
只能给 `/proc/self/fd/N`，而 FUSE 下按路径重开 fd 会被拒，llama.kt 的 mmap 就失败。

所以设置页在两种共享模式下都会显示「去授权」按钮，跳
`Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`（少数 ROM 没有按包名的
入口时退回总列表）。授权状态在每次回到前台时重查一次。

真机实测同一句译文在三个位置都是 1–4 tok/s（受机身温度和后台占用影响波动较大），
零拷贝没有带来速度损失。

五个实现细节，都是踩过才发现的：

- **必须走五参数 `ModelLibrarySdk.open()`**。`open(ctx, selection)` 这个便捷重载把
  `allowAllFilesPath` 固定成 `false`，于是 `realPath()` 永远返回 null，即使已经拿到
  「所有文件访问权限」也只能拿到 `/proc/self/fd/N`，加载直接失败。零拷贝要显式传
  `open(ctx, selection, acceptForeign, acceptIdentityChanged, allowAllFilesPath)`。
- **默认位置走另一条入口**。`openSharedAtDefaultPath(ctx, volume, confirmForeign)`
  不接受 `allowAllFilesPath` 也不接受持久授权 —— 它直接按全盘权限还原绝对路径；
  没权限时返回 `UNSUPPORTED_STORAGE` 而不是静默退回私有目录。
- **持久化授权要连写一起拿**。`LibraryOpener` 筛已持久化的授权时会检查
  `UriPermission.isWritePermission()`，只请求读权限会被判成「持久授权已失效」。
  代码里先请求读写，抛异常再退回只读。
- **持久化授权由我们自己做**。SAF 的临时授权只活到进程结束，如果等下次启动再让
  ModelShelf 去 `takePersistableUriPermission`，那时已经没有权限可拿了。因此在
  选择目录的回调里立刻持久化，ModelShelf 打开时再 take 一次是幂等的。
- **ModelShelf 不提供"默认共享目录"**。`StorageSelection.Auto` 是无状态单例，打开
  时只找已有的持久授权；默认落点得 App 自己给，就是上面 `DefaultLocation` 那个路径。
## 构建与运行

```bash
git submodule update --init --recursive
brew install cmake glslc gnu-sed          # macOS 依赖（Linux 无需 gnu-sed）
bash libs/llama.kt/scripts/build-opencl.sh  # 生成 jniLibs/libOpenCL.so stub
bash libs/llama.kt/scripts/bootstrap.sh     # vendor llama.cpp + 应用本地补丁
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**环境要求**

| 项 | 值 |
| --- | --- |
| JDK | 21+（CI 用 Temurin 21；本地实测 JDK 25.0.1 + AGP 9.5.2 + Gradle 9.9.2 可正常构建） |
| AGP / Gradle | 9.5.2 / 9.9.2 |
| Kotlin | 2.4.21（AGP 9 内置；Android 模块**不要**再 apply `org.jetbrains.kotlin.android`） |
| NDK / SDK | r27.2 / android-37.1（`compileSdk = 37` + `compileSdkMinor = 1`） |
| ABI | arm64-v8a only |

模型不入 APK：首次按清单下载，权重源按 ModelScope → huggingface.co → hf-mirror
顺序探测（前者不通自动换下一个），校验 `sha256` 后即可完全离线使用；也可以从
SAF 目录导入自己的权重。这个顺序由设置里的「下载源优先顺序」决定（国内优先 =
ModelScope 排最前，国外优先 = huggingface.co 排最前，见下方「模型清单」）。
清单本身托管在 GitHub Release，经 `gh-proxy.com` 转发
（它只转发不缓存，但比被重置的 `objects.githubusercontent.com` 稳定）。
Release 只发瘦包（约 64MB），debug APK 约 96MB，仅本地构建用。

---

## llama.kt 集成与本地补丁（关键决策）

### 1. STQ1_0 内核（ggml type id 42）
该 1.25bit GGUF 依赖上游 [PR #22836](https://github.com/ggml-org/llama.cpp/pull/22836)
（Sherry 1.3125 bpw 三值量化 + ARM NEON `vqtbl2q`/`vdotq` vec_dot 内核），截至
撰写时 llama.cpp master **未合并**。`libs/llama.kt/patches/0003-stq1_0-support.patch`
把 PR 的 C 侧改动移植到 vendored 改名体系：
- `LM_GGML_TYPE_STQ1_0 = 42`（vendored llama.cpp 无 `GGML_TYPE_Q2_0`，42 正好是
  空槽，与 AngelSlim GGUF 里的张量 type id 42 对齐）、TYPE_COUNT 43、
  `LLAMA_FTYPE_MOSTLY_STQ1_0 = 42`；
- block 布局（ggml-common.h）/ 码本（quantize + dequantize）/ CPU vec_dot
  （ ARM NEON 内核 + arch-fallback 兜底）/ llama-model-loader ftype。
- 桌面验证（Mac）：与 vendored 同源代码跑 `llama-cli`，
  *"The weather is really nice today."* → 「今天天气真的很不错。」 tg ≈ 48 t/s。

### 2. macOS bootstrap 适配
- llama.kt 的 `sed -i -e`（GNU）与 `nproc` 在 macOS 原生断裂；本地经 GNU sed
  （`brew install gnu-sed`）与 `nproc` shim（`.dsh/bin/`）解决，符号改名
  （`ggml_` → `lm_ggml_`）才真正生效。
- `tensai_jni.cpp` 是**已手工改名**的胶水印，故在 sweep 中跳过（否则重复前缀
  `lm_lm_ggml…`）。

### 3. ggml version macros
vendored CMakeLists 补 `-DLM_GGML_VERSION / LM_GGML_COMMIT`（patch 0002）——
上游由 build 系统注入，而 vendored CMake 缺失，编译期报"未声明"。

### 4. Vulkan UMA 补丁重生（patch 0001）
以 vendored 源码现状重新生成，逻辑与上游 llama.kt 相同（64-bit CEIL_DIV）。
本 app 固定 CPU 推理，Vulkan 仅用于保持编译完整性。实测（Adreno 830，`ngl=all`）
tg 仅 ~9 tok/s，比 CPU 慢 2–3 倍 —— UMA 设备上 dense 模型 CPU 优于 Vulkan，
与上游结论一致。**因此 app 默认 CPU-only**，GPU/NPU 暂不启用。

### 5. Offline 推理的正确姿势（R2 调试实录）
最初用「官方翻译指令直连 completion」在真机上产出退化文本（英文闲聊、杂语
重复、`<｜hy_begin…` 特殊字符泄漏）——同引擎参数的 llama.kt bench 复现 ⇒ 与
STQ1_0 内核无关；根因是 raw prompt **缺少 Hunyuan 的 chat 包络**，模型退化为
base-LM 行为（桌面 `llama-cli -st` 内部自带模板所以干净）。最终方案：
走 **GGUF 内置 chat template**（`LlamaEngine.formatChat(messages,
enableThinking=false)`）生成包络 prompt 再 `completion()` 流式输出。详见
`.trellis/spec/backend/llm-inference-contract.md`。

---

## 目录结构

```
app/
├─ engine/   # TranslationEngine（load/translate/cancel/unload）
│            #   + TranslationPrompts（纯函数，host JVM 可测；指令格式见 spec）+
│            #   Languages（38 语种清单 + detectSource 脚本启发式）
├─ download/  # ModelShelfInstaller（ModelShelf：清单 → 内容寻址 → 真实路径）
│            #   + ModelRepository（DataStore 登记）/ LocalModelSource（SAF 目录源）
│            #   + StorageSelectionPolicy（三档存储 → StoreTarget，纯函数可测）
├─ history/   # HistoryStore（单文件 JSON，原子替换）
├─ settings/ # SettingsRepository（DataStore：语对/temperature/maxTokens/ctx/下载源优先顺序）
└── ui/      # MainScreen / MainViewModel / interpreter UI（Compose M3）
libs/llama.kt/  # git submodule；patches/0001-0005 自定义补丁（含 v2 类型号归一）
scripts/        # render_launcher_glyph.swift / center_glyph.py（icon 工具链）
.trellis/spec/  # 项目规约（代码层契约）
.dsh/models/    # 桌面验证用已下载模型（sha256 校验通过）
```

### 推理参数（Hy-MT2 官方 1.8B 推荐）
`temperature=0.7 · top_k=20 · top_p=0.6 · min_p=0.05`；nPredict 默认 1024
（设置可调 64–4096）。上下文预算守卫：`nCtx − nPredict − 32` 为源文本最大
token 数，超限直接返回"输入过长"提示（不静默截断源文，避免"半翻译"）。

### 性能（PJZ110 / Snapdragon 8s / Adreno 830 真机）
下表是**应用内实测**，端到端口径：UI 上那个 `tok/s` 把预填也算进分母，
短句会被预填和小分母拖到几乎为 0，不代表解码速度。

| 场景 | 实测 | 说明 |
| --- | --- | --- |
| 短句（`Hi` 之类） | 4 秒内出结果，速度显示 0–1 tok/s | 输出只有几个 token，数字没有参考意义 |
| 48 词英文段落（≈330 prompt token） | **17.5 秒，速度显示 3 tok/s** | 典型可用场景 |
| Vulkan GPU（Adreno 830, `ngl=all`） | 明显更慢 | STQ 权重类型不被 Vulkan kernel 支持，权重仍留 CPU，只把 KV/激活放 GPU |
| NPU（Hexagon / MTK APU） | — | llama.cpp 无 NPU 后端，需要 QNN/NeuroPilot 另一条运行时 |

早期记录过 `tg ≈ 23–27 tok/s / pp ≈ 31`，那是长输出、机身未发烫时测的**纯解码**
数字，和应用内端到端不是一回事。机身温度影响极大：同一段文本在发烫时能掉到
1–2 tok/s（实测大核会被压到 1.2 GHz，只有峰值 3.35 GHz 的三分之一）。

---

## 集成调试

- `am start -n com.yi.translator/com.yi.app.MainActivity --es source "<text>"`
  直接预填输入框（绕过 IME）。手动输入时（`adb shell input text`）中文 IME 会
  把 `%` / `.` 重构成全角（`％` / `。`）——不要用这个通道做自动化测试入口。
- **`--es source` 只对"不在后台进程里"的 Activity 生效。** 应用还挂在后台时
  `am start` 不会走 `onNewIntent`（启动 Intent 没带 `SINGLE_TOP`），输入框保持原样，
  看起来像"注入失败"。自动化脚本要先 force-stop 再启动：

  ```bash
  adb shell am force-stop com.yi.translator
  adb shell "am start -n com.yi.translator/com.yi.app.MainActivity \
      --es source 'The weather is really nice today.'"
  ```

  整条 `am start` 要用引号交给设备 shell，否则空格会把参数切碎、只注入第一个单词。
- `am start ... --es source` + `adb logcat -s YiEngine` 可直接看到
  formatChat 渲染后的 prompt 与完成状态（`done`、`truncated`、`tokensPerSec`）。
- **下载过程中文件在 `staging/`，不在 `packages/`。** 库先把权重写到
  `staging/<contentId>/payload/`，校验通过后才提升到 `packages/<contentId>/payload/`
  （`LibraryLayout.STAGING_DIR` / `PACKAGES_DIR` / `PAYLOAD_DIR`）。下载期间盯
  `packages/` 只会看到很小的目录，很容易误判成"根本没开始下"。要看进度就盯 staging：

  ```bash
  adb shell 'ls -l /sdcard/Documents/ModelLibrary/staging/*/payload/ 2>/dev/null'
  # 应用内部模式：
  adb shell 'run-as com.yi.translator sh -c "ls -l files/ModelLibrary/staging/*/payload/"'
  ```

  应用内部模式那条必须写成 `run-as ... sh -c "..."`：`adb shell` 是 `shell` 用户在跑，
  它读不到 `/data/data/com.yi.translator`，`*` 不会被展开，直接写
  `run-as com.yi.translator ls -l .../*/payload/` 会报 `No such file or directory`。

  日志 `query=Missing` → `ensure ready, bytes=461860800 network=461860800` 是
  「下载 → 校验 → 提升」的全过程，两端字节数相等即提升成功；此后 staging 会被清空。

- 测共享目录前先给全盘权限，否则 ModelShelf 只能拿到 `/proc/self/fd/N`，
  加载报 `failed to open GGUF file`：

  ```bash
  adb shell appops set com.yi.translator MANAGE_EXTERNAL_STORAGE allow
  ```

  等价于在设置页点「去授权」。`dumpsys package` 里该权限仍显示 `granted=false`，
  属正常——特殊权限走 appops，`Environment.isExternalStorageManager()` 读的也是 appops。

---

## 支持语言（38 种）

中文 / English / Français / Português / Español / 日本語 / Türkçe / Русский /
العربية / 한국어 / ไทย / Italiano / Deutsch / Tiếng Việt / Bahasa Melayu /
Bahasa Indonesia / Filipino / हिन्दी / 繁體中文 / Polski / Čeština / Nederlands /
ខ្មែរ / မြန်မာ / فارسی / ગુજરાતી / اردو / తెలుగు / मराठी / עברית / বাংলা /
தமிழ் / Українська / 藏 / 哈 / 蒙 / 维 / 粤

即 `app/src/main/java/com/yi/app/engine/Languages.kt` 里 `Languages.ALL` 的 38 条，
顺序与之一致；「自动检测源语言」用脚本启发式判别（`detectSource`），不额外跑模型。

---

## License

- app 代码：Apache-2.0（llama.cpp/llama.rn 与其依赖各自许可，见 llama.kt
  THIRD_PARTY_LICENSES.md）。
- 模型权重：Apache-2.0（tencent/Hy-MT2 主仓库）。
- STQ1_0 patch 源自 PR #22836（MIT-compatible llama.cpp 专用内核）——上游
  PR 截至 2026-06 未合并；日后 llama.kt/llama.cpp 升级需重新手动移植
  （patch 0003 为 deliberate vendored patch，bootstrap 断言其可应用）。
- 桌面 icon 使用 macOS 系统字体 Songti（苹果用户字体，仅 ARM Mac 生成工具链，
  期间不需要在设备上分发字体）。

---

## v2 权重为什么还没启用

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
**不能**把 `STQ1_0` 再注册一个 40——那会覆盖掉 NVFP4，而且真实的 NVFP4 模型与
STQ-v2 模型声明出的文件头一模一样，只看类型号根本无法区分。

[`patches/0004-stq1_0-v2-type40-alias.patch`](libs/llama.kt/patches/0004-stq1_0-v2-type40-alias.patch)
改成**读取时归一**：在 `llama-model-loader.cpp` 的 `create_tensor()` 里，当
`type == LM_GGML_TYPE_NVFP4` 且两个文件级特征同时成立时才改写类型号：

```
general.file_type    == 39
general.architecture == "hunyuan-dense"
```

真正的 NVFP4 模型不会是 `hunyuan-dense`，所以这两个条件同时成立时不存在歧义。
归一发生在 `lm_ggml_type_size(type)` 之前，因此 `nb[]`、`row_size`、kernel 全部按
`STQ1_0` 走；`ggml.h` 枚举、`type_traits` 表、NEON kernel、quantize 入口一个都没动。

### 归一位置：必须在 `nb[]` 计算之前

第一版把归一放在 `llama-model-loader.cpp` 的 `create_tensor()` 里
（[`patches/0004-…-alias.patch`](libs/llama.kt/patches/0004-stq1_0-v2-type40-alias.patch)），
**不足以解决问题**：`lm_ggml_nbytes()` 算的是 `type_size + Σ(ne[i]-1)*nb[i]` 的组合，
而 `nb[]` 早在 `gguf.cpp` 解析张量条目时就按当时的 `type_size` 定型了。只改 `type`
不重算 `nb`，得到的是「类型 42、步长 NVFP4」的混合体，偏移校验照样失败：

```
tensor 'blk.0.attn_k_norm.weight' has offset 203154464, expected 203572256
```

（`ggml.cpp` 里 `info.t.nb[0] = type_size;` 那一行就是定型点。）

真正的修复是
[`patches/0005-stq1_0-v2-type40-alias-gguf.patch`](libs/llama.kt/patches/0005-stq1_0-v2-type40-alias-gguf.patch)：
在 `gguf.cpp` 里读完类型号、取 `type_size`/`blck_size` **之前**就归一，让 `nb[]`
一开始就按 42 算。改完后 v2 能正常加载：

```
TensaiJNI: loadModel OK, ptr=0xb400007d85110800
nativeActiveBackend: CPU: CPU
```

### 实测结论：能加载，但输出是错的

同一台机器、同一个包、同一句输入，只换权重文件：

| 权重 | 输出 |
| --- | --- |
| v1（类型号 42） | `今天的天气真的很不错。` |
| v2（类型号 40，经归一） | `你的任务是你的任务是你的任务是 gere cons雷诺… cons cons cons…` |

**块几何相同不等于码本语义相同。** 两个文件都是 21 字节 / 128 元素 = 1.3125 bpw，
354 个张量的偏移按「40→42、42 字节/256 元素」算全部自洽——光看文件无法区分。
但归一之后 v2 的输出是退化重复，说明 AngelSlim 那套 40 型张量的码本或步长与
本树的 `STQ1_0` 并不是同一套编码。

所以启用 v2 不是「改个类型号」能解决的，需要实现它真正的反量化内核。在此之前
`models-v1` 继续托管 v1 清单，客户端拿到的仍是已验证的权重。

### 还要做的

1. 向权重发布方确认 40 型张量的块布局（码本、元素到比特的映射），确认是同一套
   编码后用真实输出复验；若确实不同，再实现对应反量化。
2. 桌面评测（质量 + 速度）通过后再改 `YiModel.ENTRY` / `PACKAGE_DIGEST`，重新生成
   清单发布到 `models-v1`。
