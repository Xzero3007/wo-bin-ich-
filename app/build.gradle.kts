plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.xzero3007.wobinich"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.xzero3007.wobinich"
        minSdk = 30
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
        // The routing engine is native code: only the phones' 64-bit ARM
        // build goes in, which keeps the APK small.
        ndk { abiFilters += listOf("arm64-v8a") }
        // The local AI app it may ask (search in plain words): its package
        // and the SHA-256 of the one certificate it must be signed with.
        buildConfigField("String", "KI_PAKET", "\"app.handy.ki\"")
        buildConfigField("String", "KI_SIEGEL", "\"c7cf6e8a0c62e3b9c77d0e0eef8614c2cb5c761ebbe67e95decaf9ad7a6ca510\"")
        manifestPlaceholders["kiPaket"] = "app.handy.ki"
    }

    // The test build is signed with the throwaway test key, which is never
    // in this repo: NURTEST_P12 (path) and NURTEST_PW. Without them it stays unsigned.
    val nurTest = System.getenv("NURTEST_P12")
    signingConfigs {
        if (nurTest != null) create("nurTest") {
            storeFile = file(nurTest)
            storeType = "PKCS12"
            keyAlias = "nur-test"
            storePassword = System.getenv("NURTEST_PW")
            keyPassword = System.getenv("NURTEST_PW")
        }
    }

    buildTypes {
        // Stays unsigned here: the key is only on the owner's PC, never in this
        // repo or on GitHub (README, "Signing").
        release {
            isMinifyEnabled = false
        }
        // A test build beside the real app ("Wo bin ich Test", own data): it
        // trusts only the test build of the AI app. ./gradlew assembleProbe
        create("probe") {
            initWith(getByName("release"))
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            isDebuggable = false
            matchingFallbacks += listOf("release")
            buildConfigField("String", "KI_PAKET", "\"app.handy.ki.test\"")
            buildConfigField("String", "KI_SIEGEL", "\"332dcf3470ea0e96ad7ebc8ede6071ea170c0f2c2c69b28b8d8a088363c2df09\"")
            manifestPlaceholders["kiPaket"] = "app.handy.ki.test"
            if (nurTest != null) signingConfig = signingConfigs.getByName("nurTest")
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
        buildConfig = true
        aidl = true
    }
    packaging {
        // MapLibre and Valhalla may both bring the C++ runtime.
        jniLibs { pickFirsts += "**/libc++_shared.so" }
    }
    androidResources {
        // The map file is read by MapLibre straight from disk; keep style
        // and glyph assets uncompressed so they load fast.
        noCompress += listOf("pbf", "json")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.00")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    // Package downloads in the background (foreground service, Wi-Fi only).
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    // Offline routing on the phone (Valhalla, MIT).
    implementation("io.github.rallista:valhalla-mobile:0.6.4")
    // Its own dependencies are runtime-only in its POM; the config and
    // model types appear in its public API, so they are needed to compile.
    implementation("io.github.rallista:valhalla-models:0.6.0")
    implementation("io.github.rallista:valhalla-models-config:0.6.0")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.1")
    implementation("com.stadiamaps:osrm-openapi:0.0.10")

    testImplementation("junit:junit:4.13.2")
    // Android's org.json is only a stub in JVM tests.
    testImplementation("org.json:json:20240303")
}
