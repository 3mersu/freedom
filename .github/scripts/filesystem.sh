#!/usr/bin/env bash
# Builds the default Freedom filesystem bundles, one per language, from:
#   filesystem/base/Freedom          shared tree (wallpapers, web-app icons, empty folders)
#   filesystem/lang/<lang>/webapps   per-language package.info (name, url, tags)
# Each bundle is a zip with a top-level Freedom/ folder, uploaded next to the APKs so the
# installer can download the one for the chosen language.
set -euo pipefail
mkdir -p dist
for lang in en pt; do
  tmp="$(mktemp -d)"
  cp -r filesystem/base/Freedom "$tmp/Freedom"
  if [ -d "filesystem/lang/$lang/webapps" ]; then
    for d in filesystem/lang/"$lang"/webapps/*/; do
      slug="$(basename "$d")"
      mkdir -p "$tmp/Freedom/webapps/$slug"
      cp "$d/package.info" "$tmp/Freedom/webapps/$slug/package.info"
    done
  fi
  ( cd "$tmp" && zip -qr -X - Freedom -x '*/.gitkeep' ) > "dist/freedom-fs-$lang.zip"
  rm -rf "$tmp"
done
ls -la dist/*.zip
