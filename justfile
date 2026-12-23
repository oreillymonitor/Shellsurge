# ShellSurge. `just` on its own lists what there is.
#
#   just hooks              install the pre-commit hook
#   just update-gogh        refresh bundled Gogh terminal themes from upstream
#   just update-tailscale   bump embedded Tailscale to latest stable and rebuild AAR
#   just flatpak [--install]  build (and optionally install) a local x86_64 Flatpak
#   just bump 1.11.0        rewrite the version and CHANGELOG.md from commit history
#   just notes              read what the release page will say
#   just release            commit, tag and push what bump wrote
#

set shell := ["bash", "-eu", "-o", "pipefail", "-c"]

release_branch := "master"

default:
    @just --list

# Install the pre-commit hook that runs the invariant checks and gitleaks
hooks:
    ln -sf ../../tools/pre-commit.sh .git/hooks/pre-commit

# Refresh the bundled offline Gogh terminal themes catalog
update-gogh:
    @tools/update-gogh-themes.py

# Bump embedded Tailscale to the latest stable release and rebuild the local AAR
update-tailscale *ARGS:
    @tools/update-tailscale.sh {{ ARGS }}

# Build (and optionally --install) a local x86_64 Flatpak bundle
flatpak *ARGS:
    @tools/build-flatpak.sh {{ ARGS }}

# Set the version and rewrite CHANGELOG.md
bump VERSION:
    @tools/prepare-release.sh {{ VERSION }}

# Print the release notes as the workflow would write them for the commits since the last tag.
notes:
    #!/usr/bin/env bash
    set -euo pipefail
    eval "$(tools/version.sh)"
    git-cliff --config cliff.toml --tag "$name" --unreleased --strip all

# Commit, tag and push the release `bump` prepared. This publishes.
release:
    #!/usr/bin/env bash
    set -euo pipefail

    eval "$(tools/version.sh)"
    if [[ $desktop_name != "$name" ]]; then
        echo "release: desktop/build.gradle.kts packageVersion ($desktop_name) != app versionName ($name) - run 'just bump <version>'" >&2
        exit 1
    fi
    if [[ $metainfo_version != "$name" ]]; then
        echo "release: flatpak metainfo top release ($metainfo_version) != app versionName ($name) - run 'just bump <version>'" >&2
        exit 1
    fi
    files=(
        app/build.gradle.kts
        desktop/build.gradle.kts
        flatpak/io.github.oreillymonitor.shellsurge.metainfo.xml
        CHANGELOG.md
    )

    branch=$(git branch --show-current)
    if [[ $branch != {{ release_branch }} ]]; then
        echo "release: on '$branch', not {{ release_branch }} - merge first, or see release_branch in the justfile" >&2
        exit 1
    fi

    if git rev-parse -q --verify "refs/tags/$name" >/dev/null; then
        echo "release: tag $name already exists - bump to a new version first" >&2
        exit 1
    fi

    pending=$(git status --porcelain -- "${files[@]}")
    if [[ -z $pending ]]; then
        echo "release: nothing to release - run 'just bump <version>' first" >&2
        exit 1
    fi

    echo
    echo "Releasing $name (versionCode $code) from $branch:"
    echo "$pending"
    echo
    echo "Only those files are committed; anything else you have modified stays put."
    echo "The tag push builds the signed APK and Flatpak bundle and publishes the release page."
    read -r -p "Go? [y/N] " reply
    if [[ $reply != [yY] ]]; then
        echo "release: stopped. Nothing committed, tagged or pushed."
        exit 0
    fi

    git add -- "${files[@]}"
    git commit -qm "chore(release): $name"
    git tag "$name"

    git push origin --atomic HEAD "$name"

    echo "release: pushed $name. The build is at https://github.com/oreillymonitor/Shellsurge/actions"
