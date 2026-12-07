package com.yi.app.download

import com.modelshelf.core.StorageSelection
import com.yi.app.settings.AppSettings

/**
 * 设置 → ModelShelf 存储选择。纯函数，不碰 Context，方便单测。
 *
 * 只有「选了共享目录 **并且** 已经有 treeUri」才真的用 SharedTree；只把开关拨到
 * shared 还没选目录时，仍按私有目录处理 —— 否则 ModelShelf 会因为没有授权报
 * `DIRECTORY_AUTH_REQUIRED`，用户看到的是"模型库打不开"而不是"请先选目录"。
 */
internal fun storageSelectionOf(storageMode: String, treeUri: String): StorageSelection =
    if (AppSettings.isSharedReady(storageMode, treeUri)) {
        StorageSelection.SharedTree(treeUri)
    } else {
        StorageSelection.AppPrivate
    }
