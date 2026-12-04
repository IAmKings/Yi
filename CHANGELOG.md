# Changelog

All notable changes to this project will be documented in this file.
Format loosely based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
versioning follows [SemVer](https://semver.org/).

## [Unreleased]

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
