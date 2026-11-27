#!/usr/bin/env sh
set -eu
# Self-bootstrapping launcher for environments where Gradle is not preinstalled.
# The official Gradle Wrapper JAR is not bundled in this assessment archive.
VERSION=8.12
BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/bootstrap/gradle-$VERSION"
GRADLE="$BASE/bin/gradle"
if [ ! -x "$GRADLE" ]; then
  mkdir -p "$(dirname "$BASE")"
  ARCHIVE="$(dirname "$BASE")/gradle-$VERSION-bin.zip"
  if command -v curl >/dev/null 2>&1; then
    curl -fL "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip" -o "$ARCHIVE"
  elif command -v wget >/dev/null 2>&1; then
    wget -O "$ARCHIVE" "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip"
  else
    echo "Gradle $VERSION is missing; install Gradle or provide curl/wget to bootstrap it." >&2
    exit 1
  fi
  command -v unzip >/dev/null 2>&1 || { echo "unzip is required to bootstrap Gradle." >&2; exit 1; }
  unzip -q -o "$ARCHIVE" -d "$(dirname "$BASE")"
fi
exec "$GRADLE" "$@"
