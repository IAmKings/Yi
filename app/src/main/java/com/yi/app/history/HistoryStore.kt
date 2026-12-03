package com.yi.app.history

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class TranslationRecord(
    val id: Long = 0,
    val createdAt: Long,
    val sourceLang: String,
    val targetLang: String,
    val sourceText: String,
    val outputText: String,
)

@Serializable
private data class HistoryDocument(
    val version: Int = 1,
    val nextId: Long = 1,
    val records: List<TranslationRecord> = emptyList(),
)

/**
 * 翻译历史持久化。
 *
 * 历史上这里用 Room + KSP；AGP 9 内置 Kotlin 之后 KSP 的插件解析在当前工具链下不可用
 * （见 Phase 0 结论），而历史数据的操作只有 list/insert/delete/clear 且上限 50 条，
 * 不值得为它保留一整套注解处理器工具链，因此改为单文件 JSON。
 *
 * 写入是「全量重写 + 原子替换」：先写 history.json.tmp 再 rename，
 * 保证进程被杀时不会留下半截 JSON。
 */
class HistoryStore(
    context: Context,
    private val keep: Int = 50,
) {
    private val file = File(context.filesDir, FILE_NAME)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val mutex = Mutex()
    private val _records = MutableStateFlow<List<TranslationRecord>>(emptyList())
    val records: StateFlow<List<TranslationRecord>> = _records.asStateFlow()

    private var nextId: Long = 1

    init {
        // 文件很小（≤50 条），在构造期同步读一次，避免 UI 首帧空列表抖动。
        runCatching {
            if (file.exists()) {
                val doc = json.decodeFromString<HistoryDocument>(file.readText())
                _records.value = doc.records.sortedByDescending { it.id }.take(keep)
                nextId = maxOf(doc.nextId, (_records.value.maxOfOrNull { it.id } ?: 0L) + 1)
            }
        }
    }

    suspend fun insert(record: TranslationRecord): Long = withContext(Dispatchers.IO) {
        mutex.withLock {
            val stored = if (record.id == 0L) record.copy(id = nextId++) else record
            _records.value = (listOf(stored) + _records.value).take(keep)
            persist()
            stored.id
        }
    }

    suspend fun delete(record: TranslationRecord) = withContext(Dispatchers.IO) {
        mutex.withLock {
            _records.value = _records.value.filterNot { it.id == record.id }
            persist()
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            _records.value = emptyList()
            persist()
        }
    }

    private fun persist() {
        runCatching {
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(json.encodeToString(HistoryDocument(nextId = nextId, records = _records.value)))
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }
    }

    private companion object {
        const val FILE_NAME = "history.json"
    }
}
