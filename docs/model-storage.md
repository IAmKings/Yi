# 模型存放在哪儿

模型 440MB，装哪儿是个真问题：装应用私有目录，卸载就没了；装共享目录，重装不用重下。

所以设置里给了三档：

| 选项 | 实际位置 | 卸载后 | 需要什么 |
|---|---|---|---|
| 应用内部（默认） | `files/ModelLibrary/packages/<contentId>/payload/` | 一起删掉 | 无 |
| 共享目录 · 默认位置 | `/storage/emulated/0/Documents/ModelLibrary/` | 保留 | 「所有文件访问权限」 |
| 共享目录 · 自选文件夹 | 用户挑的任意 SAF 目录 | 保留 | 「所有文件访问权限」+ 目录授权 |

共享目录的意义是**重装不用重下 440MB**：把权重放进公共目录，重装后依然能读到。

## 默认位置

「默认位置」不需要用户挑目录 —— 授权之后点一下就生效，目录不存在时 App 自己
`mkdirs()`（ModelShelf 的 `openSharedAtDefaultPath()` 只认已存在的目录，被改名或
删掉会报 `DIRECTORY_UNAVAILABLE`，不会替你建）。路径本身来自 ModelShelf 0.1.2 的
`DefaultLocation`：`/storage/emulated/0/Documents/ModelLibrary`。

## 自选文件夹

「自选文件夹」下再点「选择文件夹/更换文件夹」才弹 SAF 选择器，起点优先落在上次选过
的目录，没有上次记录就停在默认位置。取消则退回应用内部，不留「标签说共享、实际存私有」。

## 零拷贝靠哪个权限

共享目录能不能零拷贝，取决于一个系统权限。

ModelShelf 的 `SafPathStore.realPath()` 在 API 30+ 会先查
`Environment.isExternalStorageManager()`。拿到「所有文件访问权限」时它能把
`treeUri` 还原成真实路径，`openModel().nativePath()` 就直接是可用路径；拿不到时
只能给 `/proc/self/fd/N`，而 FUSE 下按路径重开 fd 会被拒，llama.kt 的 mmap 就失败。

所以设置页在两种共享模式下都会显示「去授权」按钮，跳
`Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`（少数 ROM 没有按包名的
入口时退回总列表）。授权状态在每次回到前台时重查一次。

真机实测同一句译文在三个位置都是 1–4 tok/s（受机身温度和后台占用影响波动较大），
零拷贝没有带来速度损失。

## 五个实现细节

都是踩过才发现的：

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
- **ModelShelf 不提供「默认共享目录」**。`StorageSelection.Auto` 是无状态单例，打开
  时只找已有的持久授权；默认落点得 App 自己给，就是上面 `DefaultLocation` 那个路径。

## 模型下载到哪一步了

下载中的文件在 `staging/`，不在 `packages/`。库先把权重写到
`staging/<contentId>/payload/`，校验通过后才提升到 `packages/<contentId>/payload/`。
所以下载期间盯 `packages/` 只会看到很小的目录，容易误判成「根本没开始下」。看进度要盯
staging，命令见 [tuning-and-debug.md](tuning-and-debug.md)。
