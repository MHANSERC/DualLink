import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 发布签名：从仓库根目录的 keystore.properties 读取（该文件与 *.jks 均已在 .gitignore 中，禁止入库）
val keystoreProperties = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.duallink.app"
    compileSdk {
        // Compose 1.13.x 的 AAR 元数据要求 compileSdk >= 37.1（仅影响编译期可用 API，不改 targetSdk 运行时行为）
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.duallink.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 15
        versionName = "1.2-beta1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // 正式发布签名（keystore.properties 不入库；缺失时 release 构建保持未签名）
    signingConfigs {
        create("release") {
            val ksPath = keystoreProperties.getProperty("storeFile")
            if (ksPath != null) {
                val ksFile = rootProject.file(ksPath)
                if (ksFile.exists()) {
                    storeFile = ksFile
                    storePassword = keystoreProperties.getProperty("storePassword")
                    keyAlias = keystoreProperties.getProperty("keyAlias")
                    keyPassword = keystoreProperties.getProperty("keyPassword")
                }
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // R8 代码压缩与资源压缩（AGP 9.3+ 统一由 optimization.enable 控制，
            // enable = true 同时开启代码优化与资源优化，旧 DSL 的 isMinifyEnabled /
            // isShrinkResources 在该版本不生效）。packageScope 默认 "**" 即全量；
            // 此前仅覆盖 androidx/kotlin/kotlinx 三个库包，应用自身代码未参与优化，
            // 现补入 com.duallink.**，使 app 与 core-proto 一并被 R8 优化与混淆。
            optimization {
                enable = true
                packageScope = setOf(
                    "androidx.**",
                    "kotlin.**",
                    "kotlinx.**",
                    "com.duallink.**",
                )
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core-proto"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
