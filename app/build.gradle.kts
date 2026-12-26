import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // AGP 9 内置 Kotlin 支持，Android 模块不再显式应用 org.jetbrains.kotlin.android，
    // 否则会在应用插件阶段直接失败。
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.yi.app"
    compileSdk = 37
    compileSdkMinor = 1

    // 与 llama-kt 保持一致；app 模块不声明 ndkVersion 时 AGP 找不到 llvm-strip，
    // 会把 162MB 未 strip 的 libllamakt.so 原样打进 release 包。
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.yi.translator"
        minSdk = 29
        targetSdk = 36
        versionCode = 10
        // ReleaseKite 要求 tag == "v" + versionName，改这里必须同步改 tag。
        versionName = "0.3.4"
        ndk { abiFilters += listOf("arm64-v8a") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("keystore/yi-release.keystore")
            storePassword = System.getenv("YI_STORE_PASS") ?: "yi-translator-2026"
            keyAlias = System.getenv("YI_KEY_ALIAS") ?: "yi"
            keyPassword = System.getenv("YI_KEY_PASS") ?: "yi-translator-2026"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // 纯 JVM 单测里 android.util.Log 没有真实实现，放开默认值返回，
    // 否则 classifyLibraryOpen 这类只做日志的路径会直接抛 not mocked。
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs { useLegacyPackaging = false }
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":llama-kt"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.core)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.datastore.preferences)
    implementation(libs.documentfile)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.core.ktx)

    // 应用内更新：JitPack 上的 ReleaseKite（releasekite-compose 会带出 releasekite + core）。
    implementation(libs.releasekite.compose)

    // 模型管理：ModelShelf 尚未发布到 JitPack/中央仓库，直接从 GitHub Release 取 AAR + core jar。
    implementation(files("libs/modelshelf-sdk-${libs.versions.modelshelf.get()}.aar"))
    implementation(files("libs/modelshelf-core-${libs.versions.modelshelf.get()}.jar"))

    debugImplementation(libs.compose.ui.tooling)
    // AGP 9 内置 Kotlin 不再为 kotlin("test") 自动接线，直接用 JUnit4。
    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.kotlinx.coroutines.test)
}
