#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT_DIR"

die() { printf 'release: %s\n' "$1" >&2; exit 1; }

case "${1:-}" in
    "") RESUME=0 ;;
    --resume) RESUME=1 ;;
    *) die "Usage: ./release.sh [--resume]" ;;
esac
[[ "$#" -le 1 ]] || die "Usage: ./release.sh [--resume]"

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
[[ -z "$(git status --porcelain)" ]] || die "Commit or stash changes before releasing"

CURRENT_VERSION="$(tr -d '[:space:]' < VERSION)"
[[ "$CURRENT_VERSION" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || die "VERSION must contain MAJOR.MINOR.PATCH"
MAJOR="${BASH_REMATCH[1]}"
MINOR="${BASH_REMATCH[2]}"
PATCH="${BASH_REMATCH[3]}"
CURRENT_TAG="v$CURRENT_VERSION"
HEAD_SUBJECT="$(git log -1 --format=%s)"
if [[ "$RESUME" == 1 ]]; then
    [[ "$HEAD_SUBJECT" == "Release $CURRENT_TAG" ]] || die "Resume from the release commit for $CURRENT_TAG"
    NEXT_VERSION="$CURRENT_VERSION"
else
    if [[ "$HEAD_SUBJECT" == "Release $CURRENT_TAG" ]]; then
        DRAFT="$(gh release view "$CURRENT_TAG" --repo "$REPOSITORY" --json isDraft --jq .isDraft 2>/dev/null || true)"
        [[ "$DRAFT" == false ]] || die "Run ./release.sh --resume to finish $CURRENT_TAG before starting another release"
    fi
    NEXT_VERSION="$MAJOR.$MINOR.$((PATCH + 1))"
fi
TAG="v$NEXT_VERSION"

if [[ "$RESUME" == 1 ]]; then
    DRAFT="$(gh release view "$TAG" --repo "$REPOSITORY" --json isDraft --jq .isDraft 2>/dev/null || true)"
    if [[ "$DRAFT" == false ]]; then
        printf 'Already published https://github.com/%s/releases/tag/%s\n' "$REPOSITORY" "$TAG"
        exit 0
    fi
fi

VERSION_CHANGED=0
COMMITTED="$RESUME"
finish() {
    local status=$?
    if [[ "$status" != 0 ]]; then
        if [[ "$COMMITTED" == 1 ]]; then
            printf 'Resume %s with ./release.sh --resume\n' "$TAG" >&2
        elif [[ "$VERSION_CHANGED" == 1 ]]; then
            git restore --source=HEAD --staged --worktree -- VERSION
        fi
    fi
}
trap finish EXIT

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

if [[ "$RESUME" == 0 ]]; then
    VERSION_CHANGED=1
    printf '%s\n' "$NEXT_VERSION" > VERSION
    git add VERSION
    git commit -m "Release $TAG"
    COMMITTED=1
fi

if git show-ref --verify --quiet "refs/tags/$TAG"; then
    [[ "$(git rev-parse "refs/tags/$TAG^{commit}")" == "$(git rev-parse HEAD)" ]] ||
        die "Local tag $TAG points to a different commit"
else
    git tag -a "$TAG" -m "Launcher $TAG"
fi
git push --atomic origin "HEAD:refs/heads/$BRANCH" "refs/tags/$TAG"

DRAFT="$(gh release view "$TAG" --repo "$REPOSITORY" --json isDraft --jq .isDraft 2>/dev/null || true)"
if [[ -z "$DRAFT" ]]; then
    gh release create "$TAG" --repo "$REPOSITORY" --verify-tag --draft \
        --title "Launcher $TAG" --generate-notes
else
    [[ "$DRAFT" == true ]] || die "Release $TAG is already published"
fi

gh release upload "$TAG" "$APK_ASSET" "$OUTPUT_DIR/SHA256SUMS.txt" "$UPDATE_MANIFEST" \
    --repo "$REPOSITORY" --clobber
gh release edit "$TAG" --repo "$REPOSITORY" --draft=false

printf 'Published https://github.com/%s/releases/tag/%s\n' "$REPOSITORY" "$TAG"
