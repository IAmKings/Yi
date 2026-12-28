# Changelog

All notable changes to this project will be documented in this file.
Format loosely based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
versioning follows [SemVer](https://semver.org/).

## [Unreleased]

### Added

- 模型通道注册表 `models/registry.json` 与校验脚本 `scripts/check-model-channels.py`：
  把清单地址（如已冻结的 `models-v1`）、模型代际、受支持 App tag（`v0.3.4`）及其
  contentId 绑定为唯一事实来源；脚本核对 App 常量、仓库清单与 GitHub Release 两份
  线上清单（含 hf-first 派生），失败退出 1。CI 新增 `Check model channels` 步骤
  （checkout `fetch-depth: 0`），PR/push 均执行。流程说明见
  [docs/model-channels.md](docs/model-channels.md)。

## [0.3.4] - 2026-12-26

### Added

- `scripts/check-docs.py` + `.github/workflows/docs.yml`：校验文档里的链接与图片。
  本地部分（相对路径是否存在、`#锚点` 是否对得上标题、图片是否真的存在）随每次
  文档改动必过；外链因为限流和地区封锁不适合当必过项，改成每周一单独跑一次并告警。

### Changed

- 内置模型切换到 **Hy-MT3-1.8B-1.25bit**（AngelSlim 官方 QAT 版，`Hy-MT3-1.8B-1.25bit.gguf`，
  461,860,960 B，sha256 `ee496477…26cf`）。清单迁到 `models/hy-mt3-1.8b-1.25bit/1/manifest.json`
  （`modelId=hy-mt3-1.8b-1.25bit`，contentId `2577295f…e154`）：真机实测该 GGUF 用 rebase 后的
  STQ1_0 编号（张量 type 44、`general.file_type=43`），`llama.kt` 新增 patch 0006 按
  `file_type==43 && arch=="hunyuan-dense"` 归一为 STQ1_0；App 的 `YiModel` 常量、`ModelSpec`、
  UI 型号文案、下载源探针以及两个工作流里的清单路径同步更新。旧版 App 的 `PACKAGE_DIGEST`
  仍是 MT2，发布新清单后需搭配新版 App 才能拉取 MT3；上下文上限、采样参数、语言表、提示词
  措辞（报告 §8.2–8.5）本次未改。
- README 重写为面向使用者的短文（373 行 / 13,979 字 → 155 行 / 3,774 字）：
  先说清楚「这是什么、为什么值得装、怎么用、跑多快、有什么限制」，把补丁细节、
  bootstrap 断点、V8 内存做法、v2 取证过程拆到 `docs/` 四个专题文档
  （`model-storage.md` / `llama-kt.md` / `tuning-and-debug.md` / `v2-weight.md`）。
  顺带删掉已失效的引用（`spec/llm-inference-contract.md`、`.trellis/spec/` 等）。

## [0.3.3] - 2026-12-08

### Fixed

- 设置里的「下载镜像 host」是个**没有任何作用**的开关：`MainViewModel` 只把值写进 DataStore，
  `download/` 里零引用，下载真实顺序由清单 `urls` 决定。现在它改成「下载源优先顺序」，
  通过切换清单（`manifest.json` / 派生的 `manifest-hf-first.json`）真正生效：国内优先把
  ModelScope 排最前，国外优先把 huggingface.co 排最前；首选不可用时仍自动换下一个。
  contentId 只由 `{path,size,sha256}` 计算、不含 urls，所以两份清单共用同一个 `PACKAGE_DIGEST`。
- 设置页「模型来自 assets 目录/用户目录」是错的（`app/src/main/assets/` 不存在），
  改成「按清单下载到所选位置，整包 SHA-256 校验通过后完全离线」。

## [0.3.2] - 2026-12-08

### Added

- 「模型存放位置」从两档扩成三档：**应用内部** / **共享目录 · 默认位置**（`Documents/ModelLibrary`）/
  **共享目录 · 自选文件夹**。默认位置不需要用户挑目录，授权之后点一下即用。
- 换文件夹时 SAF 选择器从上次选过的目录打开；没有上次记录则停在默认位置。
- ModelShelf 升级到 0.1.2，用上 `DefaultLocation` 与 `openSharedAtDefaultPath()`。

### Changed

- 「共享目录」在没选目录时不再静默把模型下到应用私有目录，而是落到默认位置或提示选择。

### Fixed

- 选过共享目录但没选具体文件夹时，440MB 仍被下载到应用内部、卸载即丢的问题。

## [0.3.1] - 2026-12-08
### Changed
- **选「共享目录」就直接弹目录选择器**，不再先切过去再退回私有目录。之前只把开关拨到
  共享、还没选目录时，实际仍下载到应用内部，UI 却写着「共享目录」——等于说了谎。
  现在没有可用授权就不允许切过去，点了立刻弹选择器，选完才落地。
- 选择器默认停在公共「文档」目录（`primary:Documents`）。ModelShelf 本身没有"默认共享
  目录"的概念（`StorageSelection.Auto` 是无状态单例，打开时只找已有持久授权），所以
  默认位置由 App 给，用户不用从根目录开始翻。
- **取消选择会退回「应用内部」**，不会留下"标签说共享、实际存私有"的中间态；已经有可用
  目录时（比如点「更换文件夹」后又取消）则保持原选择不变。
- 共享目录的持久授权失效时（卸载重装、系统设置里撤销、从备份恢复）自动退回应用内部，
  而不是继续显示共享却落到私有目录。

## [0.3.0] - 2026-12-07
### Added
- **模型可以存到用户自选的共享目录**，重装不用重下 440MB。设置里新增「模型存放位置」
  单选，选共享目录后可用系统目录选择器挑文件夹。
- **「去授权」按钮**：共享目录想零拷贝必须有「所有文件访问权限」
  （`MANAGE_EXTERNAL_STORAGE`）。ModelShelf 的 `SafPathStore.realPath()` 在 API 30+
  靠 `Environment.isExternalStorageManager()` 决定能否把 `treeUri` 还原成真实路径，
  没有权限只能给 `/proc/self/fd/N`，FUSE 下 llama.kt 的 mmap 会失败。按钮直接跳
  `ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`，不用用户自己去翻系统设置；
  授权状态在回到前台时刷新。放不了按包名入口的 ROM 会退回总列表。
- 加载失败时若判定是「共享目录但没授权」，错误信息会直接给出授权指引，而不是抛原始异常。

### Changed
- **ModelShelf 升级到 0.1.0 正式版**（原 0.1.0-beta.20）。SAF 共享目录 +
  多 App 读同一份实体、`pathFor()` 按子集复制、`cache()` 体积策略都在正式契约里。
  `SharedTree` 的持久化授权由库内部 `LibraryOpener` 调用
  `takePersistableUriPermission` 完成。
- 目录选择器原来只服务「侧载导入」，现在按用途分流（`pickerTarget`）。

### Fixed
- 切换存储位置后旧库实例仍指向老目录：`ModelShelfInstaller.applySelection()` 在位置
  变化时丢弃并重建库实例，冷启动改为等存储位置定了再探模型库（此前会先按默认私有
  目录白开一次）。
- **共享目录实际拿不到真实路径**：`ModelLibrarySdk.open(ctx, selection)` 这个便捷
  重载把 `allowAllFilesPath` 固定成 `false`，`SafPathStore.realPath()` 因此恒返回
  null，`nativePath()` 退化成 `/proc/self/fd/N`，llama.kt 报
  `lm_gguf_init_from_file: failed to open GGUF file '/proc/self/fd/N'`。改为按需走
  五参数重载显式打开该开关，并把手写的「先问用户再带标志重开」从
  `openWithConfirmation` 换成两步 `open()`（后者没有暴露这个开关）。
- **持久化授权只拿读不生效**：`LibraryOpener` 筛已持久化授权时会调
  `UriPermission.isWritePermission()`，只请求 `FLAG_GRANT_READ_URI_PERMISSION`
  会被判成「共享目录的持久授权已失效」。改为读写一起请求，失败再退回只读。
- 重选同一个目录时不重建库实例：授权位刚从只读升成读写、`StorageSelection` 却相等，
  旧实例会一直沿用旧授权；`applySelection(force = true)` 强制重建。

## [0.2.3] - 2026-12-07
### Changed
- **构建链改用浅克隆，仓库体积从 940M 降到 263M**。llama.cpp 的完整 git 历史
  占了 516MB，而构建只用 pin 住的那个 commit。三个 third_party 子模块加上
  `shallow = true`，两个 workflow 改成显式
  `git submodule update --init --recursive --depth 1`。
  `.git` 从 528M 降到 64M，CI 里 `actions/checkout` 从一分钟级降到 1 秒、
  子模块拉取 9 秒。
  副作用：浅克隆下 `git rev-list --count HEAD` 只能数到 1，而 `bootstrap.sh`
  用它生成 build-info.cpp 的版本号，因此加了 `LM_BUILD_NUMBER` 覆盖入口，
  CI 传入 pin 那个 commit 的真实计数（`c926ad0` = 9769）。**换 llama.cpp pin
  时必须同步改 workflow 里的这个值。**
- 不再入库 136 个 `ggml-vulkan/shaders/*.comp.cpp`（201MB 生成物）。它们由
  bootstrap 从 `.comp` 重建，首次构建会多花约两分钟。

本版无用户可见的功能变化，仅用于验证新构建链能完整走通发布流程。

## [0.2.2] - 2026-12-07
### Added
- **接入 ModelShelf 的目录确认流程**（`0.1.0-beta.20` 的
  `openWithConfirmation`）。模型库目录里出现陌生内容、或库身份与记录不一致时，
  不再直接抛「模型库不可用」，而是弹窗说明后果，由用户决定是否继续。
  拒绝时不覆盖库身份文件，下载入口报「模型库未就绪：需要先确认目录」。
- 单元测试从 6 例补到 23 例。新增 `ClassifyLibraryOpenTest`（4 例）、
  `LibraryConfirmationGateTest`（6 例）、`ModelPathResolverTest`（11 例）。
  为此做了三处等价重构：`adopt()` 的分类部分抽成不依赖 Context 的
  `classifyLibraryOpen()`，「挂起等答复」抽成 `LibraryConfirmationGate`，
  `resolveModelPath()` 的五个兜底分支抽成 `ModelPathResolver`。
  这些分支以前只能靠真机逐条试，正是「模型明明装了却说没有模型」的发生地。
### Changed
- ModelShelf 升级到 `0.1.0-beta.20`（aar `7abfa057…051f`、jar `6f097add…e840`）。
  `ModelShelfInstaller.library()` 改为返回可空的库实例，四种 `LibraryOpen`
  统一收口，不再在需要用户确认时 `error(...)` 崩到调用方。
- ReleaseKite 升级到 `v0.3.0`。新增 `UpdatePhase.InstallNotCompleted`：安装器
  拉起后若版本号没变（用户取消、或被 Play Protect 拦下），会再提示一次并引导
  在系统弹窗里选「继续安装」而不是「扫描应用」。`ReleaseKiteHost()` 自带该弹窗，
  接入侧无需改动。
- 测试放开 `testOptions.unitTests.isReturnDefaultValues = true`：`android.util.Log`
  在纯 JVM 无实现，不放开会让走日志的分类路径直接抛 `not mocked`。

## [0.2.1] - 2026-12-05
### Fixed
- **清单改走 gh-proxy，修复国内无法下载模型**。报错显示为下载超时，实际挂在
  ModelShelf 的 `fetchManifest`：`github.com` 本体可达，但 release 资产会 302 到
  `objects.githubusercontent.com`，该域在国内被重置，拉 808 字节的 manifest.json
  也会 `Connection reset`。界面上的「440.5 MB」来自常量而非清单回传，所以看起来
  像"已经开始下载"。
  设备侧逐源探测（只读 1 字节）：ModelScope 206/2.1s、hf-mirror 206/6.6s、
  huggingface.co 超时 12.3s、gh-proxy 206/11.8s。
- **冷启动丢失已安装模型**。`init` 里的监听只认 DataStore 的 legacy `installed`
  列表，而 ModelShelf 安装的权重登记在它自己的库里，导致下载成功后重启仍显示
  「模型未安装」。改为冷启动先探 `installedPath()`（IO 线程）再探目录侧载。
### Changed
- ReleaseKite 资产统一为 `app-release.apk`，不再随版本号改名；同一 Release 里
  必须恰好命中一个。
- 新增 `BuildConfig.DEBUG` 下的诊断：`logDiagnostics()`（query/policy/progresses/
  probes/diagnose）与 `probeSources()`（逐源 1 字节握手，区分 TLS 挂与 body 挂）。
- 模型清单主源改为 ModelScope（`resolve/master` 302 到 `cdn-lfs-cn-1`，LFS 路径里
  内嵌 SHA-256，内容寻址），回落 huggingface.co → hf-mirror.com。URL 不参与
  `packageDigest`，内容指纹仍为 `a53bbbef…298f`。

## [0.2.0] - 2026-12-04
### Changed
- **模型来源改为 AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF**（原先指向 tencent 镜像仓）。
  权重仍是 v1（`Hy-MT2-1.8B-1.25Bit.gguf`，SHA-256 `cc497fe8…7a93`），内容指纹
  `a53bbbef38cb0ecc02d6611a09a385d206498a8eff83de9d99bc8413545e298f`。
  v2 权重本轮未启用——见下方 Blocks。
- **模型管理交给 ModelShelf**：下载 / 续传 / 校验 / 删除 / 内容寻址全部由
  `ModelLibrary` 负责，清单走独立 Release `models-v1` 的 `manifest.json`，
  换模型不再需要发 APK。
  存储用 `StorageSelection.AppPrivate`——`PrivatePathStore.realPath()` 直接给出
  真实绝对路径，`openModel().nativePath()` 可以原样喂给 llama.kt，既不用多拷
  一份 440MB，也避开了 SAF/FUSE 下 `/proc/self/fd` 无法重开的平台限制
  （那一路只会抛 `IO_ERROR`）。
- **应用内更新接入 ReleaseKite v0.2.0**：APK 资产名改为
  `yi-<versionName>-<sha7>-release-signed.apk` 并附 `.sha256`，tag 必须等于
  `v<versionName>`（workflow 会校验，不一致直接失败）。
- 构建工具链升级到 AGP 9 内置 Kotlin：AGP 8.13.0 → 9.5.2、Gradle 9.2.1 →
  9.9.2、Kotlin 2.2.20 → 2.4.21、compileSdk 36 → 37.1。Android 模块不再
  apply `org.jetbrains.kotlin.android`（AGP 9 下该插件会直接报错）。
- llama.kt 子模块重 pin 到 `cdc2ec0`（fork 内删除 `kotlin-android` 插件）。
- 历史持久化从 Room 改为单文件 JSON（`HistoryStore`），容量上限仍是 50 条。
- Release 资产不再附 debug APK，只发签名包，避免 196MB 的未 strip 产物占位。

### Removed
- Room + KSP：KSP 2.3.15 在 Gradle 9.9.2 + AGP 9 组合下插件解析失败，而历史
  只有 list/insert/delete/clear 且上限 50 条，不值得为它保留整套注解处理器。
- WorkManager：下载进度改由 `ensure()` 回调直接推送。

### Added
- 存量迁移：ModelShelf 装好权重后自动删除 0.1.x 下载目录里的旧文件并清掉
  DataStore 登记，避免同机两份 440MB；用户自己通过目录导入的权重不动。
- `.github/workflows/models.yml`：清单变更即校验并发布到 `models-v1`，
  发布前会用与 Kotlin `PackageContentId` 相同的规范化算法重算 contentId，
  与客户端 `PACKAGE_DIGEST` 不一致就直接失败。

### Blocks
- **Hy-MT2-1.8B-1.25bit-v2 仍未启用**：v2 与 v1 容器几何完全一致（224 个量化张量
  都是 21 字节 / 128 元素 = 1.3125 bpw），但把 ggml 张量类型号从 42 改成了 40。
  本树 40 是 `LM_GGML_TYPE_NVFP4`（真实实现，`ggml.c` 有 traits），不能直接
  重注册，否则覆盖 NVFP4 且无法与真 NVFP4 模型区分。
  已在 `patches/0004-stq1_0-v2-type40-alias.patch` 里改为读取时归一（判别
  `file_type==39` 且 `arch=="hunyuan-dense"`），编译已通过；**剩下只差实测语义**
  ——码本 / stride 是否与 v1 一致必须用真实推理验证后再切清单。

### Fixed
- 单元测试从 `kotlin("test")` 切到 JUnit4——AGP 9 内置 Kotlin 不再自动接线，
  此前 `Unresolved reference 'Test'` 导致 `testDebugUnitTest` 编译失败。

## [0.1.0] - 2026-09-21
### Added
- 首个可用版本：Hy-MT2-1.8B @ 1.25-bit (STQ1_0, 440MB) 纯离线翻译。
- llama.kt vendored 集成 + STQ1_0 内核移植（本地 patch 0001–0003）。
- 模型目录优先加载 + SHA-256 校验 + Wi-Fi 下载 fallback。
- 历史与设置面板、上下文预算守卫、深海靛蓝主题。
