plugins {
    `java-library`
}

// Desktop-only shim (specs/001-linux-desktop-client, T003/T007): compiles the vendored
// terminal-core sources untouched against tiny JVM replacements for the four android.*
// classes they reference (android.view.KeyEvent, android.graphics.Color,
// android.util.Base64, android.util.Log). terminal-core/ itself is never modified -
// tools/check-invariants.sh enforces that.
// No toolchain block on purpose (see settings.gradle.kts): builds run on the host JDK
// and pin bytecode level here, exactly like :app and :terminal-core.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

sourceSets {
    main {
        java {
            srcDirs(
                "src/main/java",
                // The vendored emulator sources, compiled in place.
                "../terminal-core/src/main/java",
            )
        }
    }
}

dependencies {
    api(libs.slf4j.api)
}
