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
        // v1.5: minSdk 29 (كان 26) — مكتبة hev-socks5-tunnel
        // 2.20.0 تعلن minSdk 29 في manifest الـ AAR، ودمج الـ
        // manifest يرفض أي أقل منها. أندرويد 10+ (2019) فما فوق؛
        // هواتف عبد (Infinix HOT 30 أندرويد 13، Galaxy A16
        // أندرويد 14) أعلى بكثير.
        minSdk = 29
        targetSdk = 34
        versionCode = 10
        versionName = "1.9"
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
    // v1.9: أيقونات Material المتجهة (الحزمة الموسّعة) —
    // تُدار نسختها من Compose BOM 2024.02.00 (1.6.1، مُتحقق
    // منها على Maven Central: BOM 2024.02.00 يثبّت
    // material-icons-extended على 1.6.1، و2024.02.01 على 1.6.2).
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // محرك فايرفوكس الحقيقي (GeckoView 141 — أحدث إصدار يقبل
    // compileSdk 35؛ الإصدار 161 يشترط compileSdk 37 فيفشل البناء).
    implementation("org.mozilla.geckoview:geckoview:141.0.20250806102122")

    // محرك OpenVPN3 المضمّن (tim06) — النفق الكامل للتطبيق
    implementation("io.github.tim06:openvpn:1.1.3")
    implementation("io.github.tim06:basevpnprotocols:1.1.1")

    // v1.5: محرك WireGuard الرسمي (مكتبة tunnel من Maven Central،
    // Apache-2.0). الحزمة الصحيحة هي com.wireguard.android:tunnel
    // (وليس wireguard-android — تلك 404 على Central)؛ الإصدار
    // 1.0.20260102 مُتحقق منه مباشرة من بيانات Maven Central.
    // تعتمد فقط على androidx.annotation + collection — بلا
    // kotlin-stdlib إضافي. خدمة VPN الخاصة بها (GoBackend$VpnService)
    // معلنة في manifest الـ AAR نفسه.
    implementation("com.wireguard.android:tunnel:1.0.20260102")

    // v1.5: عقدة Mysterium dVPN (mobile-node 1.30.3، GPL-3.0،
    // مُتحقق منها على Maven Central — آخر إصدار، أيلول 2024).
    // الـ AAR ضخم (~81 ميغا لكل المعماريات؛ arm64-v8a وحدها
    // ~54 ميغا غير مضغوطة) فيكبر الـ APK بنفس المقدار تقريباً.
    implementation("network.mysterium:mobile-node:1.30.3")

    // v1.5: جسر tun2socks (hev-socks5-tunnel 2.20.0، MIT) — ملف
    // AAR مُورَّد محلياً لأنه مرفق بإصدار GitHub الموسوم، لا على
    // Maven. يحوي الـ 4 معماريات + صنف الربط hev.htproxy.TProxyService.
    implementation(files("libs/hev-socks5-tunnel-2.20.0.aar"))

    // Tor المضمّن من Guardian Project (0.4.8.22: minCompileSdk=1،
    // بخلاف 0.4.9.17.1 الذي يطلب compileSdk 37)
    implementation("info.guardianproject:tor-android:0.4.8.22")
    // بثّ الحالة المحلي الذي تستخدمه مكتبة Tor
    implementation("androidx.localbroadcastmanager:localbroadcastmanager:1.1.0")
}
