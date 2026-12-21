package io.github.lordofpolls.shellwave.core.db

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    // The database class, entities, DAOs and migrations now live in :shared-core
    // (T008); this module only adapts its Android builder to Hilt.
    fun provideDatabase(@ApplicationContext context: Context): ShellwaveDatabase =
        createShellwaveDatabase(context)

    @Provides
    fun provideHostDao(db: ShellwaveDatabase) = db.hostDao()

    @Provides
    fun provideCredentialDao(db: ShellwaveDatabase) = db.credentialDao()

    @Provides
    fun provideTerminalProfileDao(db: ShellwaveDatabase) = db.terminalProfileDao()

    @Provides
    fun provideColorSchemeDao(db: ShellwaveDatabase) = db.colorSchemeDao()

    @Provides
    fun provideKeyBarLayoutDao(db: ShellwaveDatabase) = db.keyBarLayoutDao()

    @Provides
    fun provideScriptDao(db: ShellwaveDatabase) = db.scriptDao()

    @Provides
    fun provideScriptRunDao(db: ShellwaveDatabase) = db.scriptRunDao()

    @Provides
    fun providePortForwardDao(db: ShellwaveDatabase) = db.portForwardDao()

    @Provides
    fun provideGroupDao(db: ShellwaveDatabase) = db.groupDao()
}
