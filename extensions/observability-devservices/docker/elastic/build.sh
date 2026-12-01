#!/usr/bin/env bash
set -euo pipefail

IMAGE="${1:-docker.io/alesj/otel-elastic}"
VERSION="${2:-0.1.0}"
BUILDER_NAME="quarkus-multiarch"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

PLATFORMS=(linux/amd64 linux/arm64)

echo "Building ${IMAGE}:${VERSION} for ${PLATFORMS[*]}"

# Ensure a multi-platform builder exists
if ! docker buildx inspect "${BUILDER_NAME}" >/dev/null 2>&1; then
    echo "Creating buildx builder '${BUILDER_NAME}'..."
    docker buildx create --name "${BUILDER_NAME}" --bootstrap
fi

platform_tags=()
for platform in "${PLATFORMS[@]}"; do
    suffix="${platform#linux/}"
    tag="${IMAGE}:${VERSION}-${suffix}"
    platform_tags+=("${tag}")

    echo ""
    echo "── Building ${platform} ──"
    docker buildx build \
        --builder "${BUILDER_NAME}" \
        --platform "${platform}" \
        --push \
        -t "${tag}" \
        "${SCRIPT_DIR}"
done

echo ""
echo "── Creating multi-arch manifest ──"
docker buildx imagetools create \
    -t "${IMAGE}:${VERSION}" \
    "${platform_tags[@]}"

echo ""
echo "Done: ${IMAGE}:${VERSION}"
docker buildx imagetools inspect "${IMAGE}:${VERSION}" --raw | python3 -m json.tool
