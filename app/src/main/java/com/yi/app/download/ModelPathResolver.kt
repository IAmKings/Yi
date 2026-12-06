package com.yi.app.download

import java.io.File

/**
 * 从几个可能的位置里挑一个 gguf 交给 llama.kt。
 *
 * 抽出来是为了能在纯 JVM 里测：原来这段逻辑长在 `TranslationViewModel` 里，
 * 依赖 `Context`，五个兜底分支一个都覆盖不到，而它们正是"模型明明装了却说
 * 没有模型"这类问题的发生地。
 *
 * 顺序是刻意的，不要随手调换：
 * 1. 已经加载中的路径——保持不变最省事，也避免反复触发加载；
 * 2. ModelShelf 库里的权重——私有目录下是真实路径，且它知道自己校验过；
 * 3. spec 位置且长度正好——就是我们自己下载的那份；
 * 4. 目录侧载（取最大的 gguf）——用户手动放进来的；
 * 5. spec 位置但长度不对——最后兜底，交给加载阶段去报错。
 */
internal object ModelPathResolver {

    /** 侧载权重的最小可信体积：低于这个值基本是残缺文件或占位符。 */
    const val MIN_SIDELOAD_BYTES = 1_000_000L

    fun resolve(
        activeModelPath: String?,
        shelfPath: String?,
        specFile: File?,
        specSizeBytes: Long,
        importedDir: File?,
    ): String? {
        activeModelPath?.let { return it }
        shelfPath?.let { return it }

        if (specFile != null && specFile.isFile && specFile.length() == specSizeBytes) {
            return specFile.absolutePath
        }

        largestSideload(importedDir)?.let { return it.absolutePath }

        if (specFile != null && specFile.isFile) return specFile.absolutePath
        return null
    }

    /** 目录里体积最大的 .gguf；小于 [MIN_SIDELOAD_BYTES] 的一律不认。 */
    internal fun largestSideload(importedDir: File?): File? {
        if (importedDir == null || !importedDir.isDirectory) return null
        return importedDir
            .listFiles { f -> f.isFile && f.name.endsWith(".gguf", ignoreCase = true) }
            ?.maxByOrNull { it.length() }
            ?.takeIf { it.length() >= MIN_SIDELOAD_BYTES }
    }
}
