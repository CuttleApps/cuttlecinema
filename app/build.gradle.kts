plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
val shoalCommon = rootProject.file("shoal-common.version").readText().trim()

android {
    namespace = "io.github.shoalapps.cuttlecinema"
    compileSdk = 37

    defaultConfig {
        // Never changes, whatever the app is called: Android and updates know the app by it.
        applicationId = "io.github.shoalapps.cuttlecinema"
        minSdk = 26
        targetSdk = 36
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
        resValue("string", "app_name", "CuttleCinema")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        animationsDisabled = true
    }

    // The key every Cuttle app is signed with. Only the release workflow has it.
    val releaseKey = System.getenv("SHOAL_KEYSTORE")?.let(::file)?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKey != null) {
            create("release") {
                storeFile = releaseKey
                storePassword = System.getenv("SHOAL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SHOAL_KEY_ALIAS")
                keyPassword = System.getenv("SHOAL_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // Development builds install alongside the real app instead of replacing it.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
            resValue("string", "app_name", "CuttleCinema Dev")
        }
    }

    // One small APK per processor type, plus one that installs anywhere: mpv is most of the size.
    splits {
        abi {
            isEnable = gradle.startParameter.taskNames.any { "Release" in it }
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
        resValues = true
    }

    packaging {
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST")
    }
}

dependencies {
    implementation("io.github.shoalapps.common:shoal-ui:$shoalCommon")
    implementation("io.github.shoalapps.common:shoal-expressive:$shoalCommon")
    implementation("io.github.shoalapps.common:shoal-player:$shoalCommon")

    // Jetpack Compose + Material 3 Expressive, at CuttleTube's versions
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3:1.5.0-rc01")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.navigation:navigation-compose:2.10.2")

    // Playback: mpv, with FFmpeg's decoders (GPL-3.0-or-later). Media3 only runs the notification
    // and the lock screen controls.
    implementation("dev.jdtech.mpv:libmpv:1.1.0")
    implementation("androidx.media3:media3-session:1.11.1")

    // Torrents. Each processor type's native code is its own library.
    val torrents = "2.1.0-39"
    implementation("org.libtorrent4j:libtorrent4j:$torrents")
    listOf("arm64", "arm", "x86_64", "x86").forEach { implementation("org.libtorrent4j:libtorrent4j-android-$it:$torrents") }

    // Networking, images, JSON
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // Unit tests (run on the computer)
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.1")

    // Instrumented tests (run on a phone or emulator)
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.1")
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls:4.12.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
