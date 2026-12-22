package io.github.lordofpolls.shellwave.di

import io.github.lordofpolls.shellwave.core.db.DesktopDatabaseFactory
import io.github.lordofpolls.shellwave.platform.DesktopKeyValueStore
import io.github.lordofpolls.shellwave.platform.DesktopFileTransfer
import io.github.lordofpolls.shellwave.platform.DesktopPlatformClipboard
import io.github.lordofpolls.shellwave.platform.DesktopPlatformNotifier
import io.github.lordofpolls.shellwave.platform.DesktopPlatformLinkOpener
import io.github.lordofpolls.shellwave.platform.DesktopSystemAppearanceProvider
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The shared container hands out one database (and therefore one DAO set) per instance. */
class AppContainerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun daosComeFromTheSingleDatabaseInstance() {
        val dbFile = File(tmp.root, "shellwave.db")
        val container = AppContainer(
            databaseProvider = { DesktopDatabaseFactory.create(dbFile) },
            keyValueStore = DesktopKeyValueStore(File(tmp.root, "prefs.json")),
            platformClipboard = DesktopPlatformClipboard(),
            platformLinkOpener = DesktopPlatformLinkOpener(),
            systemAppearance = DesktopSystemAppearanceProvider(),
            platformFileTransfer = DesktopFileTransfer(),
            platformNotifier = DesktopPlatformNotifier(),
        )
        try {
            assertSame(container.database, container.database)
            assertSame(container.hostDao, container.hostDao)
            assertSame(container.scriptDao, container.scriptDao)
            container.keyValueStore.putString("k", "v")
            assertTrue(container.keyValueStore.getString("k", null) == "v")
        } finally {
            container.database.close()
        }
    }
}
