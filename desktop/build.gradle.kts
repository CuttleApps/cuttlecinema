import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
}

val here = "io/github/shoalapps/cuttlecinema"

// Everything behind the screens is the phone app's own code, unchanged. What it asks of Android,
// this module answers itself (src/main/kotlin/android).
val phoneCode by tasks.registering(Sync::class) {
    from("../app/src/main/java")
    into(layout.buildDirectory.dir("phone/main"))
    include("$here/data/**", "$here/skip/**", "$here/torrent/**", "$here/player/**")
    exclude("$here/player/MpvEngine.kt", "$here/player/PhoneSoundReader.kt", "$here/player/PlaybackService.kt")
}
val phoneTests by tasks.registering(Sync::class) {
    from("../app/src/test/java")
    into(layout.buildDirectory.dir("phone/test"))
}

kotlin {
    sourceSets["main"].kotlin.srcDir(phoneCode)
    sourceSets["test"].kotlin.srcDir(phoneTests)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")

    // Calls mpv, which each package brings along (packaging/).
    implementation("net.java.dev.jna:jna:5.17.0")
    implementation("net.java.dev.jna:jna-platform:5.17.0")

    val torrents = "2.1.0-39"
    val system = System.getProperty("os.name").lowercase()
    implementation("org.libtorrent4j:libtorrent4j:$torrents")
    implementation("org.libtorrent4j:libtorrent4j-${if ("win" in system && "darwin" !in system) "windows" else if ("mac" in system) "macos" else "linux"}:$torrents")

    // The phone app's versions
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.1")
}

compose.desktop {
    application {
        mainClass = "io.github.shoalapps.cuttlecinema.MainKt"
        jvmArgs("-Xmx1g")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Msi, TargetFormat.Dmg)
            packageName = "CuttleCinema"
            packageVersion = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
            description = "Films and shows from the sources you add"
            vendor = "Cuttle Apps"
            licenseFile.set(rootProject.file("LICENSE"))
            // The last one is for the encryption most websites use.
            modules("java.instrument", "java.management", "java.naming", "jdk.unsupported", "jdk.crypto.ec")
            appResourcesRootDir.set(project.file("bundled"))
            linux { packageName = "cuttlecinema"; iconFile.set(project.file("icon.png")); menuGroup = "AudioVideo" }
            windows { upgradeUuid = "5b3f0b0e-6a0c-4c0e-9d0c-2f6b1c7e4a19"; iconFile.set(project.file("icon.ico")); menu = true; shortcut = true }
            macOS { bundleID = "io.github.shoalapps.cuttlecinema"; iconFile.set(project.file("icon.icns")) }
        }
    }
}
