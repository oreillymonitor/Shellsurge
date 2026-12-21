package io.github.lordofpolls.shellwave.core.db

import android.content.Context
import androidx.room.Room

/**
 * Android database builder (T008). Defaults to Room's framework SQLite driver on
 * Android exactly as the old app-local DatabaseModule did - the driver choice is
 * per-platform, the schema and migrations are shared.
 */
fun createShellwaveDatabase(context: Context): ShellwaveDatabase =
    Room.databaseBuilder(
        context,
        ShellwaveDatabase::class.java,
        ShellwaveDatabase.DATABASE_NAME,
    )
        .addMigrations(*ALL_MIGRATIONS.toTypedArray())
        .build()
