@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// Linux desktop entry point (specs/001-linux-desktop-client, T006): Compose desktop
// Window, single-instance IPC, key capture, close confirmation. Packaged into the
// Flatpak by flatpak-builder invoking :desktop:createDistributable, which produces a
// jlink-trimmed Java 25 runtime - no JDK runtime extension at install time.
kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    sourceSets {
        getByName("desktopMain") {
            dependencies {
                implementation(project(":shared-core"))
                implementation(project(":shared-ui"))
                implementation(project(":terminal-core-jvm-shim"))
                implementation(compose.desktop.currentOs)
                implementation(libs.jetbrains.compose.material3)
                // :shared-ui declares the icon pack as `implementation`, so it is not visible here.
                implementation(libs.jetbrains.compose.material.icons.extended)
                // ShellwaveDatabase (from :shared-core) extends RoomDatabase; the supertype
                // must be on the desktop compile classpath to call close() on it.
                implementation(libs.androidx.room.runtime)
                implementation(libs.kotlinx.coroutines.swing)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.slf4j.api)
            }
        }
        getByName("desktopTest") {
            dependencies {
                implementation(libs.junit)
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "io.github.lordofpolls.shellwave.desktop.MainKt"
        nativeDistributions {
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb,
            )
            packageName = "ShellSurge"
            packageVersion = "1.16.16"
            description = "Native Linux desktop SSH client (Flatpak is the primary distribution)"
            vendor = "oreillymonitor"
        }
    }
}
