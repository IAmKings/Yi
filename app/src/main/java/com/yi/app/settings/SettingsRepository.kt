package com.yi.app.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private val Context.settingsStore by preferencesDataStore("settings")

data class AppSettings(
    val sourceLang: String = "English",
    val targetLang: String = "Chinese",
    val temperature: Float = 0.7f,
    val maxTokens: Int = 1024,
    val contextSize: Int = 4096,
    val downloadHost: String = HOST_MODELSCOPE,
    /** `private` = 应用私有目录；`shared` = 用户选的共享目录（SAF tree）。 */
    val storageMode: String = STORAGE_PRIVATE,
    /** 共享目录的 SAF tree URI；只在 [storageMode] 为 `shared` 时有意义。 */
    val sharedTreeUri: String = "",
    /** 共享目录的显示名，仅用于界面展示。 */
    val sharedTreeLabel: String = "",
) {
    companion object {
        const val STORAGE_PRIVATE = "private"

        /** 用户自选的共享目录，配 [sharedTreeUri] 使用。 */
        const val STORAGE_SHARED = "shared"

        /** ModelShelf 的默认共享位置 `Documents/ModelLibrary`，靠全盘权限给绝对路径，不需要选目录。 */
        const val STORAGE_SHARED_DEFAULT = "shared_default"

        /** 下载源优先顺序；取值必须与 `download/YiModel.HOST_*` 一致。 */
        const val HOST_MODELSCOPE = "modelscope.cn"
        const val HOST_HUGGINGFACE = "huggingface.co"

        /** 两种共享模式（默认位置 / 自选目录）。 */
        fun isSharedMode(storageMode: String): Boolean =
            storageMode == STORAGE_SHARED || storageMode == STORAGE_SHARED_DEFAULT

        /** 共享目录「真的能用」需要同时有条目和 URI。 */
        fun isSharedReady(storageMode: String, sharedTreeUri: String): Boolean =
            storageMode == STORAGE_SHARED && sharedTreeUri.isNotBlank()
    }
}

class SettingsRepository(private val context: Context) {
    private object Keys {
        val SOURCE = stringPreferencesKey("source_lang")
        val TARGET = stringPreferencesKey("target_lang")
        val TEMP = floatPreferencesKey("temperature")
        val MAX_TOKENS = intPreferencesKey("max_tokens")
        val CTX = intPreferencesKey("context_size")
        val HOST = stringPreferencesKey("download_host")
        val LAST_SOURCE = stringPreferencesKey("last_source")
        val LAST_OUTPUT = stringPreferencesKey("last_output")
        val LAST_STATS = stringPreferencesKey("last_stats")
        val STORAGE_MODE = stringPreferencesKey("storage_mode")
        val TREE_URI = stringPreferencesKey("shared_tree_uri")
        val TREE_LABEL = stringPreferencesKey("shared_tree_label")
    }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { p ->
        AppSettings(
            sourceLang = p[Keys.SOURCE] ?: "English",
            targetLang = p[Keys.TARGET] ?: "Chinese",
            temperature = p[Keys.TEMP] ?: 0.7f,
            maxTokens = p[Keys.MAX_TOKENS] ?: 1024,
            contextSize = p[Keys.CTX] ?: 4096,
            // 旧版本存的是 huggingface.co / hf-mirror.com 这类「镜像 host」，
            // 语义已改成「取谁的 url 排在前面」：前者对国外优先，其余一律归国内优先。
            downloadHost =
                if (p[Keys.HOST] == AppSettings.HOST_HUGGINGFACE) AppSettings.HOST_HUGGINGFACE
                else AppSettings.HOST_MODELSCOPE,
            storageMode = p[Keys.STORAGE_MODE] ?: AppSettings.STORAGE_PRIVATE,
            sharedTreeUri = p[Keys.TREE_URI] ?: "",
            sharedTreeLabel = p[Keys.TREE_LABEL] ?: "",
        )
    }

    suspend fun setSourceLang(v: String) = context.settingsStore.edit { it[Keys.SOURCE] = v }
    suspend fun setTargetLang(v: String) = context.settingsStore.edit { it[Keys.TARGET] = v }
    suspend fun setTemperature(v: Float) = context.settingsStore.edit { it[Keys.TEMP] = v }
    suspend fun setMaxTokens(v: Int) = context.settingsStore.edit { it[Keys.MAX_TOKENS] = v }
    suspend fun setContextSize(v: Int) = context.settingsStore.edit { it[Keys.CTX] = v }
    suspend fun setDownloadHost(v: String) = context.settingsStore.edit { it[Keys.HOST] = v }

    suspend fun setStorageMode(v: String) = context.settingsStore.edit { it[Keys.STORAGE_MODE] = v }

    /** 记下用户选的共享目录。授权本身由 [com.yi.app.download.ModelShelfInstaller] 打开时持久化。 */
    suspend fun setSharedTree(uri: String, label: String) = context.settingsStore.edit {
        it[Keys.TREE_URI] = uri
        it[Keys.TREE_LABEL] = label
    }

    // ---- last translation snapshot (cross-process restore) ----
    private val L_SRC = stringPreferencesKey("last_source")
    private val L_OUT = stringPreferencesKey("last_output")
    private val L_STA = stringPreferencesKey("last_stats")

    /** Blocking read, used once at ViewModel init only. */
    fun lastTranslationBlocking(): Triple<String, String, String> {
        val prefs = runBlocking { context.settingsStore.data.first() }
        return Triple(
            prefs[Keys.LAST_SOURCE] ?: "",
            prefs[Keys.LAST_OUTPUT] ?: "",
            prefs[Keys.LAST_STATS] ?: "",
        )
    }

    /** Explicit clear — the "empty session" marker (blank source => no restore). */
    fun clearLastTranslationBlocking() {
        runBlocking {
            context.settingsStore.edit {
                it[Keys.LAST_SOURCE] = ""
                it[Keys.LAST_OUTPUT] = ""
                it[Keys.LAST_STATS] = ""
            }
        }
    }

        fun saveLastTranslationBlocking(source: String, output: String, stats: String) {
        runBlocking {
            context.settingsStore.edit {
                it[Keys.LAST_SOURCE] = source
                it[Keys.LAST_OUTPUT] = output
                it[Keys.LAST_STATS] = stats
            }
        }
    }
}
