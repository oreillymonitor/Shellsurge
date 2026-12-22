#!/bin/sh
# ShellSurge Flatpak launcher (T054): runs the jlink-trimmed Compose distributable
# staged at /app/shellsurge (its bundled runtime needs no JDK extension at install
# time). Extra args (e.g. an ssh:// URI from the desktop entry's %u) pass through to
# the single-instance guard.
exec /app/shellsurge/bin/ShellSurge "$@"
