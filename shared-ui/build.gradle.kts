@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// Compose Multiplatform shared UI (specs/001-linux-desktop-client, T005): design system,
// the shared DrawScope TerminalRenderer, and feature screens. Android consumes the
// androidTarget; Linux Desktop consumes jvm("desktop").
kotlin {
    android {
        namespace = "io.github.lordofpolls.shellwave.shared.ui"
        compileSdk = 37
        minSdk = 31
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
        androidResources {
            enable = true
        }
        withHostTest {}
    }
    jvm("desktop")

    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":shared-core"))
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.material3)
                implementation(libs.jetbrains.compose.material.icons.extended)
                implementation(libs.jetbrains.compose.material3.adaptive)
            }
        }
        getByName("desktopMain") {
            dependencies {
                implementation(compose.desktop.currentOs)
            }
        }
        commonTest {
            dependencies {
                implementation(libs.junit)
            }
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "io.github.lordofpolls.shellwave.shared.ui.resources"
}
