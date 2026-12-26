package com.yi.app.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 覆盖 `resolveModelPath()` 的五个兜底分支。
 *
 * 这些分支是"模型明明装了却说没有模型"的发生地：以前它们长在 ViewModel 里，
 * 拿不到测试，只能靠真机逐条试。现在逻辑抽成纯函数，用真实临时文件验证。
 */
class ModelPathResolverTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val modelBytes = 461_860_960L

    private fun named(path: String): File = File(path)

    // ---- 分支 1：已加载的路径优先 ----

    @Test
    fun `activeModelPath wins over everything`() {
        val spec = tmp.newFile("spec.gguf").apply { writeBytes(ByteArray(16)) }
        val imported = tmp.newFolder("imported")
        File(imported, "sideload.gguf").writeBytes(ByteArray(2_000_000))

        val resolved = ModelPathResolver.resolve(
            activeModelPath = "/already/loaded.gguf",
            shelfPath = "/shelf/model.gguf",
            specFile = spec,
            specSizeBytes = 16,
            importedDir = imported,
        )

        assertEquals("/already/loaded.gguf", resolved)
    }

    // ---- 分支 2：ModelShelf 库里的权重 ----

    @Test
    fun `shelfPath wins when nothing is loaded yet`() {
        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = "/shelf/model.gguf",
            specFile = null,
            specSizeBytes = modelBytes,
            importedDir = null,
        )

        assertEquals("/shelf/model.gguf", resolved)
    }

    // ---- 分支 3：spec 位置且长度正好 ----

    @Test
    fun `spec file with exact size is used`() {
        val spec = tmp.newFile("Hy-MT3.gguf").apply { writeBytes(ByteArray(4096)) }

        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = spec,
            specSizeBytes = 4096,
            importedDir = null,
        )

        assertEquals(spec.absolutePath, resolved)
    }

    // ---- 分支 4：目录侧载（取最大）----

    @Test
    fun `largest sideloaded gguf is used when spec is absent`() {
        val imported = tmp.newFolder("imported")
        File(imported, "small.gguf").writeBytes(ByteArray(1_500_000))
        File(imported, "big.gguf").writeBytes(ByteArray(3_000_000))

        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = null,
            specSizeBytes = modelBytes,
            importedDir = imported,
        )

        assertEquals(File(imported, "big.gguf").absolutePath, resolved)
    }

    // ---- 分支 3 与 4 的顺序：长度不符时让位给侧载 ----

    @Test
    fun `spec file with wrong size yields to sideload`() {
        val spec = tmp.newFile("spec.gguf").apply { writeBytes(ByteArray(16)) }
        val imported = tmp.newFolder("imported")
        val sideload = File(imported, "real.gguf").apply { writeBytes(ByteArray(2_000_000)) }

        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = spec,
            specSizeBytes = modelBytes,
            importedDir = imported,
        )

        assertEquals(sideload.absolutePath, resolved)
    }

    // ---- 分支 5：spec 长度不对也兜底用 ----

    @Test
    fun `spec file with wrong size is still returned as last resort`() {
        val spec = tmp.newFile("spec.gguf").apply { writeBytes(ByteArray(16)) }

        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = spec,
            specSizeBytes = modelBytes,
            importedDir = null,
        )

        assertEquals(spec.absolutePath, resolved)
    }

    // ---- 全空 ----

    @Test
    fun `returns null when nothing is available`() {
        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = null,
            specSizeBytes = modelBytes,
            importedDir = null,
        )

        assertNull(resolved)
    }

    @Test
    fun `missing spec file is not treated as a candidate`() {
        val ghost = named("/nonexistent/spec.gguf")

        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = ghost,
            specSizeBytes = modelBytes,
            importedDir = null,
        )

        assertNull(resolved)
    }

    // ---- 侧载的过滤规则 ----

    @Test
    fun `sideload below the minimum size is ignored`() {
        val imported = tmp.newFolder("imported")
        File(imported, "truncated.gguf").writeBytes(ByteArray(999_999))

        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = null,
            specSizeBytes = modelBytes,
            importedDir = imported,
        )

        assertNull(resolved)
    }

    @Test
    fun `non gguf files are ignored`() {
        val imported = tmp.newFolder("imported")
        File(imported, "model.bin").writeBytes(ByteArray(4_000_000))
        File(imported, "README.md").writeText("nope")

        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = null,
            specSizeBytes = modelBytes,
            importedDir = imported,
        )

        assertNull(resolved)
    }

    @Test
    fun `gguf extension is matched case insensitively`() {
        val imported = tmp.newFolder("imported")
        val upper = File(imported, "MODEL.GGUF").apply { writeBytes(ByteArray(2_000_000)) }

        val resolved = ModelPathResolver.resolve(
            activeModelPath = null,
            shelfPath = null,
            specFile = null,
            specSizeBytes = modelBytes,
            importedDir = imported,
        )

        assertEquals(upper.absolutePath, resolved)
    }
}
