# 譯

**一台装进口袋的离线翻译机。**

不用联网，不用注册，翻译的每一个字都只经过这台手机。

**440 MB** 模型 · **64 MB** 安装包 · **38** 种语言 · Android 10 及以上

[下载最新版](https://github.com/IAmKings/Yi/releases/latest) · [1 分钟上手](#上手) · [技术文档](#想深入看)

---

## 为什么做这个

云端翻译有三个躲不掉的问题：要联网、要账号、要把你翻的内容发给别人。

本地翻译听起来是答案，但模型动辄几个 GB，手机装不下。1.8B 参数的模型用常规 4-bit
量化也有 1GB 上下，还没算内存。

1.25-bit 的极限量化改变了这个算式：**每个权重平均只占 1.25 个比特**，18 亿参数的
翻译模型被压到 440MB——一个 App 的体积。于是「模型躺在手机里、翻译不出设备」从想法
变成了能装进口袋的东西。

代价是有的：极低比特会牺牲一点精度，长文会慢一些，这两点在下面的[已知限制](#已知限制)里都写清楚了。

## 上手

1. 安装 APK（Android 10 / arm64 手机）
2. 第一次打开会提示下载模型，点一下，等它下完（440MB，实测 20 秒~1 分钟）
3. 选语言，或者把源语言留在 **自动**
4. 输入原文，译文边生成边显示

下好这一次之后，**再也不会用到网络**。飞行模式、地铁隧道、没信号的野外，都能翻译。

## 界面上有什么

- **语言对**：源语言和目标语言各一个下拉，同一句里可以直接按 `⇄` 对调
- **自动识别**：源语言选「自动」时，界面会提示它认出了什么（脚本特征判断，不额外跑模型）
- **流式译文**：不是转圈等结果，是一个词一个词冒出来
- **历史**：最近 50 次翻译自动保存，可以点回去看、单条删除、一键清空
- **会话语义**：关掉 App 再打开，上次的原文和译文还在原位；一改原文，旧译文立刻作废
- **设置**：模型库、模型存放位置、应用更新、下载源优先顺序、采样温度、输出上限、上下文长度

## 翻译放哪儿

模型不打包进 APK——那样谁都装不下。第一次用时下载，下载到哪儿由你决定：

| 选项 | 说明 |
| --- | --- |
| **应用内部** | 默认。卸载 App 时模型一起清掉，不会留下 440MB 垃圾 |
| **共享目录 · 默认位置** | `Documents/ModelLibrary`，授权一次即可。换机、重装不用重下 |
| **共享目录 · 自选文件夹** | 自己挑目录，适合放进已有的模型文件夹 |

选共享目录时，模型不占应用自己的空间，读取也是零拷贝（不会偷偷复制一份 440MB）。
代价是卸载 App 后模型文件还在，需要自己清理。

换位置之后，已装好的模型**不会**自动搬过去，得在新位置重下一次。

细节见 [模型存放位置](docs/model-storage.md)。

## 跑多快

在一台骁龙 8s 手机（PJZ110）上实测：

| 输入 | 耗时 |
| --- | --- |
| 一句话、一个词（`Hi`、`Good morning.`） | 4 秒内 |
| 48 词的英文段落 | 约 17 秒 |

不是只跑 CPU 的锅——1.25-bit 的权重格式目前只有 CPU 内核，GPU（Vulkan）能算但算不了
这种格式，放上去反而更慢；NPU 需要另走 Qualcomm 的推理栈，不在这个项目里。

翻译时手机大核会从 3.35 GHz 降到 1.2 GHz 左右，所以长文耗时会比线性增长更快一点，
机身也会发热。这是 1.8B 模型在手机上的真实边界，不是可以靠调参绕过去的。

## 支持 38 种语言

中文 / English / Français / Português / Español / 日本語 / Türkçe / Русский /
العربية / 한국어 / ไทย / Italiano / Deutsch / Tiếng Việt / Bahasa Melayu /
Bahasa Indonesia / Filipino / हिन्दी / 繁體中文 / Polski / Čeština / Nederlands /
ខ្មែរ / မြန်မာ / فارسی / ગુજરાતી / اردو / తెలుగు / मराठी / עברית / বাংলা /
தமிழ் / Українська / 藏 / 哈 / 蒙 / 维 / 粤

任意两种之间都能互译，中转不需要英语。

## 自己构建

```bash
git submodule update --init --recursive
brew install cmake glslc gnu-sed          # macOS；Linux 不需要 gnu-sed

bash libs/llama.kt/scripts/build-opencl.sh  # OpenCL stub
bash libs/llama.kt/scripts/bootstrap.sh     # 换装 llama.cpp + 本地补丁

./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

需要 **JDK 21+**、**NDK r27.2**、**android-37.1**。首次执行 `bootstrap.sh` 会现场生成
136 个 Vulkan shader，要两三分钟，之后就是增量了。

debug 包约 96MB，正式包约 64MB（模型不入包）。

改完文档可以本地自查一遍链接和锚点（CI 也会跑）：`python3 scripts/check-docs.py`。

构建链和补丁的细节见 [llama.kt 集成](docs/llama-kt.md)。

## 项目结构

```
app/src/main/java/com/yi/app/
├─ engine/    # 推理：加载、翻译、取消耗时
├─ download/  # 模型下载、校验、存放位置
├─ history/   # 最近 50 条的本地记录
├─ settings/  # 偏好设置（DataStore）
└─ ui/        # Compose 界面

libs/llama.kt/  # 推理引擎（git submodule + 本地补丁）
docs/           # 深度技术文档
```

## 已知限制

- **只支持 arm64** —— 2017 年后的安卓手机基本都满足，模拟器除外
- **第一次要下 440MB** —— 之后才是完全离线；国内下载源的问题见下方说明
- **长文慢** —— 句子和段落很合适，整篇文档不适合
- **精度有上限** —— 1.25-bit 是极限压缩，术语、专有名词偶尔会走样；重要场合请人工复核
- **发烫** —— 连续翻译几分钟机身明显发热，和跑游戏大型 3D 差不多

## 想深入看

主文档只讲「是什么、怎么用」。想改代码或者搞清楚为什么这样实现：

| 文档 | 讲什么 |
| --- | --- |
| [模型存放位置](docs/model-storage.md) | 三档存储怎么选、零拷贝怎么成立、三档的实测数据 |
| [模型通道与版本对应](docs/model-channels.md) | 清单地址为什么不能原地换、`registry.json` 与 CI 校验流程 |
| [llama.kt 集成](docs/llama-kt.md) | 补丁清单、bootstrap 断点修复、Vulkan UMA、版本宏 |
| [调参与调试](docs/tuning-and-debug.md) | 推理参数、性能剖析、`am start` 注入、常见故障 |
| [v2 权重为什么还没启用](docs/v2-weight.md) | 类型号 40 碰撞、反量化不等价的完整取证 |

## 下载源说明

模型清单托管在 GitHub Release。国内直连 `github.com` 能通，但 Release 资产会 302
到被重置的域名，所以清单走 `gh-proxy.com` 转发。

权重本身有多个源，顺序由设置里的 **下载源优先顺序** 决定：

- **国内优先**（默认）：ModelScope → huggingface.co → hf-mirror
- **国外优先**：huggingface.co → ModelScope → hf-mirror

首选源不通会自动换下一个，所以这个开关只影响速度，不影响成败。

清单地址与模型代际、受支持 App 版本一一对应的约定和 CI 校验，见
[模型通道与版本对应](docs/model-channels.md)。

## License

- 应用代码：Apache-2.0
- 模型权重：[Hy-MT3](https://huggingface.co/tencent/Hy-MT3-1.8B) 系列，Apache-2.0
- 推理引擎 llama.kt / llama.cpp 及其依赖，各自许可
