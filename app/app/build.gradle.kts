plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// 按表情 ID 打包原始 GIF，不经过桌面版或网页版的缩放、转码。
val stickerAssets = tasks.register<Sync>("stickerAssets") {
    val assets = rootProject.file("../assets")
    val manifest = assets.resolve("stickers.json")
    inputs.file(manifest)
    val catalog = groovy.json.JsonSlurper().parse(manifest) as List<*>
    for (entry in catalog) {
        val sticker = entry as Map<*, *>
        val id = sticker["id"] as String
        val gif = assets.resolve("gifs/${sticker["gif"]}.gif")
        check(gif.isFile) { "缺少表情原图：$gif" }
        from(gif) {
            into("stickers")
            rename { "$id.gif" }
        }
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
        versionCode = 6
        versionName = "0.3.0"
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
    implementation(libs.animated.gif)
    implementation(libs.androidx.animated.vector)

    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
