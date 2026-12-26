// Vendored PrismalAGSL 1.0.8 (master a5d466c), MIT license: see LICENSE.
// Upstream is Kotlin Multiplatform; this is its Android source set flattened into a plain
// Android library (expect/actual merged, AGSL shaders pre-generated into PrismalAgslSources.kt).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.styropyr0.prismal"
    compileSdk = 37

    defaultConfig {
        // Upstream minSdk is 25. The app guards every Prismal call with SDK_INT >= 25
        // (isPrismalGlassSupported), so API 24 never reaches the library.
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xcontext-parameters")
            optIn.add("kotlin.time.ExperimentalTime")
        }
    }
}

dependencies {
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
}
