#!/usr/bin/env bash
# clone-core.sh <commit> <folder>: OwnTV_Core at exactly that commit, with this app's name and logo.
set -euo pipefail
git init -q "$2"
git -C "$2" fetch -q --depth 1 https://github.com/ahXN00/OwnTV_Core.git "$1"
git -C "$2" checkout -q --detach FETCH_HEAD
# Kanaluma's own name and logo in place of OwnTV's; "$2" is the OwnTV_Core folder.
if [[ -f tools/rebrand/apply.py ]]; then python3 tools/rebrand/apply.py "$2"; fi
