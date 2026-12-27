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
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "v2rayNG"

include(":app")
include(":prismal")

// AmneziaWG tunnel built from source (submodule pinned to v3.1.5 in CI)
// instead of the vendored amwg-tunnel-debug.aar, so core upgrades land in the APK.
include(":amwg-tunnel")
project(":amwg-tunnel").projectDir = file("libs/amneziawg-android/tunnel")
