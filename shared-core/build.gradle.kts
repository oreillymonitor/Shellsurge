@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.ksp)
}

// KMP shared domain core (specs/001-linux-desktop-client, T004): sshj engine, Room v12
// schema/DAOs/migrations, pure terminal parsers, and platform abstractions. Android
// (:app) consumes the androidTarget; Linux Desktop consumes the jvm("desktop") target.
kotlin {
    android {
        namespace = "io.github.lordofpolls.shellwave.shared.core"
        compileSdk = 37
        minSdk = 31
        // SshConnection (moved with T021) references R (notification icon) and
        // BuildConfig.DEBUG log gating from this module now.
        androidResources {
            enable = true
        }
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
        withHostTest {}
    }
    jvm("desktop")

    sourceSets {
        getByName("androidMain") {
            dependencies {
                implementation(project(":terminal-core"))
                // Android-only vault stack moved with T030/T031 (VaultCrypto, BiometricGate,
                // CredentialVault, HardwareKey). Desktop never sees these.
                implementation(libs.androidx.biometric)
                implementation(libs.androidx.fragment.ktx)
                implementation(libs.androidx.core)
                // NanoClientManager (moved with T021) talks to ML Kit Gemini Nano.
                implementation(libs.mlkit.genai.prompt)
                // ProcessLifecycleOwner used by SessionAlerts (moved with T021).
                implementation(libs.androidx.lifecycle.process)
            }
        }
        commonMain {
            dependencies {
                implementation(libs.androidx.room.runtime)
                implementation(libs.bouncycastle.bcprov)
                implementation(libs.sshj)
                implementation(libs.slf4j.api)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        getByName("desktopMain") {
            dependencies {
                implementation(project(":terminal-core-jvm-shim"))
                implementation(libs.kotlinx.coroutines.swing)
                // Desktop-only so Android keeps framework SQLite without bundling ~2.7 MB of native JNI .so libs.
                implementation(libs.androidx.sqlite.bundled)
            }
        }
        commonTest {
            dependencies {
                implementation(libs.junit)
            }
        }
    }
}

dependencies {
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspDesktop", libs.androidx.room.compiler)
}

// Single exported-schema location for both platforms (moved from app/schemas with the
// database in T008). Android MigrationTestHelper reads these JSONs from test assets -
// see the androidTest assets wiring in app/build.gradle.kts.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
