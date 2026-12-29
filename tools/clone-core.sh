#!/usr/bin/env bash
# clone-core.sh <commit> <folder>: OwnTV_Core's source at exactly that commit.
set -euo pipefail
git init -q "$2"
git -C "$2" fetch -q --depth 1 https://github.com/ahXN00/OwnTV_Core.git "$1"
git -C "$2" checkout -q --detach FETCH_HEAD
