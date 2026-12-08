package com.yi.app.download

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.modelshelf.core.DefaultLocation
import com.yi.app.settings.AppSettings

/**
 * 模型存到哪。比 [com.modelshelf.core.StorageSelection] 多一个「默认共享路径」，
 * 因为那条路走的是 [com.modelshelf.sdk.ModelLibrarySdk.openSharedAtDefaultPath]，
 * 不需要用户选目录，自然也没有 treeUri。
 *
 * 纯数据，不碰 Context，方便单测。
 */
sealed interface StoreTarget {
    /** 应用内部私有目录，卸载即清理。 */
    data object Private : StoreTarget

    /** 用户自己选过的 SAF 目录。 */
    data class SharedTree(val treeUri: String) : StoreTarget

    /** ModelShelf 的默认共享位置 `Documents/ModelLibrary`，靠全盘权限直接给绝对路径。 */
    data object SharedDefault : StoreTarget
}

/**
 * 设置 → 存储目标。
 *
 * 共享目录下「有没有 treeUri」决定走哪条：选过目录就用 SharedTree，没选过就用
 * ModelShelf 的默认位置。后者需要「所有文件访问权限」，权限没给时由 UI 拦在
 * 切换之前，不会走到这里。
 */
internal fun storeTargetOf(storageMode: String, treeUri: String): StoreTarget =
    when (storageMode) {
        AppSettings.STORAGE_SHARED ->
            if (treeUri.isNotBlank()) StoreTarget.SharedTree(treeUri) else StoreTarget.SharedDefault
        AppSettings.STORAGE_SHARED_DEFAULT -> StoreTarget.SharedDefault
        else -> StoreTarget.Private
    }

/**
 * 目录选择器默认停在哪：上次选过的目录，没有就落到默认共享位置
 * `Documents/ModelLibrary`。
 *
 * [DocumentsContract.buildDocumentUriUsingTree] 把 treeUri 的根文档还原成 documentUri，
 * DocumentsUI 认这个；直接用 treeUri 有些 ROM 会退回默认位置。
 */
internal fun suggestedPickerStartUri(lastTreeUri: String): Uri =
    if (lastTreeUri.isNotBlank()) {
        runCatching {
            val tree = Uri.parse(lastTreeUri)
            DocumentsContract.buildDocumentUriUsingTree(
                tree,
                DocumentsContract.getTreeDocumentId(tree),
            )
        }.getOrElse { Uri.parse(lastTreeUri) }
    } else {
        DocumentsContract.buildDocumentUri(
            EXTERNAL_STORAGE_AUTHORITY,
            DEFAULT_VOLUME_PREFIX + DefaultLocation.RELATIVE_DIR,
        )
    }

/** 默认共享位置的绝对路径，全盘权限下可直接用（`openSharedAtDefaultPath` 的结果）。 */
internal fun defaultSharedPath(): String = DefaultLocation.filePath(DEFAULT_VOLUME)

/** 默认共享位置的 treeUri，给「用默认位置」这类文案与校验使用。 */
internal fun defaultSharedTreeUri(): String = DefaultLocation.treeUri(DEFAULT_VOLUME)

/**
 * 这个 treeUri 的持久授权还在吗。
 *
 * 卸载重装、用户在系统设置里撤销、或从别处恢复备份之后，DataStore 里记的
 * treeUri 还在但授权已经没了。这种时候必须当作"没选过"，否则会退回私有目录
 * 却仍然对外显示"共享目录"。
 */
internal fun hasPersistedGrant(resolver: ContentResolver, treeUri: String): Boolean =
    runCatching {
        resolver.persistedUriPermissions.any {
            it.uri.toString() == treeUri && it.isReadPermission
        }
    }.getOrDefault(false)

private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
private const val DEFAULT_VOLUME = "primary"
private const val DEFAULT_VOLUME_PREFIX = "$DEFAULT_VOLUME:"
