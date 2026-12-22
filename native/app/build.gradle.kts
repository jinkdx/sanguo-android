import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.sanguo.card"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sanguo.card"
        minSdk = 23
        targetSdk = 34
        versionCode = 15
        versionName = "0.9.0"
    }

    // 签名信息不写进仓库：优先读本地 native/local-signing.properties（已 gitignore），
    // 其次读环境变量（GitHub Actions 从 Secrets 注入），最后回退到本地 keystore 路径。
    val localSigning = rootProject.file("local-signing.properties").let { f ->
        Properties().apply { if (f.exists()) f.inputStream().use { load(it) } }
    }
    fun signingValue(prop: String, env: String): String? =
        localSigning.getProperty(prop)?.takeIf { it.isNotBlank() }
            ?: System.getenv(env)?.takeIf { it.isNotBlank() }

    signingConfigs {
        create("shared") {
            storeFile = file(signingValue("storeFile", "SANGUO_KEYSTORE") ?: "../../keystore/sanguo.keystore")
            storePassword = signingValue("storePassword", "SANGUO_KEYSTORE_PASSWORD") ?: ""
            keyAlias = signingValue("keyAlias", "SANGUO_KEY_ALIAS") ?: "sanguo"
            keyPassword = signingValue("keyPassword", "SANGUO_KEY_PASSWORD") ?: ""
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
        }
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Robolectric 离线模式：android-all 包从本地目录取（Maven Central 会 429）
            test.systemProperty("robolectric.offline", "true")
            test.systemProperty("robolectric.dependency.dir", System.getProperty("user.home") + "/robolectric-deps")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core:1.5.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
