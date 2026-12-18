#!/usr/bin/env bash
set -euo pipefail
key="${1:?Podaj sciezke klucza PEM}"
dist="${2:?Podaj katalog JAR}"
version="$(cat VERSION)"
[[ "$version" =~ ^(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})$ ]]
core="$(sha256sum "$dist/SNNC-Core.jar" | cut -d' ' -f1)"
updater="$(sha256sum "$dist/SNNC-Updater.jar" | cut -d' ' -f1)"
printf 'SNNC-RELEASE-V1\nversion=%s\nSNNC-Core.jar=%s\nSNNC-Updater.jar=%s\n' "$version" "$core" "$updater" > "$dist/manifest.txt"
openssl pkeyutl -sign -inkey "$key" -rawin -in "$dist/manifest.txt" -out "$dist/manifest.sig"
openssl pkey -in "$key" -pubout | openssl pkeyutl -verify -pubin -inkey /dev/stdin -rawin -in "$dist/manifest.txt" -sigfile "$dist/manifest.sig"
