package com.yi.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yi.app.download.ModelShelfInstaller
import com.yi.app.download.hasPersistedGrant
import com.yi.app.download.YiModel
import com.yi.app.download.LocalModelSource
import com.yi.app.download.InstalledModel
import com.yi.app.download.ModelPathResolver
import com.yi.app.download.ModelRepository
import com.yi.app.download.Models
import com.yi.app.download.ModelSpec
import com.yi.app.engine.Languages
import com.yi.app.engine.TranslationEngine
import com.yi.app.engine.TranslationEvent
import com.yi.app.settings.AppSettings
import com.yi.app.settings.SettingsRepository
import com.modelshelf.core.StorageSelection
import com.modelshelf.sdk.LibraryConfirmation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface EngineUiState {
    data object NoModel : EngineUiState
    data class Downloading(val progress: Float, val bytesDone: Long, val bytesTotal: Long) : EngineUiState
    data class DownloadFailed(val message: String) : EngineUiState
    data class Importing(val message: String) : EngineUiState
    data class Loading(val progress: Float) : EngineUiState
    data class Ready(val backend: String) : EngineUiState
    data class LoadFailed(val message: String) : EngineUiState
}

sealed interface TranslationUiState {
    data object Idle : TranslationUiState
    data class Streaming(val text: String) : TranslationUiState
    data class Done(val text: String, val tokPerSec: Long, val truncated: Boolean) : TranslationUiState
    data class Failed(val message: String) : TranslationUiState
}

class TranslationViewModel(
    private val appContext: android.content.Context,
    private val engine: TranslationEngine,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val historyStore: com.yi.app.history.HistoryStore? = null,
) : ViewModel() {

    val spec: ModelSpec = Models.HY_MT2_1_8B_1_25BIT
    /** 临时排查：设为 true 强制贪心（temp=0）以隔离采样噪声。 */
    private val DEBUG_GREEDY = false
    private fun debugTemp(): Float = if (DEBUG_GREEDY) 0f else settingsFlow.value.temperature

    private val _engineState = MutableStateFlow<EngineUiState>(EngineUiState.NoModel)
    val engineState: StateFlow<EngineUiState> = _engineState.asStateFlow()

    private val _transState = MutableStateFlow<TranslationUiState>(restoreTransState())
    val transState: StateFlow<TranslationUiState> = _transState.asStateFlow()

    /** The source text that produced the last restored translation. */
    val restoredSource = MutableStateFlow<String?>(null)
    private var lastSource: String? = null
    /** Sentinel value kept in DataStore for the 自动 (auto-detect) source option. */
    val AUTO_SOURCE = "auto"

    /** Swap source and target language codes in one atom-like call. */
    fun setTemperature(v: Float) = viewModelScope.launch { settings.setTemperature(v) }
    fun setMaxTokens(v: Int) = viewModelScope.launch { settings.setMaxTokens(v) }
    /** 换首选下载源：DataStore 存一份，安装器立刻换清单 URL。 */
    fun setDownloadHost(v: String) = viewModelScope.launch {
        settings.setDownloadHost(v)
        installer.setDownloadHost(v)
    }

    /** Reload the loaded model at the new context size when user changes ctx. */
    fun setContextSize(sz: Int) = viewModelScope.launch {
        settings.setContextSize(sz)
        if (loaded) {
            engine.unload()
            loaded = false
            tryLoad()  // reload from resolved path with new context size setting
        }
    }

    fun swapLanguages() = viewModelScope.launch {
        val s = settingsFlow.value.sourceLang
        val t = settingsFlow.value.targetLang
        settings.setSourceLang(t)
        settings.setTargetLang(s)
        if (_transState.value is TranslationUiState.Done) _transState.value = TranslationUiState.Idle
    }
    /** Restore the previous session's translation across process death (DataStore-backed). */
    init {
        val (snapshotSource, snapshotText, _) = settings.lastTranslationBlocking()
        restoredSource.value = snapshotSource.ifBlank { null }
        if (snapshotText.isNotBlank()) lastSource = snapshotSource
    }

    private fun restoreTransState(): TranslationUiState {
        val (_, text, stats) = settings.lastTranslationBlocking()
        if (text.isBlank()) return TranslationUiState.Idle
        val tokens = stats.substringBefore(':').toLongOrNull() ?: 0L
        val truncated = stats.substringAfter(':') == "1"
        return TranslationUiState.Done(text, tokens, truncated)
    }
    
    companion object {
        private const val KEY_LAST_SOURCE = "last_source"
        private const val KEY_LAST_OUTPUT = "last_output"
        private const val KEY_LAST_STATS = "last_stats"
    }
    


    val installed = models.installed

    val settingsFlow: StateFlow<AppSettings> = settings.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private var translateJob: Job? = null
    private var loaded = false
    private val local = LocalModelSource(appContext)
    private val installer = ModelShelfInstaller(appContext)
    @Volatile private var activeModelPath: String? = null

    /** 存储位置定下来之前不碰模型库；冷启动的两条探测都在等它。 */
    private val selectionApplied = CompletableDeferred<Unit>()
    @Volatile private var appliedTarget: com.yi.app.download.StoreTarget? = null

    /**
     * 模型库需要用户点头时（目录里有陌生内容 / 库身份变了）把请求抛给 UI，
     * 等用户回答后由 [answerLibraryConfirm] 唤醒。
     */
    private val confirmGate = com.yi.app.download.LibraryConfirmationGate()
    val libraryConfirm: StateFlow<LibraryConfirmation?> = confirmGate.pending

    fun answerLibraryConfirm(accepted: Boolean) = confirmGate.answer(accepted)

    /**
     * 把设置里的存储位置应用到 installer。真的变了才返回 true。
     *
     * 共享目录有两条路：选过目录走 SharedTree，没选过走 ModelShelf 的默认位置
     * `Documents/ModelLibrary`（全盘权限下直接给绝对路径）。
     */
    private fun applyStorageSelection(s: AppSettings, force: Boolean = false): Boolean {
        val next = com.yi.app.download.storeTargetOf(s.storageMode, s.sharedTreeUri)
        if (!force && next == appliedTarget) return false
        appliedTarget = next
        installer.applySelection(next, force)
        return true
    }

    /**
     * 目标模式有没有**能打开**的前提数据。
     *
     * 只管数据完整性，不管权限：自选目录必须有 URI 且授权还在；默认位置没有任何
     * 用户数据可缺，权限问题由设置页的「去授权」提示和加载失败信息来暴露，不在这里
     * 静默拒绝 —— 静默拒绝会让按钮看起来失灵。
     */
    private fun canUseMode(mode: String, s: AppSettings): Boolean = when (mode) {
        AppSettings.STORAGE_SHARED ->
            s.sharedTreeUri.isNotBlank() && hasSharedGrant(s.sharedTreeUri)
        else -> true
    }

    /** 换了存放位置：旧库实例绑在旧目录上，模型也得重新解析。 */
    private fun onStorageSelectionChanged() {
        viewModelScope.launch {
            engine.unload()
            loaded = false
            activeModelPath = null
            val existing = withContext(Dispatchers.IO) {
                runCatching { installer.installedPath() }.getOrNull()
            }
            if (existing != null) tryLoad() else _engineState.value = EngineUiState.NoModel
        }
    }

    /** 共享目录想零拷贝，必须先拿到「所有文件访问权限」。 */
    fun allFilesAccessGranted(): Boolean = installer.sharedZeroCopyReady()

    /**
     * 这个 treeUri 的持久授权还在不在。卸载重装、系统设置里撤销、从备份恢复之后，
     * DataStore 里记的 URI 还在但授权已经没了。
     */
    fun hasSharedGrant(treeUri: String): Boolean =
        treeUri.isNotBlank() && hasPersistedGrant(appContext.contentResolver, treeUri)

    /**
     * 切到共享目录前必须先有可用授权 —— 没有就让调用方先去弹选择器，不能先切过去
     * 再退回私有目录，那等于 UI 说共享、实际存私有。
     */
    fun setStorageMode(mode: String) {
        if (AppSettings.isSharedMode(mode)) {
            // 目标模式要用的数据可能和当前模式不一样（比如从默认位置切到自选目录），
            // 所以按目标模式本身判断。
            val s = settingsFlow.value.copy(storageMode = mode)
            if (!canUseMode(mode, s)) {
                android.util.Log.i("YiModel", "拒绝切到 $mode：缺少可用的目录授权（uri=${s.sharedTreeUri}）")
                return
            }
        }
        viewModelScope.launch { settings.setStorageMode(mode) }
    }

    /** 目录选择被取消：退回应用内部，别让 UI 停在"共享目录但实际私有"的假状态。 */
    fun onStoragePickCancelled() {
        val s = settingsFlow.value
        // 已经有了可用位置（选过目录，或有全盘权限走默认路径）时，取消只是"不换"，
        // 不该把现有选择丢掉。
        if (AppSettings.isSharedMode(s.storageMode) && canUseMode(s.storageMode, s)) return
        if (s.storageMode != AppSettings.STORAGE_PRIVATE) {
            android.util.Log.i("YiModel", "取消选择目录，退回应用内部")
            viewModelScope.launch { settings.setStorageMode(AppSettings.STORAGE_PRIVATE) }
        }
    }

    /**
     * 用户选好共享目录。
     *
     * 持久化授权必须在这里做：SAF 的临时授权只活到进程结束，等下次启动再让
     * ModelShelf 去 take 就已经没有权限可拿了。ModelShelf 打开时也会 take 一次，
     * 那时是幂等的。
     */
    fun onStorageDirPicked(uri: android.net.Uri) {
        viewModelScope.launch {
            // ModelShelf 筛选已持久化的授权时要求 isWritePermission()，只申请读会被判成「授权失效」。
            // 文档选择器给的是读写，所以优先读+写；万一只给了读，退回到只读。
            val both = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(uri, both)
            }.recoverCatching {
                android.util.Log.w("YiModel", "读写授权失败，退回只读", it)
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }.onFailure { android.util.Log.w("YiModel", "takePersistableUriPermission 失败", it) }

            val label = withContext(Dispatchers.IO) {
                runCatching {
                    androidx.documentfile.provider.DocumentFile.fromTreeUri(appContext, uri)?.name
                }.getOrNull()
            } ?: uri.lastPathSegment.orEmpty()

            settings.setSharedTree(uri.toString(), label)
            settings.setStorageMode(AppSettings.STORAGE_SHARED)

            // 重选同一个目录时 StorageSelection 不变、DataStore 也不会发新值，
            // 但刚拿到的授权位可能刚从只读升成读写 —— 强制重建库实例再重新解析模型。
            applyStorageSelection(settings.settings.first(), force = true)
            onStorageSelectionChanged()
        }
    }

    /** 确保模型库已打开；需要确认时走 UI。返回 null 表示用户拒绝或库不可用。 */
    private suspend fun openLibrary(): com.modelshelf.sdk.ModelLibrary? =
        installer.open { confirmGate.await(it) }

    init {
        observeDownloadProgress()
        // 存储位置先定下来。放在最前面是必要的：下面两条冷启动探测都会经
        // `installedPath()` 打开模型库，位置没定就会按默认私有目录白开一次，
        // 用户设成共享目录后还得关掉重开。
        viewModelScope.launch {
            var firstEmission = true
            settings.settings.collect { s ->
                installer.setDownloadHost(s.downloadHost)
                // 卸载重装 / 系统设置里撤销 / 从备份恢复之后，URI 还在但授权没了。
                // 这种时候必须退回应用内部，否则 UI 说共享、实际存私有。
                if (s.storageMode == AppSettings.STORAGE_SHARED && !canUseMode(s.storageMode, s)) {
                    android.util.Log.i("YiModel", "共享目录授权已失效，退回应用内部")
                    if (firstEmission) {
                        firstEmission = false
                        selectionApplied.complete(Unit)
                    }
                    settings.setStorageMode(AppSettings.STORAGE_PRIVATE)
                    return@collect
                }
                if (applyStorageSelection(s)) {
                    if (firstEmission) selectionApplied.complete(Unit) else onStorageSelectionChanged()
                }
                firstEmission = false
            }
        }
        // Cold start priority: (1) app-storage verified model → load immediately;
        // (2) saved directory → re-import from it; (3) nothing → stay NoModel
        // (the UI shows directory-pick first, download second).
        viewModelScope.launch {
            selectionApplied.await()
            installed.collect { list ->
                val mine = list.firstOrNull { it.id == spec.id }
                when {
                    mine != null && !loaded -> tryLoad()
                    mine == null && loaded -> unload()
                }
            }
        }
        // 冷启动兜底：上面那条 collect 只认 DataStore 的 legacy installed 列表，而
        // ModelShelf 安装的权重登记在它自己的库里、目录侧载的 gguf 两边都不登记。
        // 不在这里主动探一次，下载或侧载成功之后重启仍会显示"模型未安装"。
        viewModelScope.launch {
            selectionApplied.await()
            if (loaded) return@launch
            val viaShelf = withContext(Dispatchers.IO) {
                runCatching { installer.installedPath() }.getOrNull()
            }
            if (viaShelf != null) {
                tryLoad()
                return@launch
            }
            val sideloaded = withContext(Dispatchers.IO) {
                java.io.File(appContext.filesDir, "models/imported")
                    .listFiles { f -> f.name.endsWith(".gguf", ignoreCase = true) }
                    ?.any { it.length() > 1_000_000L } == true
            }
            if (sideloaded) tryLoad()
        }
    }

    @Volatile var pendingSource: String? = null

    fun hasSavedDir(): Boolean = local.savedDirUri() != null

    fun consumePendingSource(): String? {
        val v = pendingSource
        pendingSource = null
        return v
    }

    fun savedDirSummary(): String {
        val uri = local.savedDirUri()?.lastPathSegment ?: return "未选择"
        return java.net.URLDecoder.decode(uri, "UTF-8")
    }

    fun pickModelDirectory() {
        _engineState.value = EngineUiState.Importing("等待选择目录…")
    }

    /** Called from the UI when the SAF tree picker returns a directory. */
    fun onDirectoryPicked(uri: android.net.Uri) {
        local.saveDir(uri)
        viewModelScope.launch {
            _engineState.value = EngineUiState.Importing("扫描目录…")
            val docs = local.listGgufs()
            when {
                docs.isEmpty() -> {
                    _engineState.value = EngineUiState.NoModel
                }
                docs.any { it.name.equals(spec.fileName, ignoreCase = true) } -> {
                    _engineState.value = EngineUiState.Importing("正在通过目录复用模型…")
                    importSpec(docs.first { it.name.equals(spec.fileName, ignoreCase = true) })
                }
                else -> {
                    _engineState.value = EngineUiState.Importing("发现 ${docs.size} 个 gguf，正在导入…")
                    importGeneric(docs.first())
                }
            }
        }
    }

    private suspend fun importSpec(doc: androidx.documentfile.provider.DocumentFile) {
        try {
            // 1) Fast path: reuse the file in place when the direct path is
            //    actually readable (scoped storage denies raw reads for
            //    non-media files like .gguf → expect EACCES on /sdcard).
            // 2) Fallback: stream-copy the SAF grant into app storage.
            var file: java.io.File? = null
            val direct = local.directPath(doc)
            if (direct != null) {
                val f = java.io.File(direct)
                try {
                    f.inputStream().use { it.readNBytes(64) } // readability probe
                    file = f
                } catch (_: Exception) {
                    // EACCES style denial → fall through to the SAF copy
                    file = null
                }
            }
            if (file == null) {
                _engineState.value = EngineUiState.Importing("正在拷贝模型到应用目录（约 440MB）…")
                file = local.copyIntoAppDir(doc, spec.fileName)
            }
            file = file!!
            if (!file.exists()) throw java.io.IOException("model file not accessible")
            if (file.length() != spec.sizeBytes) throw java.io.IOException(
                "文件大小不匹配：读取到 ${file.length()} 字节，预期 ${spec.sizeBytes}",
            )
            models.markInstalled(
                InstalledModel(
                    id = spec.id,
                    fileName = spec.fileName,
                    repo = spec.repo,
                    revision = spec.revision,
                    sizeBytes = file.length(),
                    sha256 = local.sha256File(file),
                ),
            )
        } catch (e: Exception) {
            _engineState.value = EngineUiState.LoadFailed("导入失败：${e.message}")
        }
    }

    private suspend fun importGeneric(doc: androidx.documentfile.provider.DocumentFile) {
        try {
            val name = doc.name ?: "model.gguf"
            _engineState.value = EngineUiState.Importing("正在拷贝 $name …")
            val dest = local.copyIntoAppDir(doc, name)
            tryLoad(importedPath = dest.absolutePath)
        } catch (e: Exception) {
            _engineState.value = EngineUiState.LoadFailed("导入失败：${e.message}")
        }
    }

    fun download() = viewModelScope.launch {
        if (openLibrary() == null) {
            _engineState.value = EngineUiState.DownloadFailed("模型库未就绪：需要先确认目录")
            return@launch
        }
        _engineState.value = EngineUiState.Downloading(0f, 0L, YiModel.SIZE_BYTES)
        if (com.yi.app.BuildConfig.DEBUG) {
            installer.logDiagnostics()
            installer.probeSources(listOf(
                "https://modelscope.cn/models/AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF/resolve/master/Hy-MT2-1.8B-1.25Bit.gguf",
                "https://hf-mirror.com/AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF/resolve/main/Hy-MT2-1.8B-1.25Bit.gguf",
                "https://huggingface.co/AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF/resolve/main/Hy-MT2-1.8B-1.25Bit.gguf",
                "https://gh-proxy.com/https://github.com/IAmKings/Yi/releases/download/models-v1/manifest.json",
            ))
        }
        installer.ensure { done, total ->
            _engineState.value = EngineUiState.Downloading(
                if (total > 0L) done.toFloat() / total.toFloat() else 0f,
                done,
                total,
            )
        }.onSuccess {
            dropLegacyWeights()
            activeModelPath = installer.installedPath()
            tryLoad()
        }.onFailure {
            _engineState.value = EngineUiState.DownloadFailed(
                it.message ?: it.javaClass.simpleName,
            )
        }
    }

    /**
     * v1 → v2 迁移。
     *
     * 0.1.x 把权重下载到 `filesDir/models/<id>/`，现在改用 ModelShelf 管理（文件在
     * 它自己的私有目录里）。旧文件留着就是同一台设备两份 440MB，而且
     * [resolveModelPath] 的兜底逻辑还会摸回旧文件——装好新权重就把它删掉，
     * 并清掉 DataStore 里的旧登记。
     *
     * 只删"我们自己下载的那一份"，用户通过目录导入的权重不动。
     */
    private suspend fun dropLegacyWeights() {
        runCatching {
            val legacy = models.modelFile(spec)
            if (legacy.isFile && legacy.length() > 0) {
                legacy.delete()
                legacy.parentFile?.takeIf { it.listFiles().isNullOrEmpty() }?.delete()
            }
            models.markUninstalled(spec.id)
        }
    }

    fun setSourceLang(lang: com.yi.app.engine.Languages.Lang) = viewModelScope.launch {
        settings.setSourceLang(lang.code)
        if (_transState.value is TranslationUiState.Done) _transState.value = TranslationUiState.Idle
    }

    fun setTargetLang(lang: com.yi.app.engine.Languages.Lang) = viewModelScope.launch {
        settings.setTargetLang(lang.code)
        if (_transState.value is TranslationUiState.Done) _transState.value = TranslationUiState.Idle
    }

    /** 模型库里已安装权重的字节数；没走模型库则返回 null。 */
    fun installedModelBytes(): Long? =
        installer.installedPath()?.let { path ->
            runCatching { java.io.File(path).length() }.getOrNull()
        }

    fun deleteModel() = viewModelScope.launch {
        // 先卸载：llama.cpp 还持有该文件的映射时，删了也不会立刻回收空间。
        runCatching { engine.unload() }
        loaded = false
        activeModelPath = null
        _engineState.value = EngineUiState.NoModel
        installer.delete()
    }

    private fun observeDownloadProgress() {
        // 下载进度改由 ModelShelf 的 ensure() 回调直接推给 _engineState，
        // 不再需要 WorkManager 的进度轮询。
    }

    fun tryLoad(importedPath: String? = null) = viewModelScope.launch {
        if (loaded) return@launch
        importedPath?.let { activeModelPath = it }
        _engineState.value = EngineUiState.Loading(0f)
        val path = resolveModelPath()
            ?: run {
                _engineState.value = EngineUiState.NoModel
                return@launch
            }
        try {
            val cfg = settingsFlow.value
            val result = engine.load(path, nCtx = cfg.contextSize) { p ->
                _engineState.value = EngineUiState.Loading(p)
            }
            loaded = true
            _engineState.value = EngineUiState.Ready(result.backend)
        } catch (e: Exception) {
            val raw = e.message ?: e.javaClass.simpleName
            val cfg = settingsFlow.value
            val sharedButNoPerm = AppSettings.isSharedMode(cfg.storageMode) &&
                !allFilesAccessGranted()
            _engineState.value = EngineUiState.LoadFailed(
                if (sharedButNoPerm) "共享目录加载失败，请先在设置里授予「所有文件访问权限」（$raw）" else raw,
            )
        }
    }

    /** Priority: explicit import path → verified spec file → largest imported gguf. */
    private fun resolveModelPath(): String? = ModelPathResolver.resolve(
        activeModelPath = activeModelPath,
        // ModelShelf 安装的权重优先：私有目录下是真实路径，直接交给 llama.kt。
        shelfPath = installer.installedPath(),
        specFile = models.modelFile(spec),
        specSizeBytes = spec.sizeBytes,
        importedDir = java.io.File(appContext.filesDir, "models/imported"),
    )

    /** Pairing rule: when source changes, the previous result no longer belongs to it. */
    fun onSourceChanged(text: String) {
        val last = lastSource
        if (transState.value is TranslationUiState.Done && last != null && last != text.trim()) {
            _transState.value = TranslationUiState.Idle
        }
    }

    /** UI entry point: resolve 自动 (auto-detect) sentinel before dispatching. */
    fun translateAutoDetect(source: String, sourceLang: String, targetLang: String) {
        val resolved = if (sourceLang == AUTO_SOURCE) Languages.detectSource(source).code else sourceLang
        translate(source, resolved, targetLang)
    }

    fun translate(source: String, sourceLang: String, targetLang: String) {
        if (!loaded || source.isBlank()) return
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            engine.translate(source, targetLang, maxTokens = settingsFlow.value.maxTokens,
                temperature = debugTemp())  // 临时对照：贪心解码排查采样退化
                .collect { ev ->
                    when (ev) {
                        is TranslationEvent.Started -> _transState.value = TranslationUiState.Streaming("")
                        is TranslationEvent.Token -> _transState.value = TranslationUiState.Streaming(ev.fullText)
                        is TranslationEvent.Done -> {
                            val rec = com.yi.app.history.TranslationRecord(
                                createdAt = System.currentTimeMillis(),
                                sourceLang = sourceLang,
                                targetLang = targetLang,
                                sourceText = source,
                                outputText = ev.text,
                            )
                            lastSource = source
                            lastSource = source
                            settings.saveLastTranslationBlocking(
                                source = source,
                                output = ev.text,
                                stats = ev.tokensPerSec.toString() + ":" + (if (ev.truncated) "1" else "0"),
                            )
                            _transState.value = TranslationUiState.Done(ev.text, ev.tokensPerSec, ev.truncated)
                            historyStore?.insert(rec)
                        }
                        is TranslationEvent.Error ->
                            _transState.value = TranslationUiState.Failed(ev.message)
                    }
                }
        }
    }

    fun cancelTranslation() {
        translateJob?.cancel()
        engine.interrupt()
        _transState.value = TranslationUiState.Idle
    }

    /**
     * 把当前输入与最近译文固化成"最近一次会话"快照。
     * Called on lifecycle ON_STOP (and the 任务说明 uses it as the单点 flush),
     * 空的 source 与空 transState 都视作"没有会话"，全清。
     */
    fun persistSession(source: String) {
        runCatching {
            val st = transState.value
            val (prevSrc, _, stats) = settings.lastTranslationBlocking()
            when (st) {
                is TranslationUiState.Done -> settings.saveLastTranslationBlocking(
                    source = source.ifBlank { prevSrc },
                    output = st.text,
                    stats = "" + st.tokPerSec + ":" + (if (st.truncated) "1" else "0"),
                )
                else -> if (source.isBlank()) settings.clearLastTranslationBlocking()
                        else settings.saveLastTranslationBlocking(source = source, output = "", stats = "0:0")
            }
        }
    }

    fun clearSession() {
        settings.clearLastTranslationBlocking()
        _transState.value = TranslationUiState.Idle
    }

    private fun unload() {
        viewModelScope.launch {
            engine.unload()
            loaded = false
            _engineState.value = EngineUiState.NoModel
        }
    }

    class Factory(private val appContext: android.content.Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val ctx = appContext.applicationContext
            return TranslationViewModel(
                appContext = ctx,
                engine = TranslationEngine(),
                models = ModelRepository(ctx),
                settings = SettingsRepository(ctx),
                historyStore = com.yi.app.history.HistoryStore(ctx),
            ) as T
        }
    }

    /** Live list of the last 50 entries (latest-first) plus helpers. */
    val history: kotlinx.coroutines.flow.Flow<List<com.yi.app.history.TranslationRecord>> =
        historyStore?.records ?: kotlinx.coroutines.flow.flowOf(
            emptyList<com.yi.app.history.TranslationRecord>(),
        )

    fun deleteHistory(r: com.yi.app.history.TranslationRecord) = viewModelScope.launch {
        historyStore?.delete(r)
    }

    fun clearHistory() = viewModelScope.launch { historyStore?.clear() }

    override fun onCleared() {
        installer.close()
        super.onCleared()
    }

}
