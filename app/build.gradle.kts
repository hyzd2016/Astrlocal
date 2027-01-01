// AGP 9 的新 DSL 里 externalNativeBuild / cmake 块仍标 @Incubating（接口会变但功能稳定），
// 抑制 IDE 的「不稳定的 API 用法」提示；这是 CMake 配置的标准写法。
@file:Suppress("UnstableApiUsage")

import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.chaquopy)
}

// 机器相关的配置放 gitignored 的 local.properties（和 sdk.dir 同一个文件），仓库里不留本机路径。
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}

// 版本号统一由 app/version.json 控制（应用内更新检查读的也是这份文件）。
val appVersionInfo = groovy.json.JsonSlurper().parse(file("version.json")) as Map<*, *>

// 默认四个 ABI；只装了 arm64 的 prebuilt 库时，用环境变量 ASTR_ABIS=arm64-v8a 只编一个。
// 放在脚本顶层而不是 ndk {} 块里：Android Studio 的 WrongGradleMethod 检查会把
// DSL lambda 里的尾随 lambda 调用（map/filter）误报成「Suspicious receiver type」。
val astrAbis: List<String> = (System.getenv("ASTR_ABIS")
    ?: "arm64-v8a,armeabi-v7a,x86,x86_64")
    .split(',', ' ')
    .map { it.trim() }
    .filter { it.isNotEmpty() }

android {
    namespace = "com.astrlocal.ai"
    // compose-bom 2026.12（ui/foundation 1.13.1）要求 compileSdk ≥ 37.1，用 37.2（Android 17 的 minor 版本）；
    // targetSdk 跟到 37（Android 17）——edge-to-edge、预测性返回等新行为已在代码里适配。
    compileSdk = 37
    compileSdkMinor = 2
    buildToolsVersion = "38.0.0-rc2"
    ndkVersion = providers.gradleProperty("astr.ndkVersion").get()

    signingConfigs {
        // The default debug keystore lives in %USERPROFILE%\.android, which is not writable
        // on this machine, so the app carries its own keystore.
        getByName("debug") {
            storeFile = rootProject.file("keystore/astr-debug.jks")
            storePassword = "astrlocal"
            keyAlias = "astr"
            keyPassword = "astrlocal"
        }
    }

    defaultConfig {
        applicationId = "com.astrlocal.ai"
        minSdk = 26
        targetSdk = 37
        versionCode = (appVersionInfo["versionCode"] as Number).toInt()
        versionName = appVersionInfo["version"] as String

        ndk {
            abiFilters += astrAbis
        }

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-O3", "-fexceptions", "-frtti", "-std=c++17")
                arguments += listOf("-DANDROID_STL=c++_static")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = providers.gradleProperty("astr.cmakeVersion").get()
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES")
        }
        jniLibs {
            // libcloudflared.so is really a Go binary, not ELF we built: never let the
            // packager strip or rewrite it.
            keepDebugSymbols += "**/libcloudflared.so"
            useLegacyPackaging = true
        }
    }

    lint {
        abortOnError = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-jvm-default=enable")
    }
}

chaquopy {
    defaultConfig {
        // 3.12 起 Chaquopy 只给 64 位 ABI 提供 libpython（arm64-v8a / x86_64），
        // 3.11 是最后一个四架构齐全的；为了保住四个 ABI 用 3.11。
        version = "3.11"
        // 构建期跑 pip 的本机 Python（Chaquopy 要求版本与目标 major.minor 一致且带 pip）。
        // 查找顺序：BUILD_PYTHON → CHAQUOPY_PYTHON → local.properties 的 astr.chaquopyPython →
        // PATH 里的 python3.11。例：$env:BUILD_PYTHON = 'C:\Python311\python.exe'（Windows）。
        buildPython = listOf(
            System.getenv("BUILD_PYTHON")
                ?: System.getenv("CHAQUOPY_PYTHON")
                ?: localProps.getProperty("astr.chaquopyPython")?.trim()?.takeIf { it.isNotEmpty() }
                ?: "python3.11"
        )
        pip {
            // 纯 Python 包，构建期装进 APK；带 C 扩展的包装不上（没有交叉编译工具链）
            // 国内网络下 pypi.org 容易卡死，默认走阿里云镜像（可用 PIP_INDEX_URL / PIP_TRUSTED_HOST 覆盖）
            options(
                "--index-url", System.getenv("PIP_INDEX_URL") ?: "https://mirrors.aliyun.com/pypi/simple/",
                "--trusted-host", System.getenv("PIP_TRUSTED_HOST") ?: "mirrors.aliyun.com"
            )
            install("requests")
            install("beautifulsoup4")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // 没有直接用 androidx.lifecycle 的 API（compose 自己会带 lifecycle-runtime*）；
    // 也没写 @Preview，ui-tooling / ui-tooling-preview 不需要——这几条是纯传递依赖，省掉。

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.nanohttpd)

    // 识图：端侧文字识别（中英混排），不联网、不上传图片
    implementation(libs.mlkit.text.recognition.chinese)
    // 物品/动物/场景识别（自带端侧模型，离线）
    implementation(libs.mlkit.image.labeling)
    // 文件读写：用户自选文件夹（SAF）
    implementation(libs.androidx.documentfile)
    // 内置打包：解 Termux 的 .deb（data.tar.xz）用
    implementation(libs.xz)
}
