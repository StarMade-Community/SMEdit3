#!/usr/bin/env bash
# Manual GitHub release: builds the fat jar + a native installer for THIS OS and
# publishes them as release v<version>. Mirrors .github/workflows/release.yml.
#
#   scripts/release.sh 3.0.1            # build + publish
#   NO_PUBLISH=1 scripts/release.sh 3.0.1   # build only, into dist/
#   ALLOW_DIRTY=1 ...                   # release with uncommitted changes
#
# Run it again on another OS with the same version to add that OS's installer
# to the existing release.
set -euo pipefail

[[ $# -eq 1 ]] || { echo "usage: $0 <version>   e.g. $0 3.0.1" >&2; exit 1; }
VERSION="${1#v}"
TAG="v$VERSION"
# jpackage only accepts 1-3 dot-separated integers (no -beta suffixes).
[[ "$VERSION" =~ ^[1-9][0-9]*(\.[0-9]+){0,2}$ ]] || { echo "bad version: $VERSION (want e.g. 3.0.1)" >&2; exit 1; }

cd "$(dirname "$0")/.."

if [[ -z "${ALLOW_DIRTY:-}" && -n "$(git status --porcelain)" ]]; then
  echo "working tree is dirty; commit first or set ALLOW_DIRTY=1" >&2; exit 1
fi
command -v jpackage >/dev/null || { echo "jpackage not on PATH (need a JDK 25)" >&2; exit 1; }
[[ -n "${NO_PUBLISH:-}" ]] || command -v gh >/dev/null || { echo "gh CLI not found" >&2; exit 1; }

case "$(uname -s)" in
  Darwin) TYPE=dmg; ICON=icns; EXTRA=() ;;
  Linux)  TYPE=deb; ICON=png; EXTRA=(--linux-shortcut --linux-menu-group Development) ;;
  MINGW*|MSYS*|CYGWIN*)
    TYPE=msi; ICON=ico
    # Same upgrade UUID as CI so the .msi upgrades existing installs in place.
    EXTRA=(--win-menu --win-shortcut --win-dir-chooser --win-upgrade-uuid e5383064-7499-4406-ad95-d61d3acec1de) ;;
  *) echo "unsupported OS: $(uname -s)" >&2; exit 1 ;;
esac

rm -rf dist build/libs
./gradlew jar -PreleaseVersion="$VERSION" --no-daemon
JAR="build/libs/SMEdit-$VERSION.jar"

# --jlink-options keeps bin/java in the bundled runtime (GpuOffload relaunches through it).
jpackage \
  --type "$TYPE" \
  --name SMEdit \
  --app-version "$VERSION" \
  --input build/libs \
  --main-jar "SMEdit-$VERSION.jar" \
  --main-class smc.smedit.SMEdit \
  --icon "packaging/SMEdit.$ICON" \
  --java-options -Xmx8g \
  --java-options --enable-native-access=ALL-UNNAMED \
  --jlink-options "--strip-debug --no-man-pages --no-header-files" \
  --dest dist \
  ${EXTRA[@]+"${EXTRA[@]}"}
cp "$JAR" dist/

echo "Packaged:"; ls -1 dist
[[ -z "${NO_PUBLISH:-}" ]] || exit 0

if gh release view "$TAG" >/dev/null 2>&1; then
  gh release upload "$TAG" dist/* --clobber
else
  gh release create "$TAG" dist/* --target "$(git rev-parse HEAD)" --title "SMEdit $VERSION" --generate-notes
fi
echo "Published $TAG"
