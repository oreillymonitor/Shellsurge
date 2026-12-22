#!/bin/sh
# ShellSurge Flatpak launcher (T054): runs the jlink-trimmed Compose distributable
# staged at /app/shellsurge (its bundled runtime needs no JDK extension at install
# time). Extra args (e.g. an ssh:// URI from the desktop entry's %u) pass through to
# the single-instance guard.
# DISPLAY fallback: some session types reach the sandbox with the X11 socket present
# but DISPLAY unset; AWT dies headless without it. Point DISPLAY at the first socket.
if [ -z "$DISPLAY" ]; then
  for n in 0 1 2; do
    if [ -S "/tmp/.X11-unix/X$n" ]; then
      DISPLAY=":$n"
      export DISPLAY
      break
    fi
  done
fi
exec /app/shellsurge/bin/ShellSurge "$@"
