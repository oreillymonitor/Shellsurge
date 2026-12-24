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
val generatedVersionResDir = layout.buildDirectory.dir("generated/versionRes")
val generateDesktopVersionResource = tasks.register("generateDesktopVersionResource") {
    val outDir = generatedVersionResDir
    val version = provider { compose.desktop.application.nativeDistributions.packageVersion ?: "dev" }
    inputs.property("packageVersion", version)
    outputs.dir(outDir)
    doLast {
        val target = outDir.get().file("shellsurge-version.txt").asFile
        target.parentFile.mkdirs()
        target.writeText(version.get())
    }
}

kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    sourceSets {
        getByName("desktopMain") {
            resources.srcDir(generateDesktopVersionResource)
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
                runtimeOnly(libs.slf4j.simple)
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
        jvmArgs(
            "-Dsun.java2d.uiScale.enabled=true",
            "-Dawt.useSystemAAFontSettings=on",
            "-Dswing.aatext=true",
            "-Dorg.slf4j.simpleLogger.defaultLogLevel=warn",
            "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED",
            "--enable-native-access=ALL-UNNAMED",
        )
        nativeDistributions {
            modules("java.net.http", "jdk.httpserver")
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb,
            )
            packageName = "ShellSurge"
            packageVersion = "2.0.0"
            description = "Native Linux desktop SSH client (Flatpak is the primary distribution)"
            vendor = "oreillymonitor"
        }
    }
}

val tsbridgeSourceDir = rootProject.file("tailscale-bridge")
val tsbridgeOutput = layout.buildDirectory.file("tsbridge/shellsurge-tsbridge")

val buildTsbridge = tasks.register<Exec>("buildTsbridge") {
    group = "build"
    description = "Compiles the native Linux shellsurge-tsbridge daemon for embedded Tailscale."
    workingDir = tsbridgeSourceDir
    inputs.files(
        fileTree(tsbridgeSourceDir) {
            exclude("build/**")
        },
    )
    outputs.file(tsbridgeOutput)
    environment("GOTOOLCHAIN", "auto")
    environment("CGO_ENABLED", "1")
    val outFile = tsbridgeOutput
    doFirst {
        outFile.get().asFile.parentFile.mkdirs()
    }
    commandLine(
        "go",
        "build",
        "-tags",
        "ts_omit_logtail",
        "-trimpath",
        "-o",
        tsbridgeOutput.get().asFile.absolutePath,
        "./cmd/tsbridge",
    )
}

tasks.withType<JavaExec>().matching { it.name == "run" }.configureEach {
    dependsOn(buildTsbridge)
    val outFile = tsbridgeOutput
    doFirst {
        systemProperty("shellsurge.tsbridge.bin", outFile.get().asFile.absolutePath)
        systemProperty("sun.java2d.uiScale.enabled", "true")
        systemProperty("awt.useSystemAAFontSettings", "on")
        systemProperty("swing.aatext", "true")
        systemProperty("org.slf4j.simpleLogger.defaultLogLevel", "warn")
    }
    jvmArgs(
        "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED",
        "--enable-native-access=ALL-UNNAMED",
    )
}
