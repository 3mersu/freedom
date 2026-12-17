#!/usr/bin/env bash
# Writes build/versions.properties (module=versionCode) and dist/index.json (catalog with versions).
# versionCode = number of commits that touched the app, core or the shared build files.
set -euo pipefail
mkdir -p build
: > build/versions.properties
shared="core gradle build.gradle.kts settings.gradle.kts gradle.properties"
for m in launcher terminal settings installer updater tools/*; do
  m=${m%/}
  [ -f "$m/build.gradle.kts" ] || continue
  n=$(git rev-list --count HEAD -- "$m" $shared)
  echo "$m=$n" >> build/versions.properties
done
cat build/versions.properties
