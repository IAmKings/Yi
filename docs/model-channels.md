# 模型通道与版本对应

模型清单（`manifest.json` / `manifest-hf-first.json`）托管在 GitHub Release。
从 v0.3.4 起，一个清单 Release（`models-vN`）对应一代模型，并与引用它的受支持
APK 版本绑定；**已发布的通道不原地换内容**。本文说明背景、注册表字段、CI 校验和
下一次换模型的操作顺序。

## 为什么需要通道注册表

v0.3.3（MT2，`PACKAGE_DIGEST` `a53bbbef…298f`）与 v0.3.4（MT3，`2577295f…e154`）
曾共用 `models-v1` 的两份清单地址。2026-12-26 v0.3.4 上线时线上资产被替换为 MT3，
旧版行为如下：

- **本地没有 MT2**：拉取清单后，ModelShelf 对比 `expectedDigest` 与清单 `contentId`，
  不匹配直接以 `HASH_MISMATCH` 拒绝；切换下载源只换 `manifest.json` /
  `manifest-hf-first.json`，两者 contentId 相同，所以无法解决。
- **本地已有 MT2**：`queryReady(ref)` 命中本地包，不访问清单即可离线加载；旧版不会被
  升级到 MT3。
- **升级到 v0.3.4 但只有本地 MT2 且离线**：新版只认新的 `ID + digest`，不会把旧 MT2
  当作回退，需要联网下载 MT3 后才可翻译（旧 MT2 包也不会自动清理）。

因此 `v0.3.3` 不再属于“受支持下载”的版本，只能升级 APK。当前基线的冻结关系是：

| 清单通道 | 状态 | 模型 | contentId | 受支持 APK |
| --- | --- | --- | --- | --- |
| `models-v1` | frozen | `hy-mt3-1.8b-1.25bit`（Hy-MT3-1.8B-1.25bit.gguf） | `2577295f493454fa6811abe83e4b71833bb8f453d389488d9c3226a9d490e154` | `v0.3.4` |

**下一次换模型必须新开通道**（例如 `models-v3`），不能覆盖 `models-v1` 的资产，也不能
放宽 contentId 校验。`models-v2` 保留不复用。

## 通道规则

- 一个 `models-vN` 只对应一个模型代际（`modelId` + `contentId`），资产发布后不可变。
- 同一模型代际的补丁版本 App 可以继续引用同一通道；换模型必须新通道 + 新 App 版本。
- 所有受支持的 App tag 的清单地址、`PACKAGE_DIGEST`、`ENTRY`、`SIZE_BYTES`、`ID`、
  `COMPAT_VERSION` 必须与所属通道一致；不允许同一模型挂到两个通道。
- `models/registry.json` 是唯一事实来源，CI 用它核对 App tag、仓库清单与线上资产。
- 已退役通道只从受支持列表移除，地址和资产保留但不复用于别的模型。

## 注册表：`models/registry.json`

```json
{
  "schemaVersion": 1,
  "channels": [
    {
      "release": "models-v1",
      "status": "frozen",
      "manifest": "models/hy-mt3-1.8b-1.25bit/1/manifest.json",
      "modelId": "hy-mt3-1.8b-1.25bit",
      "compatVersion": 1,
      "entry": "Hy-MT3-1.8B-1.25bit.gguf",
      "size": 461860960,
      "contentId": "2577295f493454fa6811abe83e4b71833bb8f453d389488d9c3226a9d490e154",
      "supportedAppTags": ["v0.3.4"]
    }
  ]
}
```

字段说明：

| 字段 | 含义 |
| --- | --- |
| `release` | GitHub Release tag / 清单通道名，形如 `models-vN` |
| `status` | `planned`（未上线，只校验仓库清单）/ `active` / `frozen`（已上线且被受支持 App 引用）/ `retired`（退役） |
| `manifest` | 仓库内该通道的默认清单路径（相对仓库根，位于 `models/` 下） |
| `modelId` / `compatVersion` | 与清单及 App `YiModel.ID` / `COMPAT_VERSION` 一致 |
| `entry` / `size` | 清单入口文件名与整个包的总字节数（等于清单 `totalBytes`） |
| `contentId` | 对清单 `{path,size,sha256}` 规范化计算的指纹，等于 App `YiModel.PACKAGE_DIGEST` 与线上清单重算值 |
| `supportedAppTags` | 仍受支持、且必须通过校验的 App git tag 列表；`v0.3.3` 等不支持下载的旧版不列入 |

状态约束：`active` / `frozen` 必须至少列一个 `supportedAppTags`；`planned` / `retired`
不允许列 tag（受支持版本必须已发布且可解析）。

## 校验脚本：`scripts/check-model-channels.py`

```bash
python3 scripts/check-model-channels.py                 # 完整校验（含线上 Release）
python3 scripts/check-model-channels.py --skip-hosted   # 离线/本地单测
python3 scripts/check-model-channels.py --repo IAmKings/Yi
```

脚本检查的内容：

1. **注册表自身**：`schemaVersion`、必填字段与类型、`models-vN` 命名、重复的
   release / modelId / contentId / tag、状态与 `supportedAppTags` 约束。
2. **仓库清单**：`schemaVersion`、文件项（路径/大小/sha256/https URL）、`totalBytes`、
   `entry`，以及 `contentId` 是否与注册表一致；同时派生 hf-first 清单。
3. **受支持 App tag**：用 `git show <tag>:app/src/main/java/com/yi/app/download/ModelShelfInstaller.kt`
   读取该 tag 的 `ID`、`COMPAT_VERSION`、`PACKAGE_DIGEST`、`ENTRY`、`SIZE_BYTES`、
   `MANIFEST_URL`、`MANIFEST_URL_HF_FIRST`，逐项对照注册表；并确认两个 URL 指向同一个
   `models-vN` 通道下的 `manifest.json` / `manifest-hf-first.json`。
4. **线上 Release**：从 `https://github.com/<repo>/releases/download/<release>/` 拉取
   两份资产，核对默认清单是否等于仓库清单、hf-first 是否是其正确派生、两者 contentId
   是否都等于注册表。`planned` / `retired` 通道跳过线上核对。
5. 任何一项失败都会列出原因并以退出码 1 结束；全部通过返回 0。

CI 接入在 [.github/workflows/ci.yml](../.github/workflows/ci.yml)：checkout 使用
`fetch-depth: 0` 拉全 history 和 tags，随后执行 `Check model channels` 步骤
（`python3 scripts/check-model-channels.py`）。PR/push 都会跑；若浅克隆缺少 tag 会
明确报错。2026-12-28 的 CI run `52248402214` 中该步骤已通过。

## 下一次换模型的顺序

1. **冻结旧通道**：`models-v1`（以及其它仍在 `supportedAppTags` 中的通道）不再改动。
2. **准备新模型清单**：在 `models/<new-modelId>/<compatVersion>/manifest.json` 写入
   新清单，计算 `contentId`；不要改旧清单。
3. **登记新通道**：在 `registry.json` 增加 `models-v3`（沿用此命名），状态先记
   `planned`、`supportedAppTags: []`，填好 `manifest`/`modelId`/`entry`/`size`/`contentId`。
4. **更新 App（另一次变更）**：`YiModel.ID`、`PACKAGE_DIGEST`、`ENTRY`、`SIZE_BYTES`
   切到新模型，`MANIFEST_URL*` 指向 `models-v3`；仓库清单与 PR 上的 CI 需先通过。
5. **发布新通道与新 APK**：推送后由发布流程创建 `models-v3` Release 并上传两份清单；
   打新版本 tag 发布 APK 后，把该 tag 加入对应通道的 `supportedAppTags`，状态改为
   `active`（或按约定 `frozen`）。
6. **此后 CI 同时核对**：旧通道与 `v0.3.4` 继续通过，新通道与新 App tag 也通过；
   旧版不受影响。退役某通道时只从 `supportedAppTags` 移除，不删除/不复用地址。

## 当前边界

- 已接入：`registry.json`、`check-model-channels.py`、`ci.yml` 的 `Check model channels`
  步骤。
- 尚未改造：`.github/workflows/models.yml` 仍写死 `SRC` 与 `models-v1`，上传前没有
  基于注册表的“已有通道 contentId 不可变”停机护栏；`release.yml` 也还没有发版前
  通道预检。下一次换模型前应先补上这两道发布门禁，或至少人工严格按上述顺序执行。
- 本方案不改手机端校验逻辑：ModelShelf 对 `contentId` 的严格比对保持不变。
