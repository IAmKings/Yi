package com.yi.app.download

import com.modelshelf.sdk.LibraryConfirmation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 模型库要用户点头时的等待闸门。
 *
 * ModelShelf 的 `openWithConfirmation` 会挂起等一个布尔答复，而 UI 那一侧只想要
 * 「当前有没有待确认的请求」。这两件事分开之后，ViewModel 不必自己攥着
 * `CompletableDeferred`，Compose 也不必知道挂起这回事。
 */
class LibraryConfirmationGate {

    private val _pending = MutableStateFlow<LibraryConfirmation?>(null)

    /** 待确认的请求；null 表示没有。UI 观察它决定是否弹窗。 */
    val pending: StateFlow<LibraryConfirmation?> = _pending.asStateFlow()

    private var deferred: CompletableDeferred<Boolean>? = null

    /**
     * 挂起直到有人调用 [answer]。
     *
     * 只有当前这一个请求会被登记，后到的 [await] 会顶掉先到的——同一时刻用户
     * 只可能面对一个弹窗，所以这是期望行为而不是缺陷。
     */
    suspend fun await(confirmation: LibraryConfirmation): Boolean {
        val next = CompletableDeferred<Boolean>()
        deferred = next
        _pending.value = confirmation
        return next.await()
    }

    /** 回答当前请求。没有请求在等时是空操作，不会抛异常。 */
    fun answer(accepted: Boolean) {
        deferred?.complete(accepted)
        deferred = null
        _pending.value = null
    }
}
