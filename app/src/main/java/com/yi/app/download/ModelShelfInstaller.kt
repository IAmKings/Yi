package com.yi.app.download

import android.content.Context
import com.modelshelf.core.EnsureResult
import com.modelshelf.core.ModelRef
import com.modelshelf.core.ModelSource
import com.modelshelf.core.PackageState
import com.modelshelf.core.StorageSelection
import com.modelshelf.core.TransferPolicy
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
    const val ID = "hy-mt2-1.8b-1.25bit"

    /** 语义版本；更换 tokenizer 或推理契约时才递增，换权重不用。 */
    const val COMPAT_VERSION = 1

    /** Hy-MT2-1.8B-1.25bit-v2.gguf（461,860,800 B）。 */
    const val PACKAGE_DIGEST = "d138cfceceaf791ba80c2e98965a90bf9a38591f06a6f9bd449450ae65901784"

    const val ENTRY = "Hy-MT2-1.8B-1.25bit-v2.gguf"

    const val SIZE_BYTES = 461_860_800L

    /** 清单随 Release 一起发布，见 .github/workflows/release.yml 的 models 资产。 */
    const val MANIFEST_URL = "https://github.com/IAmKings/Yi/releases/download/models-v1/manifest.json"
}

/**
 * 模型下载 / 校验 / 存放全部交给 ModelShelf。
 *
 * 存储用 [StorageSelection.AppPrivate]：ModelShelf 的 `PrivatePathStore.realPath()`
 * 返回真实绝对路径，所以 `openModel().nativePath()` 能直接喂给 llama.kt —— 既不需要
 * 额外拷贝 440MB，也避开了 SAF/FUSE 下 `/proc/self/fd` 无法重开的平台限制。
 */
class ModelShelfInstaller(private val context: Context) {

    private val ref = ModelRef(YiModel.ID, YiModel.COMPAT_VERSION, YiModel.PACKAGE_DIGEST)
    private val source = ModelSource(YiModel.MANIFEST_URL, YiModel.PACKAGE_DIGEST)

    private var library: ModelLibrary? = null

    private fun library(): ModelLibrary {
        library?.let { return it }
        val opened = ModelLibrarySdk.open(context, StorageSelection.AppPrivate)
        val lib = when (opened) {
            is LibraryOpen.Ready -> opened.library
            is LibraryOpen.Rejected -> error("模型库不可用：${opened.error.message}")
            is LibraryOpen.RequiresConfirmation -> error("模型库需要确认目录：${opened.location}")
        }
        library = lib
        return lib
    }

    /** 已安装则返回可直接交给 llama.kt 的绝对路径。 */
    fun installedPath(): String? {
        val lib = runCatching { library() }.getOrNull() ?: return null
        if (lib.query(ref) !is PackageState.Ready) return null
        val handle = runCatching { lib.openModel(ref) }.getOrNull() ?: return null
        return try {
            handle.nativePath()
        } catch (_: Exception) {
            null
        } finally {
            runCatching { handle.close() }
        }
    }

    /** 下载（自动续传）+ 校验。成功返回写入字节数。 */
    suspend fun ensure(onProgress: (done: Long, total: Long) -> Unit): Result<Long> {
        val lib = runCatching { library() }.getOrElse { return Result.failure(it) }
        return runCatching {
            when (val result = lib.ensure(ref, source, TransferPolicy(), null) { progress ->
                onProgress(progress.bytesWritten, progress.totalBytes)
            }) {
                is EnsureResult.Ready -> result.bytes
                // Paused 不是失败：已写入的字节保留，下次 ensure 会从断点续传。
                is EnsureResult.Paused -> error("下载已暂停（已写入 ${result.bytesWritten} 字节）")
                is EnsureResult.Failed -> error(result.error.message)
            }
        }
    }

    fun delete(): Boolean = runCatching { library().delete(ref) }.isSuccess

    fun close() {
        runCatching { library?.close() }
        library = null
    }
}
