package com.yi.app.download

import com.modelshelf.core.StorageSelection
import com.yi.app.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageSelectionPolicyTest {

    private val tree = "content://com.android.externalstorage.documents/tree/primary%3AYiModels"

    @Test
    fun `private 模式一律用应用私有目录`() {
        assertEquals(StorageSelection.AppPrivate, storageSelectionOf(AppSettings.STORAGE_PRIVATE, ""))
        // 之前选过共享目录，但后来又切回私有：URI 还留着也不该生效
        assertEquals(StorageSelection.AppPrivate, storageSelectionOf(AppSettings.STORAGE_PRIVATE, tree))
    }

    @Test
    fun `shared 但没选目录时退回私有`() {
        assertEquals(StorageSelection.AppPrivate, storageSelectionOf(AppSettings.STORAGE_SHARED, ""))
        assertEquals(StorageSelection.AppPrivate, storageSelectionOf(AppSettings.STORAGE_SHARED, "   "))
    }

    @Test
    fun `shared 且有目录时用 SharedTree 并带回原 URI`() {
        val sel = storageSelectionOf(AppSettings.STORAGE_SHARED, tree)
        assertTrue(sel is StorageSelection.SharedTree)
        assertEquals(tree, (sel as StorageSelection.SharedTree).treeUri)
    }

    @Test
    fun `isSharedReady 只在两个条件同时成立时为真`() {
        assertTrue(AppSettings.isSharedReady(AppSettings.STORAGE_SHARED, tree))
        assertFalse(AppSettings.isSharedReady(AppSettings.STORAGE_SHARED, ""))
        assertFalse(AppSettings.isSharedReady(AppSettings.STORAGE_PRIVATE, tree))
    }

    @Test
    fun `切目录后选择随之变化`() {
        val other = tree + "2"
        val a = storageSelectionOf(AppSettings.STORAGE_SHARED, tree)
        val b = storageSelectionOf(AppSettings.STORAGE_SHARED, other)
        assertTrue(a != b)
    }
}
