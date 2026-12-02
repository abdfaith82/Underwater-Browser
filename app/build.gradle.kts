plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.abd.underwater"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.abd.underwater"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

configurations.all {
    // tor-android يجلب kotlin-stdlib أحدث في POM — نفرض 2.1.20 حتى
    // لا يكسر مترجم Kotlin 2.1.20؛ كود المكتبة نفسه Java (TorService.java).
    resolutionStrategy.force("org.jetbrains.kotlin:kotlin-stdlib:2.1.20")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.02.00"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // محرك فايرفوكس الحقيقي (GeckoView 141 — أحدث إصدار يقبل
    // compileSdk 35؛ الإصدار 161 يشترط compileSdk 37 فيفشل البناء).
    implementation("org.mozilla.geckoview:geckoview:141.0.20250806102122")

    // محرك OpenVPN3 المضمّن (tim06) — النفق الكامل للتطبيق
    implementation("io.github.tim06:openvpn:1.1.3")
    implementation("io.github.tim06:basevpnprotocols:1.1.1")

    // Tor المضمّن من Guardian Project (0.4.8.22: minCompileSdk=1،
    // بخلاف 0.4.9.17.1 الذي يطلب compileSdk 37)
    implementation("info.guardianproject:tor-android:0.4.8.22")
    // بثّ الحالة المحلي الذي تستخدمه مكتبة Tor
    implementation("androidx.localbroadcastmanager:localbroadcastmanager:1.1.0")
}
