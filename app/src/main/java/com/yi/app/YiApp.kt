package com.yi.app

import android.app.Application
import io.github.releasekite.ReleaseKite
import io.github.releasekite.core.ReleaseKiteConfig

/**
 * 应用入口：只做应用内更新（ReleaseKite）的初始化。
 *
 * 模型库（ModelShelf）不在这里初始化——它需要一个明确的 [com.modelshelf.core.StorageSelection]，
 * 而 Yi 走私有目录，初始化放在首次真正用到模型的地方（ModelInstaller），避免冷启动做无谓的磁盘探测。
 */
class YiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ReleaseKite.initialize(
            context = this,
            config = ReleaseKiteConfig(
                repository = "IAmKings/Yi",
                // release.yml 产出的资产名：yi-<versionName>-<sha7>-release-signed.apk
                apkAssetPattern = Regex("""^yi-.*-release-signed\.apk$""", RegexOption.IGNORE_CASE),
                // 不做灰度/强制更新，因此不读 -update.json。
                metadataAssetSuffix = null,
            ),
        )
    }
}
