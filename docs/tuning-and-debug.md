# 推理参数、性能与调试

## 推理参数

Hy-MT2 官方 1.8B 推荐：`temperature=0.7 · top_k=20 · top_p=0.6 · min_p=0.05`；
nPredict 默认 1024（设置可调 64–4096）。

上下文预算守卫：`nCtx − nPredict − 32` 为源文本最大 token 数，超限直接返回「输入过长」
提示（不静默截断源文，避免「半翻译」）。

## 性能（PJZ110 / Snapdragon 8s / Adreno 830 真机）

下表是**应用内实测**，端到端口径：UI 上那个 `tok/s` 把预填也算进分母，短句会被预填和
小分母拖到几乎为 0，不代表解码速度。

| 场景 | 实测 | 说明 |
| --- | --- | --- |
| 短句（`Hi` 之类） | 4 秒内出结果，速度显示 0–1 tok/s | 输出只有几个 token，数字没有参考意义 |
| 48 词英文段落（≈330 prompt token） | **17.5 秒，速度显示 3 tok/s** | 典型可用场景 |
| Vulkan GPU（Adreno 830, `ngl=all`） | 明显更慢 | STQ 权重类型不被 Vulkan kernel 支持，权重仍留 CPU，只把 KV/激活放 GPU |
| NPU（Hexagon / MTK APU） | — | llama.cpp 无 NPU 后端，需要 QNN/NeuroPilot 另一条运行时 |

早期记录过 `tg ≈ 23–27 tok/s / pp ≈ 31`，那是长输出、机身未发烫时测的**纯解码**数字，
和应用内端到端不是一回事。机身温度影响极大：同一段文本在发烫时能掉到 1–2 tok/s
（实测大核会被压到 1.2 GHz，只有峰值 3.35 GHz 的三分之一）。

## 集成调试

### 注入输入（绕过输入法）

```bash
adb shell am force-stop com.yi.translator
adb shell "am start -n com.yi.translator/com.yi.app.MainActivity \
    --es source 'The weather is really nice today.'"
```

- `--es source` 直接预填输入框（绕过 IME）。手动输入时（`adb shell input text`）中文 IME 会
  把 `%` / `.` 重构成全角（`％` / `。`）—— 不要用这个通道做自动化测试入口。
- **`--es source` 只对「不在后台进程里」的 Activity 生效。** 应用还挂在后台时
  `am start` 不会走 `onNewIntent`（启动 Intent 没带 `SINGLE_TOP`），输入框保持原样，
  看起来像「注入失败」。所以自动化脚本要先 force-stop。
- 整条 `am start` 要用引号交给设备 shell，否则空格会把参数切碎、只注入第一个单词。

### 看 prompt 与完成状态

```bash
adb logcat -s YiEngine
```

能看到 formatChat 渲染后的 prompt，以及 `done`、`truncated`、`tokensPerSec`。

### 看下载进度

**下载过程中文件在 `staging/`，不在 `packages/`**（原因见
[model-storage.md](model-storage.md#模型下载到哪一步了)）：

```bash
# 共享目录 / 默认位置
adb shell 'ls -l /sdcard/Documents/ModelLibrary/staging/*/payload/ 2>/dev/null'

# 应用内部模式
adb shell 'run-as com.yi.translator sh -c "ls -l files/ModelLibrary/staging/*/payload/"'
```

应用内部那条必须写成 `run-as ... sh -c "..."`：`adb shell` 是 `shell` 用户在跑，
它读不到 `/data/data/com.yi.translator`，`*` 不会被展开。

日志 `query=Missing` → `ensure ready, bytes=461860800 network=461860800` 是
「下载 → 校验 → 提升」的全过程，两端字节数相等即提升成功；此后 staging 会被清空。

### 共享目录加载失败

测共享目录前先给全盘权限，否则 ModelShelf 只能拿到 `/proc/self/fd/N`，加载报
`failed to open GGUF file`：

```bash
adb shell appops set com.yi.translator MANAGE_EXTERNAL_STORAGE allow
```

等价于在设置页点「去授权」。`dumpsys package` 里该权限仍显示 `granted=false`，
属正常 —— 特殊权限走 appops，`Environment.isExternalStorageManager()` 读的也是 appops。

## 其它踩坑

- `adb shell run-as ... sh -c 'sha256sum ...'` 的引号会被二次解析，可能读到 0 字节并
  返回空串哈希；要校验就走 `adb shell run-as com.yi.translator sha256sum <path>`。
- `adb shell du -sk` 在共享目录上只反映目录块数，不能用来判断下载进度，应改看文件大小。
- 按截图比例估算的 y 坐标不可靠，点不到控件时用 `adb shell uiautomator dump` 取真实
  bounds。
