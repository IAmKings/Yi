package com.yi.app.download

import android.content.Context
import android.util.Log
import com.modelshelf.core.EnsureResult
import com.modelshelf.core.ModelRef
import com.modelshelf.core.ModelSource
import com.modelshelf.core.PackageState
import com.modelshelf.core.StorageSelection
import com.modelshelf.core.TransferPolicy
import com.modelshelf.sdk.LibraryConfirmation
import com.modelshelf.sdk.LibraryOpen
import com.modelshelf.sdk.ModelLibrary
import com.modelshelf.sdk.ModelLibrarySdk

/**
 * 当前在役模型的身份。
 *
 * [PACKAGE_DIGEST] 是 ModelShelf 的「内容指纹」——对清单里的 `{path,size,sha256}`
 * 按 path 排序做 RFC 8785 规范化后取 SHA-256。它不含下载 URL，所以换镜像/换国内加速
 * 站点都不需要改这里，只要模型字节一致。算法与 ModelShelf 的 `PackageContentId` 一致，
 * 已用其测试黄金值对拍过。
 */
object YiModel {
    const val ID = "hy-mt3-1.8b-1.25bit"

    /** 语义版本；更换 tokenizer 或推理契约时才递增，换权重不用。 */
    const val COMPAT_VERSION = 1

    /** Hy-MT3-1.8B-1.25bit.gguf（461,860,960 B，AngelSlim 官方 QAT 版）。 */
    const val PACKAGE_DIGEST = "2577295f493454fa6811abe83e4b71833bb8f453d389488d9c3226a9d490e154"

    const val ENTRY = "Hy-MT3-1.8B-1.25bit.gguf"

    const val SIZE_BYTES = 461_860_960L

    /** 默认清单（每一项的 `urls` 里 ModelScope 在最前），随 Release 一起发布。 */
    // 清单必须走可达的地址：github.com 本体能连通，但 release 资产会 302 到
    // objects.githubusercontent.com，那个域在国内被重置，拉 808 字节也会 Connection reset。
    // gh-proxy 只是转发，不做缓存，实测 206 可用。
    const val MANIFEST_URL =
        "https://gh-proxy.com/https://github.com/IAmKings/Yi/releases/download/models-v1/manifest.json"

    /**
     * 同一份清单的派生版本：每一项的 `urls` 里 `huggingface.co` 被提到最前。
     *
     * 由 `.github/workflows/models.yml` 从 [MANIFEST_URL] 那份清单现算，**不是**手写维护的
     * 第二份文件 —— 仓库里只有一份清单，改一处两边都更新。contentId 只由
     * `{path, size, sha256}` 计算、不含 urls，所以 [PACKAGE_DIGEST] 对两份通用。
     */
    const val MANIFEST_URL_HF_FIRST =
        "https://gh-proxy.com/https://github.com/IAmKings/Yi/releases/download/models-v1/manifest-hf-first.json"

    /** 「下载源优先顺序」的两个取值，同时写进 DataStore 的 `download_host`。 */
    const val HOST_MODELSCOPE = "modelscope.cn"
    const val HOST_HUGGINGFACE = "huggingface.co"

    /**
     * 首选源只决定清单里 `urls` 的先后，不裁剪任何候选：首选不可用时 ModelShelf
     * 会按顺序换下一个。所以这里不需要探测可用性，开关只影响速度、不影响成败。
     */
    fun manifestUrlFor(host: String): String =
        if (host == HOST_HUGGINGFACE) MANIFEST_URL_HF_FIRST else MANIFEST_URL
}

/**
 * 模型下载 / 校验 / 存放全部交给 ModelShelf。
 *
 * 支持三种存储目标，由 [applySelection] 切换：
 * - [StoreTarget.Private]：私有目录，`realPath()` 恒有值，零拷贝。
 * - [StoreTarget.SharedTree]：用户选的共享目录。零拷贝的**前提**是拿到
 *   「所有文件访问权限」——ModelShelf 的 `SafPathStore.realPath()` 在 API 30+
 *   会先查 `Environment.isExternalStorageManager()`，没有权限直接返回 null，
 *   此时 `nativePath()` 退化成 `/proc/self/fd/N`，而 FUSE 下按路径重开 fd 会被拒，
 *   llama.kt 的 mmap 大概率失败。所以这条路径要引导用户去授权。
 * - [StoreTarget.SharedDefault]：ModelShelf 的默认共享位置 `Documents/ModelLibrary`。
 *   走 `openSharedAtDefaultPath`，全盘权限下直接拿到绝对路径，用户不用选目录。
 *   它同样要求全盘权限，没有时库返回 `Rejected(UNSUPPORTED, UNSUPPORTED_STORAGE)`。
 */
class ModelShelfInstaller(private val context: Context) {

    private companion object {
        const val TAG = "YiModel"
        const val DEFAULT_VOLUME = "primary"
    }

    private val ref = ModelRef(YiModel.ID, YiModel.COMPAT_VERSION, YiModel.PACKAGE_DIGEST)

    /** 首选下载源；只影响拉哪份清单，见 [YiModel.manifestUrlFor]。 */
    @Volatile
    private var downloadHost: String = YiModel.HOST_MODELSCOPE

    private val source: ModelSource
        get() = ModelSource(YiModel.manifestUrlFor(downloadHost), YiModel.PACKAGE_DIGEST)

    private var library: ModelLibrary? = null

    /** 当前打开模型库用的目标；切换位置时会整体重置库实例。 */
    private var target: StoreTarget = StoreTarget.Private

    /** 换存储位置：库实例绑在旧位置的文件上，必须丢弃重建。 */
    /**
     * [force] 用于「重选同一个目录」：授权位可能刚从只读升成读写，StorageSelection 没变，
     * 但旧的库实例绑的还是旧授权，必须丢掉重建，否则会一直报「持久授权已失效」。
     */
    fun applySelection(next: StoreTarget, force: Boolean = false) {
        if (!force && next == target) return
        close()
        target = next
        Log.i(TAG, "storage target -> $next (force=$force)")
    }

    /**
     * 换首选下载源。下次 [ensure] 会用对应那份清单；已下的字节还在 ModelShelf 的
     * staging 里，继续续传不受影响（contentId 与 urls 无关）。
     */
    fun setDownloadHost(host: String) {
        val next = if (host == YiModel.HOST_HUGGINGFACE) YiModel.HOST_HUGGINGFACE else YiModel.HOST_MODELSCOPE
        if (next == downloadHost) return
        downloadHost = next
        Log.i(TAG, "download host -> $next manifest=${YiModel.manifestUrlFor(next)}")
    }

    /** 供界面判断「共享目录是否真的零拷贝」；仅 API 30+ 有意义。 */
    fun sharedZeroCopyReady(): Boolean =
        android.os.Build.VERSION.SDK_INT >= 30 &&
            runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false)

    /**
     * `ModelLibrarySdk.open(ctx, selection)` 是便捷重载，它把 `allowAllFilesPath`
     * 固定成 false —— 共享目录下 `SafPathStore.realPath()` 因此恒返回 null，
     * `nativePath()` 退化成 `/proc/self/fd/N`，llama.kt 按路径重开 fd 会被拒，
     * mmap 直接失败。零拷贝必须显式走五参数重载，第三位单独打开。
     */
    private fun allowAllFilesPath(): Boolean =
        target is StoreTarget.SharedTree && sharedZeroCopyReady()

    /** [StoreTarget] → 库的 [StorageSelection]；默认共享位置走另一条入口，不会用到这里。 */
    private fun selectionForOpen(): StorageSelection = when (val t = target) {
        StoreTarget.Private -> StorageSelection.AppPrivate
        is StoreTarget.SharedTree -> StorageSelection.SharedTree(t.treeUri)
        StoreTarget.SharedDefault -> StorageSelection.AppPrivate
    }

    /**
     * 默认共享位置要求目录已存在：库按路径打开时不会替你建目录，缺了直接
     * `Rejected(DIRECTORY_UNAVAILABLE)`。全盘权限下这里顺手补上。
     */
    private fun ensureDefaultLocationExists() {
        if (!sharedZeroCopyReady()) return
        runCatching {
            val dir = java.io.File(defaultSharedPath())
            if (dir.isDirectory) return@runCatching
            if (dir.mkdirs()) Log.i(TAG, "已创建默认共享目录 $dir")
            else Log.w(TAG, "无法创建默认共享目录 $dir")
        }.onFailure { Log.w(TAG, "检查默认共享目录失败", it) }
    }

    /** 第一次打开：什么都不预先接受，交给库判定需不需要用户点头。 */
    private fun openOnce(): LibraryOpen = when (target) {
        StoreTarget.SharedDefault -> {
            ensureDefaultLocationExists()
            ModelLibrarySdk.openSharedAtDefaultPath(context, DEFAULT_VOLUME, false)
        }
        else -> ModelLibrarySdk.open(context, selectionForOpen(), false, false, allowAllFilesPath())
    }

    /** 用户点头之后带标志重开：只接受他刚确认的那一类。 */
    private fun reopenAccepted(confirmation: LibraryConfirmation): LibraryOpen =
        if (target == StoreTarget.SharedDefault) {
            ensureDefaultLocationExists()
            ModelLibrarySdk.openSharedAtDefaultPath(
                context,
                DEFAULT_VOLUME,
                confirmation is LibraryConfirmation.ForeignEntries,
            )
        } else {
            ModelLibrarySdk.open(
                context,
                selectionForOpen(),
                confirmation is LibraryConfirmation.ForeignEntries,
                confirmation is LibraryConfirmation.IdentityChanged,
                allowAllFilesPath(),
            )
        }
    /**
     * 直接打开，不做任何确认。目录里有陌生内容或库身份变了时返回 null——
     * 这两种情况需要用户点头，走 [open]。
     */
    private fun library(): ModelLibrary? {
        library?.let { return it }
        return adopt(openOnce(), "open")
    }

    /**
     * 带确认地打开：第一次不预先接受任何东西，库返回「需要确认」时问用户，
     * 得到肯定回答后只带上那一类标志重开。
     *
     * 用户拒绝时返回 null，调用方按「模型库不可用」处理即可，不会死循环。
     */
    suspend fun open(confirm: suspend (LibraryConfirmation) -> Boolean): ModelLibrary? {
        library?.let { return it }
        val first = openOnce()
        adopt(first, "open")?.let { return it }

        val pending = when (first) {
            is LibraryOpen.RequiresConfirmation ->
                LibraryConfirmation.ForeignEntries(first.location, first.foreignEntries)
            is LibraryOpen.RequiresIdentityConfirmation ->
                LibraryConfirmation.IdentityChanged(
                    first.location,
                    first.storedLibraryId,
                    first.currentLibraryId,
                )
            else -> return null
        }
        if (!confirm(pending)) return null
        return adopt(reopenAccepted(pending), "open(reconfirmed)")
    }

    /** 把 [LibraryOpen] 收成可用的库实例；需要用户确认的情况一律返回 null。 */
    private fun adopt(opened: LibraryOpen, via: String): ModelLibrary? =
        classifyLibraryOpen(opened, via)?.also { library = it }

    /** 已安装则返回可直接交给 llama.kt 的绝对路径。 */
    fun installedPath(): String? {
        val lib = library() ?: return null
        if (lib.query(ref) !is PackageState.Ready) return null
        val handle = runCatching { lib.openModel(ref) }.getOrNull() ?: return null
        return try {
            val path = handle.nativePath()
            // /proc/self/fd/N 说明 ModelShelf 没拿到真实路径（通常是缺「所有文件访问权限」）。
            // 仍交给上层尝试，但把这一事实记下来，免得加载失败时无从判断。
            if (path != null && path.startsWith("/proc/self/fd/")) {
                Log.w(TAG, "nativePath 是 fd 代理（缺所有文件访问权限？）path=$path")
            }
            path
        } catch (_: Exception) {
            null
        } finally {
            runCatching { handle.close() }
        }
    }

    /** 下载（自动续传）+ 校验。成功返回写入字节数。 */
    suspend fun ensure(onProgress: (done: Long, total: Long) -> Unit): Result<Long> {
        val lib = library()
            ?: return Result.failure(IllegalStateException("模型库需要确认后才能使用，请在设置里重试"))
        return runCatching {
            when (val result = lib.ensure(ref, source, TransferPolicy(), null) { progress ->
                onProgress(progress.bytesWritten, progress.totalBytes)
            }) {
                is EnsureResult.Ready -> {
                    Log.i(TAG, "ensure ready, bytes=${result.bytes} network=${result.networkBytes}")
                    result.bytes
                }
                // Paused 不是失败：已写入的字节保留，下次 ensure 会从断点续传。
                is EnsureResult.Paused -> {
                    Log.w(TAG, "ensure paused, written=${result.bytesWritten}/${result.totalBytes}")
                    error("下载已暂停（已写入 ${result.bytesWritten} 字节）")
                }
                is EnsureResult.Failed -> {
                    Log.e(TAG, "ensure failed: code=${result.error.code} retryable=${result.error.retryable} msg=${result.error.message}", result.error.cause)
                    error("${result.error.code}: ${result.error.message}")
                }
            }
        }
    }

    fun delete(): Boolean = library()?.let { runCatching { it.delete(ref) }.isSuccess } ?: false


    /**
     * 一次性诊断：逐个试清单里的候选源，只读 1 字节，报告握手/响应结果。
     * 目的是把「TLS 握手就挂」和「body 传到一半挂」区分开。
     */
    fun probeSources(urls: List<String>) {
        Thread {
            for (u in urls) {
                val t0 = System.currentTimeMillis()
                var conn: java.net.HttpURLConnection? = null
                try {
                    conn = (java.net.URL(u).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 12_000
                        readTimeout = 12_000
                        instanceFollowRedirects = true
                        setRequestProperty("Range", "bytes=0-0")
                    }
                    val code = conn.responseCode
                    val len = conn.contentLengthLong
                    val got = runCatching { conn.inputStream.use { it.read() } }.getOrDefault(-1)
                    Log.i(TAG, "probe OK  ${conn.url} code=$code len=$len firstByte=$got ${System.currentTimeMillis()-t0}ms")
                } catch (e: Exception) {
                    Log.w(TAG, "probe FAIL ${u.substringAfter("//").take(48)} ${e.javaClass.simpleName}: ${e.message} ${System.currentTimeMillis()-t0}ms")
                } finally {
                    conn?.disconnect()
                }
            }
        }.start()
    }

    /** 诊断：把模型库的状态、进度、传输策略打到 logcat。 */
    fun logDiagnostics() {
        runCatching {
            val lib = library() ?: return@runCatching Log.w(TAG, "diagnostics skipped: 模型库尚未打开")
            Log.i(TAG, "manifestUrl=${YiModel.manifestUrlFor(downloadHost)}")
            Log.i(TAG, "query=${lib.query(ref)}")
            Log.i(TAG, "policy=${lib.policy()}")
            Log.i(TAG, "progresses=${lib.progresses()}")
            Log.i(TAG, "probes=${lib.probes()}")
            Log.i(TAG, "diagnose=${lib.diagnose()}")
        }.onFailure { Log.e(TAG, "diagnostics failed", it) }
    }

    fun close() {
        runCatching { library?.close() }
        library = null
    }
}

/**
 * [ModelLibrarySdk.open] 结果到「可用库实例」的纯分类，不碰 Android Context，
 * 所以能在纯 JVM 单元测试里覆盖。
 *
 * 只有 Ready 才算成功；另外三种都意味着「需要用户先点头」或「确实不可用」，
 * 统一返回 null，由调用方转成用户可见的提示。
 */
internal fun classifyLibraryOpen(opened: LibraryOpen, via: String): ModelLibrary? = when (opened) {
    is LibraryOpen.Ready -> {
        Log.i(OPS_TAG, "$via ready, location=${opened.location}, status=${opened.status}")
        opened.library
    }
    is LibraryOpen.Rejected -> {
        Log.e(OPS_TAG, "$via rejected: ${opened.error.code} ${opened.error.message}", opened.error.cause)
        null
    }
    is LibraryOpen.RequiresConfirmation -> {
        Log.w(OPS_TAG, "$via needs confirmation(foreign), location=${opened.location}, entries=${opened.foreignEntries}")
        null
    }
    is LibraryOpen.RequiresIdentityConfirmation -> {
        Log.w(
            OPS_TAG,
            "$via needs confirmation(identity), location=${opened.location}, " +
                "stored=${opened.storedLibraryId}, current=${opened.currentLibraryId}",
        )
        null
    }
}

private const val OPS_TAG = "YiModel"
