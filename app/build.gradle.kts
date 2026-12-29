import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

fun getTmdbApiKey(): String {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        val properties = Properties()
        localPropertiesFile.inputStream().use { stream ->
            properties.load(stream)
        }
        val key = properties.getProperty("TMDB_API_KEY")
        if (!key.isNullOrBlank()) {
            return key
        }
    }
    val envKey = System.getenv("TMDB_API_KEY")
    if (!envKey.isNullOrBlank()) {
        return envKey
    }
    throw GradleException(
        "TMDB_API_KEY not found! Please set it in local.properties (TMDB_API_KEY=your_key) or as an environment variable (TMDB_API_KEY)."
    )
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

val appVersion: String = providers.gradleProperty("APP_VERSION").get()
// Release builds: from the version (1.2.3 -> 10203), so every release installs over the one before it, wherever it was
// built. Debug builds: the CI run number.
val releaseVersionCode: Int = appVersion.split(".").map { it.toInt() }.let { (major, minor, patch) ->
    require(minor < 100 && patch < 100) { "APP_VERSION $appVersion: minor and patch must stay below 100" }
    major * 10_000 + minor * 100 + patch
}
val debugVersionCode: Int = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
// The release key is never in the repo: CI writes it to a temporary file from the repository secrets.
val releaseKeystore: String? = System.getenv("RELEASE_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val gitSha: String = try {
    providers.exec {
        commandLine("git", "rev-parse", "--short", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().ifBlank { "local" }
} catch (e: Exception) {
    "local"
}

android {
    namespace = "com.shinibourne.dutchman"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.shinibourne.dutchman"
        minSdk = 24
        targetSdk = 34
        versionCode = releaseVersionCode
        versionName = appVersion

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        buildConfigField("String", "TMDB_API_KEY", "\"${getTmdbApiKey()}\"")
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
    }

    signingConfigs {
        // Shared debug key, committed on purpose (debug keys are not secret). Without it every CI runner generates
        // its own key, so a new debug APK can't install over the previous one: users had to uninstall, which wiped
        // their stash, history and resume positions.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = "dutchman"
                keyPassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug+$gitSha"
        }
        release {
            // Without the key the APK stays unsigned and can't be installed.
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Per-ABI APKs plus a universal one. ndk.abiFilters must not be set together with splits.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // libvlc-all also ships x86 libraries; no x86 build is published, so keep them out of every APK.
        jniLibs {
            excludes += "**/x86/**"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.outputs.forEach { it.versionCode.set(debugVersionCode) }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":screens-android"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.moshi)
    implementation(libs.moshi)
    implementation(libs.moshi.kotlin)
    implementation(libs.okhttp.logging)

    implementation(libs.coil.compose)
    // Coil loads nothing from the internet without it.
    implementation(libs.coil.network.okhttp)

    // MediaSessionCompat, VolumeProviderCompat and the MediaStyle notification for the lock-screen cast controls.
    implementation(libs.androidx.media)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.datastore.preferences)

    // The torrent engine itself is in :core; these are its native libraries.
    implementation(libs.libtorrent4j.android.arm64)
    implementation(libs.libtorrent4j.android.arm)
    implementation(libs.libtorrent4j.android.x8664)

    // Fallback player for media ExoPlayer can't decode on this device.
    implementation(libs.libvlc.all)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // Unit tests run on the JVM, where android.jar's XmlPullParser is only a stub; the cast parsers need a real one.
    testImplementation(libs.kxml2)

    debugImplementation(libs.androidx.ui.tooling)
}
