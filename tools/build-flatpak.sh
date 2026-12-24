#!/usr/bin/env bash
#
# Builds a local x86_64 ShellSurge Flatpak bundle matching .github/workflows/release.yml.
# Uses a temporary directory for flatpak-builder state, repo, and build-dir so no
# intermediate artifacts pollute the repository.

set -euo pipefail

repo_root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
cd "$repo_root"

app_id='io.github.oreillymonitor.shellsurge'
manifest='flatpak/io.github.oreillymonitor.shellsurge.yml'
metainfo='flatpak/io.github.oreillymonitor.shellsurge.metainfo.xml'
runtime_ref='org.freedesktop.Platform//26.08'
sdk_ref='org.freedesktop.Sdk//26.08'

install_bundle=0
keep_prebuilt=0
output_bundle='shellsurge-dev-x86_64.flatpak'

usage() {
    cat <<EOF
Usage: tools/build-flatpak.sh [options]

Options:
  --install         Install/reinstall the built bundle for the current user
  --output <path>   Output .flatpak path (default: $output_bundle)
  --keep-prebuilt   Keep flatpak/prebuilt/ after the build finishes
  -h, --help        Show this help and exit
EOF
}

die() {
    echo "build-flatpak: $*" >&2
    exit 1
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --install)
            install_bundle=1
            shift
            ;;
        --output)
            [[ $# -ge 2 ]] || die "--output requires a path argument"
            output_bundle=$2
            shift 2
            ;;
        --keep-prebuilt)
            keep_prebuilt=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            die "unknown argument: $1 (try --help)"
            ;;
    esac
done

for cmd in go flatpak flatpak-builder; do
    command -v "$cmd" >/dev/null 2>&1 || die "'$cmd' is not on PATH"
done

flatpak remote-add --user --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo

missing_refs=()
for ref in "$runtime_ref" "$sdk_ref"; do
    if ! flatpak info --user "$ref" >/dev/null 2>&1 && ! flatpak info "$ref" >/dev/null 2>&1; then
        missing_refs+=("$ref")
    fi
done
if [[ ${#missing_refs[@]} -gt 0 ]]; then
    echo "build-flatpak: installing missing runtimes: ${missing_refs[*]}"
    flatpak install --user -y flathub "${missing_refs[@]}"
fi

tmpdir=$(mktemp -d)
cleanup() {
    rm -rf "$tmpdir"
    if [[ $keep_prebuilt -eq 0 ]]; then
        rm -rf flatpak/prebuilt
    fi
}
trap cleanup EXIT

echo "build-flatpak: building :desktop:createDistributable"
./gradlew --no-daemon :desktop:createDistributable

echo "build-flatpak: staging flatpak/prebuilt/"
rm -rf flatpak/prebuilt && mkdir -p flatpak/prebuilt
cp -r desktop/build/compose/binaries/main/app/ShellSurge flatpak/prebuilt/shellsurge
# ts_omit_logtail keeps tsnet's logtail uploads (login URLs, hostnames) out of the binary.
# Default GOTOOLCHAIN=auto so distros shipping GOTOOLCHAIN=local (e.g. Fedora) still honor go.mod.
(cd tailscale-bridge && GOTOOLCHAIN="${GOTOOLCHAIN:-auto}" go build -tags ts_omit_logtail -trimpath -ldflags="-s -w" -o ../flatpak/prebuilt/shellsurge-tsbridge ./cmd/tsbridge)

if command -v appstreamcli >/dev/null 2>&1; then
    echo "build-flatpak: validating AppStream metadata"
    appstreamcli validate --pedantic "$metainfo"
else
    echo "build-flatpak: appstreamcli not found, skipping pedantic metadata check" >&2
fi

echo "build-flatpak: running flatpak-builder"
flatpak-builder --user --force-clean \
    --state-dir="$tmpdir/state" \
    --repo="$tmpdir/repo" \
    "$tmpdir/build-dir" \
    "$manifest"

echo "build-flatpak: exporting bundle to $output_bundle"
flatpak build-bundle "$tmpdir/repo" "$output_bundle" "$app_id"

ls -lh "$output_bundle"

if [[ $install_bundle -eq 1 ]]; then
    echo "build-flatpak: installing $output_bundle for current user"
    flatpak install --user --reinstall -y "$output_bundle"
    flatpak info "$app_id"
fi
