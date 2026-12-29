// The part of Dutchman that needs no Android: titles, sources, debrid, casting messages, and the rules behind the screens.
// A plain JVM library, so anything from android.* here fails to compile. The PC app will use it too.
plugins {
    alias(libs.plugins.kotlin.jvm)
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

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.moshi)
    implementation(libs.moshi)
    implementation(libs.moshi.kotlin)
    implementation(libs.okhttp.logging)
    implementation(libs.androidx.datastore.preferences.core)
    // Needs the native library of the system it runs on, which each app adds.
    implementation(libs.libtorrent4j)

    // Android has its own XML pull parser; this one stands in for it when compiling and testing here.
    compileOnly(libs.kxml2)
    testImplementation(libs.kxml2)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    testLogging {
        // The whole reason in the build log, not just the line number.
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
