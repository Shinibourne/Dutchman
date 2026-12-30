pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Dutchman"
include(":app")
include(":core")
// The same screens, built twice.
include(":screens-android", ":screens-desktop")
// The PC app, for Linux and Windows.
include(":desktop")
project(":screens-android").projectDir = file("screens/android")
project(":screens-desktop").projectDir = file("screens/desktop")
