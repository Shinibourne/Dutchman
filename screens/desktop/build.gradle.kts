// The screens that the phone and the PC app share, built for the PC. The code is in ../shared; only what differs is here.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    sourceSets["main"].kotlin.srcDir("../shared/kotlin")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// Fonts and icons are the same files as on Android.
sourceSets["main"].resources.srcDir("../android/src/main/res")

dependencies {
    implementation(project(":core"))

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.datastore.preferences.core)
    implementation(libs.jetbrains.lifecycle.viewmodel.compose)
    implementation(libs.jetbrains.lifecycle.viewmodel.savedstate)
    implementation(libs.jetbrains.navigation.compose)

    implementation(compose.desktop.common)
    implementation(compose.material3)
    implementation(libs.jetbrains.material.icons.core)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    testImplementation(compose.desktop.currentOs)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    testLogging {
        // The whole reason in the build log, not just the line number.
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
