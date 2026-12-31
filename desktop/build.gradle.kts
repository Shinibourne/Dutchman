import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Properties

// The PC app for Linux and Windows: the window and what the shared screens need from the system.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

val appVersion: String = providers.gradleProperty("APP_VERSION").get()
val tmdbApiKey: String = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}.getProperty("TMDB_API_KEY")?.takeIf { it.isNotBlank() } ?: System.getenv("TMDB_API_KEY").orEmpty()
val commit: String = providers.exec {
    commandLine("git", "rev-parse", "--short", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.get().trim().ifBlank { "local" }

// What Android keeps in BuildConfig.
val buildInfo by tasks.registering(WriteProperties::class) {
    destinationFile.set(layout.buildDirectory.file("buildInfo/build.properties"))
    property("version", appVersion)
    property("commit", commit)
    property("buildType", providers.environmentVariable("PC_BUILD_TYPE").getOrElse("PC test"))
    property("tmdbApiKey", tmdbApiKey)
}

tasks.processResources {
    from(buildInfo)
    from("icons") { include("dutchman.png") }
    from("../app/src/main/assets") { include("licenses/**") }
}

val torrentNatives: Configuration by configurations.creating { isTransitive = false }

dependencies {
    implementation(project(":core"))
    implementation(project(":screens-desktop"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jetbrains.navigation.compose)
    implementation(libs.jetbrains.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences.core)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.libtorrent4j)
    implementation(libs.vlcj)
    runtimeOnly(libs.kxml2)
    testImplementation(libs.junit)
    torrentNatives(libs.libtorrent4j.linux)
    torrentNatives(libs.libtorrent4j.windows)
}

// desktop/build/appResources/<system>/: the libraries that are not Java.
val appResources = layout.buildDirectory.dir("appResources")

val copyTorrentNatives by tasks.registering(Sync::class) {
    from({ torrentNatives.map { zipTree(it) } }) {
        include("**/x86_64/*torrent4j.so", "**/x86_64/*torrent4j.dll")
        eachFile {
            val system = if (name.endsWith(".dll")) "windows-x64" else "linux-x64"
            path = "$system/torrent/$name"
        }
        includeEmptyDirs = false
    }
    // Compose's drawing library, only there when building on Linux.
    from({ configurations.runtimeClasspath.get().filter { it.name.startsWith("skiko-awt-runtime-linux-x64") }.map { zipTree(it) } }) {
        include("libskiko-linux-x64.so")
        into("linux-x64/skiko")
    }
    into(appResources)
    // Put there by scripts/vlc-linux.sh, or the Windows part of pc.yml.
    preserve { include("*/vlc/**") }
    doLast {
        fileTree(appResources) { include("linux-x64/torrent/*.so", "linux-x64/skiko/*.so") }.forEach(::preferOwnSymbols)
    }
}

/**
 * Makes a Linux library use its own functions and data instead of ones of the same name elsewhere in the process.
 * libtorrent4j and Skiko each contain and export a whole C++ standard library. Without this they mix with each other's
 * and the system's, and the next C++ code that uses a locale crashes (std::ctype::do_is), VLC's plugins included.
 */
fun preferOwnSymbols(library: File) {
    val elf = ByteBuffer.wrap(library.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    check(elf.getInt(0) == 0x464C457F && elf.get(4).toInt() == 2) { "$library is not a 64-bit Linux library" }
    val headers = elf.getLong(0x20).toInt()
    val headerSize = elf.getShort(0x36).toInt()
    val dynamic = (0 until elf.getShort(0x38)).map { headers + it * headerSize }.single { elf.getInt(it) == 2 }
    val start = elf.getLong(dynamic + 0x08).toInt()
    val entries = (elf.getLong(dynamic + 0x20) / 16).toInt()
    fun tag(entry: Int) = elf.getLong(start + entry * 16)
    val end = (0 until entries).first { tag(it) == 0L }
    val flags = (0 until end).firstOrNull { tag(it) == 30L }
    if (flags != null) {
        elf.putLong(start + flags * 16 + 8, elf.getLong(start + flags * 16 + 8) or 2L)
    } else {
        check(end + 1 < entries) { "$library has no room for the flag" }
        elf.putLong(start + end * 16, 30L)
        elf.putLong(start + end * 16 + 8, 2L)
    }
    // Symbols marked "unique" are shared by the whole process whatever the flag says: make them ordinary global ones.
    val sections = elf.getLong(0x28).toInt()
    val sectionSize = elf.getShort(0x3A).toInt()
    val symbols = (0 until elf.getShort(0x3C)).map { sections + it * sectionSize }.single { elf.getInt(it + 4) == 11 }
    val first = elf.getLong(symbols + 0x18).toInt()
    for (symbol in first until first + elf.getLong(symbols + 0x20).toInt() step 24) {
        val info = elf.get(symbol + 4).toInt() and 0xFF
        if (info shr 4 == 10) elf.put(symbol + 4, ((1 shl 4) or (info and 0xF)).toByte())
    }
    library.writeBytes(elf.array())
}

tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyTorrentNatives) }

compose.desktop {
    application {
        mainClass = "com.shinibourne.dutchman.desktop.MainKt"
        // Saving the whole memory of a crashed app can push a full PC over the edge.
        jvmArgs += "-XX:-CreateCoredumpOnCrash"
        nativeDistributions {
            packageName = "Dutchman"
            packageVersion = appVersion
            linux { iconFile.set(file("icons/dutchman.png")) }
            windows { iconFile.set(file("icons/dutchman.ico")) }
            includeAllModules = true
            appResourcesRootDir.set(appResources)
        }
    }
}

tasks.withType<Test>().configureEach {
    testLogging { events("passed", "skipped", "failed") }
}
