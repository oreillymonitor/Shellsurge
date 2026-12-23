#!/usr/bin/env bash
#
# Prepares a release: bumps the version and rewrites CHANGELOG.md

set -euo pipefail

repo_root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
cd "$repo_root"

gradle_file='app/build.gradle.kts'
desktop_gradle_file='desktop/build.gradle.kts'
metainfo_file='flatpak/io.github.oreillymonitor.shellsurge.metainfo.xml'
changelog_file='CHANGELOG.md'

die() {
    echo "prepare-release: $*" >&2
    exit 1
}

version=${1-}
[[ -n $version ]] || die "usage: tools/prepare-release.sh <version>, e.g. 1.2.0"
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] ||
    die "'$version' is not major.minor.patch - the release workflow only triggers on those"

command -v git-cliff >/dev/null 2>&1 ||
    die "git-cliff is not on PATH - see https://git-cliff.org"

git diff --quiet && git diff --cached --quiet ||
    die "working tree has uncommitted changes - commit or stash them first"

! git rev-parse -q --verify "refs/tags/$version" >/dev/null ||
    die "tag $version already exists"

! grep -qF "<release version=\"$version\"" "$metainfo_file" ||
    die "$metainfo_file already contains a <release version=\"$version\"> entry"

eval "$(tools/version.sh)"
current_name=$name current_code=$code

IFS=. read -r major minor patch <<<"$version"
code=$((10#$major * 10000 + 10#$minor * 100 + 10#$patch))

((code > current_code)) ||
    die "versionCode $code is not above the current $current_code - Android will not treat $version as an update to $current_name"

echo "prepare-release: $current_name ($current_code) -> $version ($code)"

tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT

awk -v name="$version" -v code="$code" '
    !seen_code && /^[[:space:]]*versionCode[[:space:]]*=/ { sub(/=.*/, "= " code); seen_code = 1 }
    !seen_name && /^[[:space:]]*versionName[[:space:]]*=/ { sub(/=.*/, "= \"" name "\""); seen_name = 1 }
    { print }
    END { if (!seen_code || !seen_name) exit 1 }
' "$gradle_file" >"$tmp" || die "could not find versionCode/versionName in $gradle_file"
cat "$tmp" >"$gradle_file"

awk -v name="$version" '
    !seen_desktop && /^[[:space:]]*packageVersion[[:space:]]*=/ { sub(/=.*/, "= \"" name "\""); seen_desktop = 1 }
    { print }
    END { if (!seen_desktop) exit 1 }
' "$desktop_gradle_file" >"$tmp" || die "could not find packageVersion in $desktop_gradle_file"
cat "$tmp" >"$desktop_gradle_file"

release_date=$(date -u +%Y-%m-%d)
awk -v version="$version" -v date="$release_date" '
    { print }
    !inserted && /^[[:space:]]*<releases>[[:space:]]*$/ {
        print "    <release version=\"" version "\" date=\"" date "\">"
        print "      <url type=\"details\">https://github.com/oreillymonitor/Shellsurge/releases/tag/" version "</url>"
        print "    </release>"
        inserted = 1
    }
    END { if (!inserted) exit 1 }
' "$metainfo_file" >"$tmp" || die "could not find <releases> in $metainfo_file"
cat "$tmp" >"$metainfo_file"

if command -v appstreamcli >/dev/null 2>&1; then
    appstreamcli validate --pedantic "$metainfo_file"
fi

git-cliff --config cliff.toml --tag "$version" >"$tmp"
printf '%s\n' "$(cat "$tmp")" >"$changelog_file"

cat <<EOF

Written:
  $gradle_file                 versionName $version, versionCode $code
  $desktop_gradle_file         packageVersion $version
  $metainfo_file   <release version="$version" date="$release_date">
  $changelog_file

Review the diff, then \`just release\` - or, without just:
  git add $gradle_file $desktop_gradle_file $metainfo_file $changelog_file
  git commit -m 'chore(release): $version'
  git tag $version
  git push origin --atomic HEAD $version

Pushing the tag builds the signed APK and Flatpak bundle and publishes the GitHub release with these notes attached.
EOF
