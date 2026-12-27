// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

buildscript {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        classpath(libs.gradle.license.plugin)
    }
}

// The amneziawg-android :tunnel module gets compileSdk/minSdk/ndkVersion from
// its own settings.gradle.kts SettingsExtension upstream, which does not run
// when the module is included here, so supply the same defaults (aligned
// with the app: compileSdk 37, minSdk 24, NDK installed by CI).
subprojects {
    if (name == "amwg-tunnel") {
        plugins.withId("com.android.library") {
            extensions.configure<com.android.build.api.dsl.LibraryExtension>("android") {
                compileSdk = 37
                ndkVersion = "29.0.14206865"
                defaultConfig {
                    minSdk = 24
                    // Match the app ABI split (CI passes -PABI_FILTERS=arm64-v8a)
                    // so the Go native build only compiles the shipped ABI.
                    val abiFilterList = providers.gradleProperty("ABI_FILTERS").orNull
                        ?.split(';')?.filter { it.isNotBlank() }
                    if (!abiFilterList.isNullOrEmpty()) {
                        ndk { abiFilters.addAll(abiFilterList) }
                    }
                }
            }
        }
    }
}
