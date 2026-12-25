#!/usr/bin/env bash
# Builds the app image on this computer for the NAS's CPU and saves it as a file to copy over,
# for when the NAS can't build it itself.
#   deploy/nas/build-image.sh [linux/amd64|linux/arm64]     (default linux/amd64: Intel/AMD NAS)
# On the NAS:  sudo docker load -i tikmetok-app.tar.gz && sudo docker compose up -d --no-build
set -euo pipefail
platform=${1:-linux/amd64}
repo=$(cd "$(dirname "$0")/../.." && pwd); out="$repo/deploy/nas/tikmetok-app.tar.gz"
docker buildx build --platform "$platform" -t tikmetok-app:latest --load "$repo/backend"
docker save tikmetok-app:latest | gzip > "$out"
echo "Saved $out ($(du -h "$out" | cut -f1)) for $platform"
