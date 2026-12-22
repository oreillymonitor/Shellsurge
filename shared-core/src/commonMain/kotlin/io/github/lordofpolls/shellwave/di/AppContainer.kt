package io.github.lordofpolls.shellwave.di

import io.github.lordofpolls.shellwave.core.db.ShellwaveDatabase
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import io.github.lordofpolls.shellwave.platform.PlatformClipboard
import io.github.lordofpolls.shellwave.platform.PlatformFileTransfer
import io.github.lordofpolls.shellwave.platform.PlatformLinkOpener
import io.github.lordofpolls.shellwave.platform.PlatformNotifier
import io.github.lordofpolls.shellwave.platform.SystemAppearanceProvider

/**
 * Manual compile-time DI graph for the platform-neutral core (T012, replaces Hilt).
 *
 * The database is supplied by a platform factory (Android framework SQLite in
 * `:app`, BundledSQLiteDriver on desktop) because the *driver* differs per platform;
 * everything above it - the database, its DAOs, and the preference store - is shared.
 * Android-only singletons (vault, gates, session machinery) are wired by the
 * Android container in `:app`, which delegates here for database/DAO/store access.
 * All properties are lazy singletons; construction order cannot deadlock because
 * there is no graph traversal at runtime - each lazy resolves its own dependencies.
 */
class AppContainer(
    private val databaseProvider: () -> ShellwaveDatabase,
    val keyValueStore: KeyValueStore,
    val platformClipboard: PlatformClipboard,
    val platformLinkOpener: PlatformLinkOpener,
    val systemAppearance: SystemAppearanceProvider,
    val platformFileTransfer: PlatformFileTransfer,
    val platformNotifier: PlatformNotifier,
) {
    val database: ShellwaveDatabase by lazy { databaseProvider() }

    val hostDao by lazy { database.hostDao() }
    val credentialDao by lazy { database.credentialDao() }
    val terminalProfileDao by lazy { database.terminalProfileDao() }
    val colorSchemeDao by lazy { database.colorSchemeDao() }
    val keyBarLayoutDao by lazy { database.keyBarLayoutDao() }
    val scriptDao by lazy { database.scriptDao() }
    val scriptRunDao by lazy { database.scriptRunDao() }
    val portForwardDao by lazy { database.portForwardDao() }
    val groupDao by lazy { database.groupDao() }
}
