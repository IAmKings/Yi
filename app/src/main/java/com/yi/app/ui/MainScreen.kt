package com.yi.app.ui

import com.yi.app.download.YiModel
import com.yi.app.download.defaultSharedPath
import com.yi.app.download.suggestedPickerStartUri
import io.github.releasekite.ReleaseKite
import io.github.releasekite.compose.ReleaseKiteUpdateRow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yi.app.engine.Languages
import com.yi.app.settings.AppSettings

fun formatBytes(b: Long): String = when {
    b >= (1L shl 30) -> "%.2f GB".format(b / 1073741824.0)
    b >= (1L shl 20) -> "%.1f MB".format(b / 1048576.0)
    b >= 1024 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}

@Composable
fun MainScreen(vm: TranslationViewModel, initialSource: String? = null) {
    // 同一个 SAF 选择器有两个用途：导入侧载权重、选共享目录。用这个标记分流。
    var pickerTarget by remember { mutableStateOf("sideload") }
    val dirPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (pickerTarget == "storage") {
            if (uri != null) {
                vm.onStorageDirPicked(uri)
            } else {
                // 用户取消：退回应用内部，别停在"标签说共享、实际存私有"的状态。
                vm.onStoragePickCancelled()
            }
        } else {
            uri?.let(vm::onDirectoryPicked)
        }
    }
    val onPickModelDirectory = { pickerTarget = "sideload"; dirPicker.launch(null) }
    // 选共享目录：已有可用授权就直接切；没有就先弹选择器，默认停在「文档」。
    val onPickStorageDirectory = {
        pickerTarget = "storage"
        // 起点优先用上次选过的目录，没有才落到默认位置 Documents/ModelLibrary。
        dirPicker.launch(suggestedPickerStartUri(vm.settingsFlow.value.sharedTreeUri))
    }

    val engineState by vm.engineState.collectAsState()
    val transState by vm.transState.collectAsState()
    val settings by vm.settingsFlow.collectAsState()

    val restoredSrc by vm.restoredSource.collectAsState()

    // 模型库需要用户点头时（目录里有陌生内容 / 库身份变了）在这里问一次。
    val libraryConfirm by vm.libraryConfirm.collectAsState()
    libraryConfirm?.let { pending ->
        val identityChanged = pending is com.modelshelf.sdk.LibraryConfirmation.IdentityChanged
        androidx.compose.ui.window.Dialog(onDismissRequest = { vm.answerLibraryConfirm(false) }) {
            Card {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        if (identityChanged) "模型库身份已变化" else "目录里有其他内容",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (identityChanged) {
                            "这个目录里的模型库与上次记录的不一致（可能是目录被替换）。" +
                                "继续会以当前目录为准，已安装的模型需要重新下载。"
                        } else {
                            "选中的目录里已经有不属于模型库的文件。继续会在这个目录里建立模型库，现有文件不会被删除。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(modifier = Modifier.padding(top = 16.dp)) {
                        TextButton(onClick = { vm.answerLibraryConfirm(false) }) { Text("取消") }
                        Button(
                            onClick = { vm.answerLibraryConfirm(true) },
                            modifier = Modifier.padding(start = 8.dp),
                        ) { Text("继续") }
                    }
                }
            }
        }
    }
    var drawnInit = remember { if (initialSource.isNullOrBlank() && restoredSrc?.isBlank() == false) restoredSrc else null }
    var source by rememberSaveable { mutableStateOf(initialSource.orEmpty().ifBlank { drawnInit.orEmpty() }) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                vm.persistSession(source)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // Debounced persistence: any source change mirrors the flash-even-before-stop view of the session
    androidx.compose.runtime.LaunchedEffect(source) {
        kotlinx.coroutines.delay(300)
        if (source.isBlank() && transState is TranslationUiState.Idle) return@LaunchedEffect
        vm.persistSession(source)
    }

    var sourceLangOpen by remember { mutableStateOf(false) }
    var targetLangOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }

    // 「所有文件访问权限」只能由用户在系统设置里给，所以每次回到前台重查一次。
    var allFilesGranted by remember { mutableStateOf(vm.allFilesAccessGranted()) }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val permObs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                allFilesGranted = vm.allFilesAccessGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(permObs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(permObs) }
    }
    val appCtx = androidx.compose.ui.platform.LocalContext.current

    Column(
        modifier = Modifier.fillMaxSize().systemBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("譯", style = MaterialTheme.typography.headlineSmall)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(color = MaterialTheme.colorScheme.primary)
                    .clickable { settingsOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                Text("⚙", color = MaterialTheme.colorScheme.onPrimary,
                     style = MaterialTheme.typography.titleMedium)
            }
        }

        // --- Engine / model state card ---
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (val s = engineState) {
                    is EngineUiState.NoModel -> {
                        Text("模型未安装 — Hy-MT2-1.8B (1.25bit, 440MB)")
                        if (vm.hasSavedDir()) {
                            Text(
                                "已选目录：${vm.savedDirSummary()}\n未在该目录找到可用 .gguf，只能去下载",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            Text(
                                "优先从本机目录加载模型（离线）；目录里没有 .gguf 时才需要下载",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(onClick = onPickModelDirectory) { Text("从目录选择模型…") }
                        OutlinedButton(
                            onClick = vm::download,
                            enabled = !vm.hasSavedDir(),
                        ) { Text("没有模型？去下载 440MB") }
                        TextButton(onClick = { dirPicker.launch(null) }) { Text("查看/更改已选目录") }
                    }
                    is EngineUiState.Importing -> {
                        Text(s.message)
                        CircularProgressIndicator(Modifier.size(24.dp))
                    }
                    is EngineUiState.Downloading -> {
                        Text("下载中 ${formatBytes(s.bytesDone)} / ${formatBytes(s.bytesTotal)}")
                        LinearProgressIndicator(
                            progress = { s.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is EngineUiState.DownloadFailed -> {
                        Text("下载失败：${s.message}")
                        TextButton(onClick = vm::download) { Text("重试") }
                    }
                    is EngineUiState.Loading -> {
                        Text("加载模型… ${(s.progress * 100).toInt()}%")
                        LinearProgressIndicator(
                            progress = { s.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is EngineUiState.Ready -> {
                        Text("就绪 · 后端：${s.backend}")
                        Text(
                            "Hy-MT2-1.8B · CPU · ${settings.contextSize} ctx",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { dirPicker.launch(null) }) { Text("从目录重新加载") }
                    }
                    is EngineUiState.LoadFailed -> {
                        Text("加载失败：${s.message}")
                        if (vm.hasSavedDir()) {
                            TextButton(onClick = onPickModelDirectory) { Text("重新选择目录") }
                        }
                        TextButton(onClick = { vm.tryLoad() }) { Text("重试") }
                    }
                }
            }
        }

        TextButton(onClick = { historyOpen = true }) { Text("历史") }

        // --- language pair: two independent pickers, same-language pairs labelled but blocked ---
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { targetLangOpen = false; sourceLangOpen = true },
            ) {
                Column {
            Text(
                if (settings.sourceLang == vm.AUTO_SOURCE) "源：自动"
                else "源：" + (Languages.ALL.firstOrNull { it.code == settings.sourceLang }?.display ?: settings.sourceLang)
            )
            if (settings.sourceLang == vm.AUTO_SOURCE && source.isNotBlank()) {
                Text(
                    "识别为：" + com.yi.app.engine.Languages.detectSource(source).display,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
            }
            IconButton(onClick = vm::swapLanguages, enabled = settings.sourceLang != vm.AUTO_SOURCE) {
                Text("⇄")
            }
            OutlinedButton(onClick = { sourceLangOpen = false; targetLangOpen = true }) {
                Text("目标：${Languages.ALL.firstOrNull { it.code == settings.targetLang }?.display ?: settings.targetLang}")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DropdownMenu(expanded = sourceLangOpen, onDismissRequest = { sourceLangOpen = false }) {
                DropdownMenuItem(
                    text = { Column(Modifier.padding(vertical = 2.dp)) {
                        Text("自动检测")
                        Text("Auto detect", style = MaterialTheme.typography.labelSmall,
                             color = MaterialTheme.colorScheme.outline)
                    } },
                    enabled = true,
                    onClick = {
                        vm.setSourceLang(com.yi.app.engine.Languages.ALL.first().copy(code = vm.AUTO_SOURCE, display = "自动检测"))
                        sourceLangOpen = false
                    },
                )
                Languages.ALL.filter { it.code != settings.targetLang }.forEach { lang ->
                    DropdownMenuItem(
                        text = {
                            Column(Modifier.padding(vertical = 2.dp)) {
                                Text(lang.display)
                                Text(lang.code, style = MaterialTheme.typography.labelSmall,
                                     color = MaterialTheme.colorScheme.outline)
                            }
                        },
                        enabled = lang.code != settings.targetLang,
                        onClick = {
                            vm.setSourceLang(lang)
                            sourceLangOpen = false
                        },
                    )
                }
            }
            DropdownMenu(expanded = targetLangOpen, onDismissRequest = { targetLangOpen = false }) {
                Languages.ALL.filter { it.code != settings.sourceLang || settings.sourceLang == vm.AUTO_SOURCE }.forEach { lang ->
                    DropdownMenuItem(
                        text = {
                            Column(Modifier.padding(vertical = 4.dp)) {
                                Text(lang.display)
                                Text(lang.code, style = MaterialTheme.typography.labelSmall,
                                     color = MaterialTheme.colorScheme.outline)
                            }
                        },
                        enabled = lang.code != settings.sourceLang,
                        onClick = {
                            vm.setTargetLang(lang)
                            targetLangOpen = false
                        },
                    )
                }
            }
        }

        // --- source input (inline ✕ clears the field, appears only when empty-not) ---
        OutlinedTextField(
            value = source,
            onValueChange = {
                vm.onSourceChanged(it)
                source = it
            },
            modifier = Modifier.fillMaxWidth().weight(0.35f),
            placeholder = { Text("输入要翻译的文本…") },
            trailingIcon = {
                if (source.isNotBlank()) {
                    IconButton(onClick = {
                        vm.cancelTranslation()
                        vm.clearSession()
                        source = ""
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Clear,
                            contentDescription = "全部清除",
                            tint = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            },
        )

        // --- output / status ---
        Card(modifier = Modifier.fillMaxWidth().weight(0.5f)) {
            Column(
                Modifier.padding(12.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (val t = transState) {
                    is TranslationUiState.Idle -> Text("译文将显示在这里", color = MaterialTheme.colorScheme.outline)
                    is TranslationUiState.Streaming -> Text(t.text)
                    is TranslationUiState.Done -> {
                        Text(t.text)
                        HorizontalDivider()
                        Text(
                            "${t.tokPerSec} tok/s" + if (t.truncated) " · 已截断" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    is TranslationUiState.Failed -> Text("失败：${t.message}", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // --- actions ---
        when (val st = engineState) {
            is EngineUiState.Ready -> {
                when (val t = transState) {
                    is TranslationUiState.Streaming -> OutlinedButton(onClick = vm::cancelTranslation) {
                        Text("停止")
                    }
                    else -> ExtendedFloatingActionButton(onClick = {
                        vm.translateAutoDetect(source, settings.sourceLang, settings.targetLang)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("翻译 → ${settings.targetLang}")
                    }
                }
            }
            else -> {}
        }
    }
    if (historyOpen) {
        val recs by vm.history.collectAsState(initial = emptyList())
        androidx.compose.ui.window.Dialog(onDismissRequest = { historyOpen = false }) {
            Card(Modifier.fillMaxWidth().padding(8.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Text("历史", style = MaterialTheme.typography.titleMedium)
                        Row {
                            TextButton(onClick = vm::clearHistory) { Text("清空") }
                            TextButton(onClick = { historyOpen = false }) { Text("完成") }
                        }
                    }
                    if (recs.isEmpty()) Text("暂无记录", style = MaterialTheme.typography.bodySmall)
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        recs.take(50).forEach { r ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "${r.sourceLang} ⇢ ${r.targetLang} · " +
                                            java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                                               .format(java.util.Date(r.createdAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline,
                                    )
                                    Text(r.sourceText, maxLines = 2)
                                    Text(r.outputText, maxLines = 2,
                                         color = MaterialTheme.colorScheme.primary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = {
                                            historyOpen = false
                                            vm.onSourceChanged(r.sourceText)
                                            source = r.sourceText
                                        }) { Text("填入") }
                                        TextButton(onClick = { vm.deleteHistory(r) }) { Text("删除") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (settingsOpen) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { settingsOpen = false }) {
            Card(Modifier.fillMaxWidth().padding(8.dp)) {
                Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Text("设置", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { settingsOpen = false }) { Text("完成") }
                    }
                    if (engineState !is EngineUiState.Ready) {
                        Text("模型未就绪，采样类设置将在就绪时生效。", style = MaterialTheme.typography.bodySmall)
                    }

                    HorizontalDivider()
                    Text("模型库", style = MaterialTheme.typography.labelMedium)
                    val modelBytes = androidx.compose.runtime.remember(engineState) { vm.installedModelBytes() }
                    Text(
                        if (modelBytes != null) {
                            "已安装 ${YiModel.ENTRY} · ${formatBytes(modelBytes)}"
                        } else {
                            "未通过模型库安装（当前可能用的是目录导入的权重）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.download() }) { Text("下载/校验") }
                        OutlinedButton(onClick = { vm.deleteModel() }) { Text("删除模型") }
                    }

                    HorizontalDivider()
                    Text("模型存放位置", style = MaterialTheme.typography.labelMedium)
                    val mode = settings.storageMode
                    val pickedMode = mode == AppSettings.STORAGE_SHARED
                    val defaultMode = mode == AppSettings.STORAGE_SHARED_DEFAULT
                    // 上次选的目录还在、授权也还活着才能直接复用，否则重新弹选择器。
                    val canReusePicked = settings.sharedTreeUri.isNotBlank() &&
                        vm.hasSharedGrant(settings.sharedTreeUri)
                    val onSelectPicked = {
                        if (canReusePicked) vm.setStorageMode(AppSettings.STORAGE_SHARED)
                        else onPickStorageDirectory()
                    }
                    val onGrant: () -> Unit = {
                        val pkg = android.net.Uri.parse("package:" + appCtx.packageName)
                        val jump = android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            pkg,
                        )
                        runCatching { appCtx.startActivity(jump) }.onFailure {
                            // 少数 ROM 没有按包名的入口，退回总列表。
                            runCatching {
                                appCtx.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION,
                                    ),
                                )
                            }
                        }
                    }

                    StorageOptionRow(
                        selected = mode == AppSettings.STORAGE_PRIVATE,
                        title = "应用内部",
                        subtitle = "默认位置，卸载即清理",
                        onSelect = { vm.setStorageMode(AppSettings.STORAGE_PRIVATE) },
                    )
                    StorageOptionRow(
                        selected = defaultMode,
                        title = "共享目录 · 默认位置",
                        subtitle = if (allFilesGranted) {
                            defaultSharedPath()
                        } else {
                            "Documents/ModelLibrary · 需要「所有文件访问权限」"
                        },
                        onSelect = { vm.setStorageMode(AppSettings.STORAGE_SHARED_DEFAULT) },
                    )
                    StorageOptionRow(
                        selected = pickedMode,
                        title = "共享目录 · 自选文件夹",
                        subtitle = when {
                            settings.sharedTreeUri.isBlank() -> "还没有选择文件夹"
                            settings.sharedTreeLabel.isNotBlank() -> "目录：${settings.sharedTreeLabel}"
                            else -> "目录：已选择"
                        },
                        onSelect = onSelectPicked,
                    )

                    if (pickedMode) {
                        OutlinedButton(onClick = { onPickStorageDirectory() }) {
                            Text(if (settings.sharedTreeUri.isBlank()) "选择文件夹" else "更换文件夹")
                        }
                    }
                    if (AppSettings.isSharedMode(mode)) {
                        if (!allFilesGranted) {
                            Button(onClick = onGrant) { Text("去授权") }
                            Text(
                                "两种共享位置都需要「所有文件访问权限」：ModelShelf 要靠它把目录还原成" +
                                    "真实路径，否则只能拿到 /proc/self/fd/N，权重读不出来。",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            Text(
                                "已授权：模型直接从共享目录读取，不额外占用应用空间。",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text(
                            "换位置后已装的模型不会自动搬过去，需要在新位置重新下载。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    HorizontalDivider()
                    Text("应用更新", style = MaterialTheme.typography.labelMedium)
                    ReleaseKiteUpdateRow(manager = ReleaseKite.manager)

                    Text("temperature 采样温度 = %.2f（越低越确定）".format(settings.temperature))
                    androidx.compose.material3.Slider(
                        value = settings.temperature,
                        onValueChange = vm::setTemperature,
                        valueRange = 0f..1f,
                    )

                    Text("max tokens(输出上限) = ${settings.maxTokens}")
                    androidx.compose.material3.Slider(
                        value = settings.maxTokens.toFloat(),
                        onValueChange = { vm.setMaxTokens(it.toInt().coerceAtLeast(64)) },
                        valueRange = 64f..4096f,
                        steps = 10, // step amounts become 64..4096 roughly
                    )

                    Text("上下文长度 ctx = ${settings.contextSize}（需要重新加载，会清空当前译文）")
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(2048 to "2k", 4096 to "4k", 8192 to "8k", 16384 to "16k").forEach { (c, label) ->
                            if (settings.contextSize == c) {
                                Button(
                                    onClick = {},               // already selected
                                    modifier = Modifier.weight(1f),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                ) { Text(label, maxLines = 1) }
                            } else {
                                OutlinedButton(
                                    onClick = { vm.setContextSize(c) },
                                    modifier = Modifier.weight(1f),
                                    enabled = true,
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                ) { Text(label, maxLines = 1) }
                            }
                        }
                    }
                    Text("下载源优先顺序", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            AppSettings.HOST_MODELSCOPE to "国内优先",
                            AppSettings.HOST_HUGGINGFACE to "国外优先",
                        ).forEach { (h, label) ->
                            if (settings.downloadHost == h) {
                                Button(onClick = {}) { Text(label) }
                            } else {
                                OutlinedButton(onClick = { vm.setDownloadHost(h) }) { Text(label) }
                            }
                        }
                    }
                    Text(
                        "只决定候选地址的先后：首选源不可用时会自动换下一个，" +
                            "所以它影响速度，不影响能否下载。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "模型按清单下载到所选位置，整包 SHA-256 校验通过后即可完全离线使用。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/** 存储位置的一行：单选点 + 标题 + 副标题（副标题可省）。 */
@Composable
private fun StorageOptionRow(
    selected: Boolean,
    title: String,
    subtitle: String? = null,
    onSelect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onSelect() },
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = onSelect)
        Column(Modifier.padding(start = 2.dp)) {
            Text(title, style = MaterialTheme.typography.bodySmall)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
