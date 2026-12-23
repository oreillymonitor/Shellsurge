#!/usr/bin/env bash
# Prints the versions declared across Android, desktop, and Flatpak metadata, as shell assignments:

set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

gradle_file='app/build.gradle.kts'
desktop_gradle_file='desktop/build.gradle.kts'
metainfo_file='flatpak/io.github.oreillymonitor.shellsurge.metainfo.xml'

name=$(awk -F'"' '/^[[:space:]]*versionName[[:space:]]*=/ { print $2; exit }' "$gradle_file")
code=$(awk -F'=' '/^[[:space:]]*versionCode[[:space:]]*=/ { gsub(/[^0-9]/, "", $2); print $2; exit }' "$gradle_file")
desktop_name=$(awk -F'"' '/^[[:space:]]*packageVersion[[:space:]]*=/ { print $2; exit }' "$desktop_gradle_file")
metainfo_version=$(awk '/<release[[:space:]]+version="/ { sub(/.*version="/, ""); sub(/".*/, ""); print; exit }' "$metainfo_file")

if [[ ! $name =~ ^[0-9]+(\.[0-9]+)+$ || ! $code =~ ^[0-9]+$ ]]; then
    echo "version: could not read versionName/versionCode from $gradle_file" >&2
    exit 1
fi

if [[ ! $desktop_name =~ ^[0-9]+(\.[0-9]+)+$ ]]; then
    echo "version: could not read packageVersion from $desktop_gradle_file" >&2
    exit 1
fi

if [[ ! $metainfo_version =~ ^[0-9]+(\.[0-9]+)+$ ]]; then
    echo "version: could not read top <release version=...> from $metainfo_file" >&2
    exit 1
fi

printf 'name=%s\ncode=%s\ndesktop_name=%s\nmetainfo_version=%s\n' \
    "$name" "$code" "$desktop_name" "$metainfo_version"
