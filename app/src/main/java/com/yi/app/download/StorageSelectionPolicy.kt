package com.yi.app.download

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.modelshelf.core.StorageSelection
import com.yi.app.settings.AppSettings

/**
 * 设置 → ModelShelf 存储选择。纯函数，不碰 Context，方便单测。
 *
 * 只有「选了共享目录 **并且** 已经有 treeUri」才真的用 SharedTree；只把开关拨到
 * shared 还没选目录时，仍按私有目录处理 —— 否则 ModelShelf 会因为没有授权报
 * `DIRECTORY_AUTH_REQUIRED`，用户看到的是"模型库打不开"而不是"请先选目录"。
 *
 * UI 层保证「共享目录」这个状态只在真的拿到授权之后才出现（选了就弹选择器，
 * 取消则退回应用内部），所以这里的兜底正常情况下不会被看到。
 */
internal fun storageSelectionOf(storageMode: String, treeUri: String): StorageSelection =
    if (AppSettings.isSharedReady(storageMode, treeUri)) {
        StorageSelection.SharedTree(treeUri)
    } else {
        StorageSelection.AppPrivate
    }

/**
 * 目录选择器默认停在哪。
 *
 * ModelShelf 没有"默认共享目录"的概念（`StorageSelection.Auto` 是个无状态单例，
 * 打开时只找已有的持久授权），所以默认位置由 App 自己给：直接落到公共
 * 「文档」目录，用户在那里新建或选中一个文件夹就行，不必从根目录开始翻。
 * 少数 ROM 的 ExternalStorageProvider 不认这个 docId 时会自动退回默认位置。
 */
internal fun suggestedPickerStartUri(): Uri =
    DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, "primary:Documents")

private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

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
