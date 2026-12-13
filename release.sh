#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT_DIR"

die() { printf 'release: %s\n' "$1" >&2; exit 1; }

command -v git >/dev/null || die "git is required"
command -v gh >/dev/null || die "Install GitHub CLI (brew install gh), then run gh auth login"
command -v shasum >/dev/null || die "shasum is required"
[[ "$(uname -s)" == "Darwin" ]] || die "Run this script on macOS"
gh auth status >/dev/null 2>&1 || die "Sign in to GitHub CLI first with gh auth login"

REMOTE_URL="$(git remote get-url origin 2>/dev/null)" || die "origin must point to the GitHub repository"
if [[ "$REMOTE_URL" =~ github\.com[:/]([^/]+)/([^/.]+)(\.git)?$ ]]; then
    REPOSITORY="${BASH_REMATCH[1]}/${BASH_REMATCH[2]}"
else
    die "origin must be a GitHub URL"
fi

BRANCH="$(git branch --show-current)"
[[ -n "$BRANCH" ]] || die "Check out a branch before releasing"
DIRTY_FILES="$(git status --porcelain | awk 'substr($0, 4) !~ /(^|\/)\.DS_Store$/')"
[[ -z "$DIRTY_FILES" ]] || die "Commit or stash changes before releasing"

CURRENT_VERSION="$(tr -d '[:space:]' < VERSION)"
[[ "$CURRENT_VERSION" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]] || die "VERSION must contain MAJOR.MINOR.PATCH"
MAJOR="${BASH_REMATCH[1]}"
MINOR="${BASH_REMATCH[2]}"
PATCH="${BASH_REMATCH[3]}"
NEXT_VERSION="$MAJOR.$MINOR.$((PATCH + 1))"
TAG="v$NEXT_VERSION"

if git ls-remote --exit-code --tags origin "refs/tags/$TAG" >/dev/null 2>&1; then
    die "tag $TAG already exists"
fi
if gh release view "$TAG" --repo "$REPOSITORY" >/dev/null 2>&1; then
    die "release $TAG already exists"
fi

VERSION_CHANGED=0
COMMITTED=0
restore_version() {
    if [[ "$VERSION_CHANGED" == 1 && "$COMMITTED" == 0 ]]; then
        git checkout -- VERSION >/dev/null 2>&1 || true
    fi
}
trap restore_version EXIT

printf '%s\n' "$NEXT_VERSION" > VERSION
VERSION_CHANGED=1

./gradlew -PlauncherVersion="$NEXT_VERSION" :app:assembleDebug

OUTPUT_DIR="$ROOT_DIR/app/build/release"
mkdir -p "$OUTPUT_DIR"
APK_SOURCE="$ROOT_DIR/app/build/outputs/apk/debug/app-debug.apk"
APK_ASSET="$OUTPUT_DIR/Launcher-$TAG.apk"
cp "$APK_SOURCE" "$APK_ASSET"
(cd "$OUTPUT_DIR" && shasum -a 256 "$(basename "$APK_ASSET")" > SHA256SUMS.txt)
APK_HASH="$(shasum -a 256 "$APK_ASSET" | cut -d ' ' -f 1)"
UPDATE_MANIFEST="$OUTPUT_DIR/update.json"
cat > "$UPDATE_MANIFEST" <<EOF
{
  "version": "$NEXT_VERSION",
  "apk_name": "Launcher-$TAG.apk",
  "apk_url": "https://github.com/$REPOSITORY/releases/download/$TAG/Launcher-$TAG.apk",
  "sha256": "$APK_HASH"
}
EOF

git add VERSION
git commit -m "Release $TAG"
COMMITTED=1
git tag -a "$TAG" -m "Launcher $TAG"
git push origin "$BRANCH"
git push origin "$TAG"

gh release create "$TAG" \
    "$APK_ASSET" \
    "$OUTPUT_DIR/SHA256SUMS.txt" \
    "$UPDATE_MANIFEST" \
    --repo "$REPOSITORY" \
    --verify-tag \
    --title "Launcher $TAG" \
    --generate-notes

printf 'Published https://github.com/%s/releases/tag/%s\n' "$REPOSITORY" "$TAG"
