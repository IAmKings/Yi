pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven { url = uri("https://maven.aliyun.com/repository/central") }
        mavenCentral()
        // ReleaseKite 只通过 JitPack 分发，按 group 限定作用范围，避免它拦截其它依赖。
        maven {
            url = uri("https://jitpack.io")
            content { includeGroupByRegex("com\\.github\\.IAmKings.*") }
        }
    }
}
rootProject.name = "Yi"
include(":app")
include(":llama-kt")
project(":llama-kt").projectDir = file("libs/llama.kt/llama-kt")
