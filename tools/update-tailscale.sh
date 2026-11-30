#!/usr/bin/env bash
set -euo pipefail

usage() {
    cat <<'EOF'
Usage: tools/update-tailscale.sh [OPTIONS]

Check or bump the embedded Tailscale Go module (tailscale-bridge/go.mod) to the
latest published stable release from pkgs.tailscale.com/stable.

Options:
  --check              Print current=..., latest=..., needs_update=true|false and exit
  --version VERSION    Target a specific Tailscale version (e.g. v1.104.7)
  --no-aar             Skip rebuilding app/libs/tailscale-bridge.aar
  --skip-tests         Skip running Go unit tests after updating go.mod/go.sum
  -h, --help           Show this help message
EOF
}

REPO_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
BRIDGE_DIR="$REPO_ROOT/tailscale-bridge"
GO_MOD="$BRIDGE_DIR/go.mod"
STABLE_FEED_URL="https://pkgs.tailscale.com/stable/?mode=json"

check_only=false
no_aar=false
skip_tests=false
explicit_version=""

while [[ $# -gt 0 ]]; do
    case "$1" in
        --check)
            check_only=true
            shift
            ;;
        --version)
            if [[ $# -lt 2 || -z "${2:-}" ]]; then
                echo "error: --version requires an argument" >&2
                exit 2
            fi
            explicit_version="$2"
            shift 2
            ;;
        --no-aar)
            no_aar=true
            shift
            ;;
        --skip-tests)
            skip_tests=true
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "error: unknown option: $1" >&2
            usage >&2
            exit 2
            ;;
    esac
done

if [[ ! -f "$GO_MOD" ]]; then
    echo "error: missing $GO_MOD" >&2
    exit 1
fi

current=$(awk '/^[[:space:]]*tailscale\.com[[:space:]]+v/ { print $2; exit }' "$GO_MOD")
if [[ -z "$current" ]]; then
    echo "error: could not parse tailscale.com version from $GO_MOD" >&2
    exit 1
fi

if [[ -n "$explicit_version" ]]; then
    target="${explicit_version# }"
    target="${target% }"
    [[ "$target" == v* ]] || target="v$target"
    if [[ ! "$target" =~ ^v[0-9]+\.[0-9]+\.[0-9]+([-.][0-9A-Za-z.+-]+)?$ ]]; then
        echo "error: invalid Tailscale version '$explicit_version' (expected vX.Y.Z)" >&2
        exit 2
    fi
else
    feed_json=$(curl -fsSL "$STABLE_FEED_URL")
    target=$(python3 -c '
import json, sys
data = json.load(sys.stdin)
ver = str(data.get("TarballsVersion") or "").strip()
if not ver:
    sys.exit("error: TarballsVersion missing from Tailscale stable feed")
print(ver if ver.startswith("v") else "v" + ver)
' <<<"$feed_json")
fi

needs_update=$(python3 -c '
import re, sys

current, target, explicit = sys.argv[1], sys.argv[2], sys.argv[3] == "true"

def parse_base(v: str):
    m = re.match(r"^v?(\d+)\.(\d+)\.(\d+)(?:-(.+))?$", v.strip())
    if not m:
        raise ValueError(f"Unrecognized version format: {v}")
    return (int(m.group(1)), int(m.group(2)), int(m.group(3))), m.group(4) or ""

if explicit:
    print("true" if target != current else "false")
else:
    cur_base, cur_pre = parse_base(current)
    tgt_base, tgt_pre = parse_base(target)
    if tgt_base != cur_base:
        print("true" if tgt_base > cur_base else "false")
    elif cur_pre and not tgt_pre:
        print("true")
    else:
        print("false")
' "$current" "$target" "$([[ -n "$explicit_version" ]] && echo true || echo false)")

if [[ "$check_only" == true ]]; then
    echo "current=$current"
    echo "latest=$target"
    echo "needs_update=$needs_update"
    exit 0
fi

if [[ "$needs_update" != "true" ]]; then
    echo "tailscale-bridge is already at $current (target: $target); nothing to do."
    exit 0
fi

echo "Updating tailscale.com: $current -> $target"
export GOTOOLCHAIN=auto

(
    cd "$BRIDGE_DIR"
    go get "tailscale.com@${target}"
    go mod tidy
)

if [[ "$skip_tests" != true ]]; then
    echo "Running tailscale-bridge Go unit tests..."
    (
        cd "$BRIDGE_DIR"
        go test -v ./...
    )
fi

if [[ "$no_aar" != true ]]; then
    if [[ -z "${ANDROID_HOME:-}" ]]; then
        if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
            export ANDROID_HOME="$ANDROID_SDK_ROOT"
        elif [[ -f "$REPO_ROOT/local.properties" ]]; then
            sdk_dir=$(awk -F= '/^sdk\.dir=/{print $2; exit}' "$REPO_ROOT/local.properties" | tr -d '\r')
            [[ -n "$sdk_dir" ]] && export ANDROID_HOME="$sdk_dir"
        elif [[ -d "$HOME/Android/Sdk" ]]; then
            export ANDROID_HOME="$HOME/Android/Sdk"
        fi
    fi

    if [[ -z "${ANDROID_HOME:-}" || ! -d "$ANDROID_HOME" ]]; then
        echo "error: ANDROID_HOME is not set and could not be auto-detected" >&2
        exit 1
    fi

    if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
        ndk_path=$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -n 1 || true)
        if [[ -z "$ndk_path" ]]; then
            echo "error: no NDK found under $ANDROID_HOME/ndk" >&2
            exit 1
        fi
        export ANDROID_NDK_HOME="$ndk_path"
    fi

    if [[ -z "${JAVA_HOME:-}" && -d "$HOME/.local/share/jdk-25" ]]; then
        export JAVA_HOME="$HOME/.local/share/jdk-25"
    fi

    export CGO_LDFLAGS="-Wl,-z,max-page-size=16384"
    export PATH="$(go env GOPATH)/bin:$PATH"

    echo "Rebuilding app/libs/tailscale-bridge.aar..."
    (
        cd "$BRIDGE_DIR"
        go install golang.org/x/mobile/cmd/gomobile@latest
        go install golang.org/x/mobile/cmd/gobind@latest
        gomobile init
        mkdir -p "$REPO_ROOT/app/libs"
        gomobile bind -v \
            -target=android/arm64,android/amd64 \
            -androidapi 31 \
            -javapkg=io.github.lordofpolls.shellwave.tailscale \
            -ldflags="-s -w -extldflags=-Wl,-z,max-page-size=16384" \
            -o ../app/libs/tailscale-bridge.aar \
            .
    )
    test -s "$REPO_ROOT/app/libs/tailscale-bridge.aar"
fi

echo "Done: tailscale.com updated to $target."
