plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.devilroulette.wear"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.devilroulette.wear"
        minSdk = 23
        targetSdk = 34
        versionCode = 4
        versionName = "0.1.3b"
    }

    signingConfigs {
        create("release") {
            storeFile = file("devilroulette-release.jks")
            storePassword = "devilroulette2026"
            keyAlias = "devilroulette"
            keyPassword = "devilroulette2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        getByName("debug") {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

// 刻意不声明任何第三方依赖：无 AndroidX 组件、无图片加载库、无 Compose。
// Kotlin stdlib 由插件自动引入，Release APK 目标 < 1 MB。
