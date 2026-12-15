plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// 网页版资源带内容哈希；APK 内按稳定的表情 ID 寻址，避免复制一份动图进仓库。
val stickerAssets = tasks.register<Sync>("stickerAssets") {
    from(rootProject.file("../web/assets/stickers")) {
        include("*.webp")
        exclude("thumbs.*")
        rename { it.substringBefore('.') + ".webp" }
        into("stickers")
    }
    duplicatesStrategy = DuplicatesStrategy.FAIL
    into(layout.buildDirectory.dir("generated/stickerAssets"))
}

tasks.named("preBuild") { dependsOn(stickerAssets) }

android {
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/stickerAssets"))

    namespace = "com.lulu.pair"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lulu.pair"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.1.3"
    }

    // 签名配置从环境变量读（CI 里由 Secrets 提供）；本地没有就只出未签名的包
    signingConfigs {
        create("release") {
            val store = System.getenv("LULU_KEYSTORE")
            if (store != null) {
                storeFile = file(store)
                storePassword = System.getenv("LULU_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("LULU_KEY_ALIAS")
                keyPassword = System.getenv("LULU_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("LULU_KEYSTORE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.work)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.animated.webp)
    implementation(libs.androidx.animated.vector)

    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
