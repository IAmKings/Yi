package com.yi.app.download

import com.yi.app.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageSelectionPolicyTest {

    private val tree = "content://com.android.externalstorage.documents/tree/primary%3AYiModels"

    @Test
    fun `private 模式一律用应用私有目录`() {
        assertEquals(StoreTarget.Private, storeTargetOf(AppSettings.STORAGE_PRIVATE, ""))
        // 之前选过共享目录，但后来又切回私有：URI 还留着也不该生效
        assertEquals(StoreTarget.Private, storeTargetOf(AppSettings.STORAGE_PRIVATE, tree))
    }

    @Test
    fun `shared 且有目录时用 SharedTree 并带回原 URI`() {
        val target = storeTargetOf(AppSettings.STORAGE_SHARED, tree)
        assertTrue(target is StoreTarget.SharedTree)
        assertEquals(tree, (target as StoreTarget.SharedTree).treeUri)
    }

    @Test
    fun `shared 但没选目录时落到默认共享位置`() {
        assertEquals(StoreTarget.SharedDefault, storeTargetOf(AppSettings.STORAGE_SHARED, ""))
        assertEquals(StoreTarget.SharedDefault, storeTargetOf(AppSettings.STORAGE_SHARED, "   "))
    }

    @Test
    fun `shared_default 忽略残留的 treeUri`() {
        // 从自选目录切到默认位置后，DataStore 里可能还留着旧 URI，不能让它生效。
        assertEquals(StoreTarget.SharedDefault, storeTargetOf(AppSettings.STORAGE_SHARED_DEFAULT, tree))
        assertEquals(StoreTarget.SharedDefault, storeTargetOf(AppSettings.STORAGE_SHARED_DEFAULT, ""))
    }

    @Test
    fun `切目录后目标随之变化`() {
        val other = tree + "2"
        val a = storeTargetOf(AppSettings.STORAGE_SHARED, tree)
        val b = storeTargetOf(AppSettings.STORAGE_SHARED, other)
        assertFalse(a == b)
    }

    @Test
    fun `isSharedMode 覆盖两种共享模式`() {
        assertTrue(AppSettings.isSharedMode(AppSettings.STORAGE_SHARED))
        assertTrue(AppSettings.isSharedMode(AppSettings.STORAGE_SHARED_DEFAULT))
        assertFalse(AppSettings.isSharedMode(AppSettings.STORAGE_PRIVATE))
        assertFalse(AppSettings.isSharedMode(""))
    }

    @Test
    fun `默认共享位置的绝对路径与 treeUri 都指向 Documents-ModelLibrary`() {
        assertEquals("/storage/emulated/0/Documents/ModelLibrary", defaultSharedPath())
        val uri = defaultSharedTreeUri()
        assertTrue("treeUri 应以 externalstorage 的 tree 开头：$uri", uri.startsWith("content://com.android.externalstorage.documents/tree/"))
        // 目录里的斜杠必须编码成 %2F，否则 DocumentsUI 认不出这是子目录。
        assertTrue("treeUri 应含编码后的子目录：$uri", uri.contains("Documents%2FModelLibrary"))
    }
}
