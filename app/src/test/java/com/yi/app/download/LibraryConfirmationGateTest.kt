package com.yi.app.download

import com.modelshelf.core.StorageKind
import com.modelshelf.core.StorageLocation
import com.modelshelf.sdk.LibraryConfirmation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闸门的契约只有三条：登记后能看见、答复后能唤醒、没人问的时候答一下不该崩。
 * 这三点决定了用户会不会被卡在一个永远转圈的弹窗里。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryConfirmationGateTest {

    private val location = StorageLocation(StorageKind.entries.first(), "AppPrivate", "root")

    private fun foreign(entry: String = "stray.txt"): LibraryConfirmation =
        LibraryConfirmation.ForeignEntries(location, listOf(entry))

    private fun identityChanged(): LibraryConfirmation =
        LibraryConfirmation.IdentityChanged(location, "stored-id", "current-id")

    @Test
    fun `await 期间 pending 暴露请求内容`() = runTest {
        val gate = LibraryConfirmationGate()
        val job = launch { gate.await(foreign()) }
        runCurrent()

        val pending = gate.pending.value
        assertTrue("pending 应是 ForeignEntries", pending is LibraryConfirmation.ForeignEntries)
        assertEquals(
            listOf("stray.txt"),
            (pending as LibraryConfirmation.ForeignEntries).entries,
        )

        gate.answer(false)
        job.join()
    }

    @Test
    fun `身份冲突时 pending 是 IdentityChanged`() = runTest {
        val gate = LibraryConfirmationGate()
        val job = launch { gate.await(identityChanged()) }
        runCurrent()

        val pending = gate.pending.value
        assertTrue(pending is LibraryConfirmation.IdentityChanged)
        assertEquals("stored-id", (pending as LibraryConfirmation.IdentityChanged).storedLibraryId)

        gate.answer(true)
        job.join()
    }

    @Test
    fun `答复 true 让挂起的 await 返回 true`() = runTest {
        val gate = LibraryConfirmationGate()
        var result: Boolean? = null
        val job = launch { result = gate.await(foreign()) }
        runCurrent()

        gate.answer(true)
        job.join()

        assertEquals(true, result)
        assertNull("答复后 pending 应清空", gate.pending.value)
    }

    @Test
    fun `答复 false 让挂起的 await 返回 false`() = runTest {
        val gate = LibraryConfirmationGate()
        var result: Boolean? = null
        val job = launch { result = gate.await(foreign()) }
        runCurrent()

        gate.answer(false)
        job.join()

        assertEquals(false, result)
        assertNull(gate.pending.value)
    }

    @Test
    fun `没有请求在等时答复是空操作`() {
        val gate = LibraryConfirmationGate()

        // 不该抛：应用启动、用户连点按钮、弹窗与下载竞速时都可能走到这里。
        gate.answer(true)
        gate.answer(false)

        assertNull(gate.pending.value)
    }

    @Test
    fun `同一时刻只保留最新的待确认请求`() = runTest {
        val gate = LibraryConfirmationGate()
        val first = launch { gate.await(foreign("a.txt")) }
        runCurrent()

        val second = launch { gate.await(foreign("b.txt")) }
        runCurrent()

        val pending = gate.pending.value as LibraryConfirmation.ForeignEntries
        assertEquals(listOf("b.txt"), pending.entries)

        // 前一个 await 已被顶掉且不会有人回答它，取消掉以免测试悬停。
        first.cancel()
        second.cancel()
    }
}
