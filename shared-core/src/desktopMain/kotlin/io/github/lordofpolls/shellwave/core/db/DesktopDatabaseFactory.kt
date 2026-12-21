package io.github.lordofpolls.shellwave.core.db

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File

/**
 * Linux desktop database builder (T009): same v12 schema and migrations as Android,
 * backed by androidx.sqlite-bundled at the XDG data path
 * (`$XDG_DATA_HOME/shellsurge/shellwave.db`; inside Flatpak under
 * `~/.var/app/io.github.oreillymonitor.shellsurge/data/shellsurge/`).
 */
object DesktopDatabaseFactory {
    fun create(dbFile: File): ShellwaveDatabase {
        dbFile.parentFile?.mkdirs()
        return Room.databaseBuilder<ShellwaveDatabase>(name = dbFile.absolutePath)
            .setDriver(BundledSQLiteDriver())
            .addMigrations(*ALL_MIGRATIONS.toTypedArray())
            .build()
    }

    /** Default location: `$XDG_DATA_HOME/shellsurge/shellwave.db`, falling back to `~/.local/share`. */
    fun defaultFile(): File {
        val xdg = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
            ?: File(System.getProperty("user.home"), ".local/share").path
        return File(xdg, "shellsurge/${ShellwaveDatabase.DATABASE_NAME}")
    }
}
