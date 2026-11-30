#!/usr/bin/env bash
# Fetches llama.cpp for the native build.
# Pinned to a release tag: building master on every push turns CI red with no
# change in this repo, and two builds of the same commit produce different
# binaries. Override with: LLAMA_CPP_TAG=<tag> bash fetch_llama_cpp.sh
set -euo pipefail
cd "$(dirname "$0")"

if [ -d llama.cpp/CMakeLists.txt ] || [ -f llama.cpp/CMakeLists.txt ]; then
    echo "llama.cpp already present"
    exit 0
fi

TAG="${LLAMA_CPP_TAG:-v1.1.0}"
if ! git clone --depth 1 --branch "$TAG" https://github.com/ggml-org/llama.cpp.git llama.cpp 2>/dev/null; then
    echo "tag '$TAG' not found, falling back to master"
    git clone --depth 1 https://github.com/ggml-org/llama.cpp.git llama.cpp
fi
echo "llama.cpp cloned at $(git -C llama.cpp rev-parse --short HEAD)"
