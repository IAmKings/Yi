package com.yi.app.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「下载源优先顺序」只是换一份清单，不裁剪候选 —— 这里把映射关系钉死，
 * 免得哪天改动常量时把默认值悄悄切到国外优先。
 */
class YiModelManifestTest {

    @Test
    fun `国内优先与历史遗留值都用默认清单`() {
        assertEquals(YiModel.MANIFEST_URL, YiModel.manifestUrlFor(YiModel.HOST_MODELSCOPE))
        // 旧版本存的是镜像 host，语义已换，必须归到默认那份
        assertEquals(YiModel.MANIFEST_URL, YiModel.manifestUrlFor("hf-mirror.com"))
        assertEquals(YiModel.MANIFEST_URL, YiModel.manifestUrlFor(""))
    }

    @Test
    fun `国外优先用派生清单`() {
        assertEquals(YiModel.MANIFEST_URL_HF_FIRST, YiModel.manifestUrlFor(YiModel.HOST_HUGGINGFACE))
    }

    @Test
    fun `两份清单在同一 release 目录且资产名不同`() {
        assertEquals(
            YiModel.MANIFEST_URL.substringBeforeLast('/'),
            YiModel.MANIFEST_URL_HF_FIRST.substringBeforeLast('/'),
        )
        assertTrue(YiModel.MANIFEST_URL.endsWith("/manifest.json"))
        assertTrue(YiModel.MANIFEST_URL_HF_FIRST.endsWith("/manifest-hf-first.json"))
    }
}
