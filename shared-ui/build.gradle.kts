@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

import org.jetbrains.compose.resources.ResourcesExtension.ResourceClassGeneration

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
                implementation(libs.jetbrains.compose.components.resources)
            }
        }
        getByName("androidMain") {
            dependencies {
                implementation(project(":terminal-core"))
            }
        }
        getByName("desktopMain") {
            dependencies {
                implementation(project(":terminal-core-jvm-shim"))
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

// Merge static composeResources with the generated NOTICE file inside build/ so
// regenerating notice.txt never dirties a tracked source file (T013).
val generatedComposeResDir = layout.buildDirectory.dir("generated/composeResources")
val prepareSharedComposeResources =
    tasks.register<Sync>("copyNoticeToRes") {
        from(layout.projectDirectory.dir("src/commonMain/composeResources")) {
            exclude("files/notice.txt")
        }
        from(rootProject.file("NOTICE")) {
            into("files")
            rename { "notice.txt" }
        }
        into(generatedComposeResDir)
    }

compose.resources {
    publicResClass = true
    generateResClass = ResourceClassGeneration.Always
    packageOfResClass = "io.github.lordofpolls.shellwave.shared.ui.resources"
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(prepareSharedComposeResources.map { it.destinationDir }),
    )
}
