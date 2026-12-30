#!/usr/bin/env bash
# clone-core.sh <commit> <folder>: OwnTV_Core at exactly that commit, with this app's name and logo.
set -euo pipefail
git init -q "$2"
git -C "$2" fetch -q --depth 1 https://github.com/ahXN00/OwnTV_Core.git "$1"
git -C "$2" checkout -q --detach FETCH_HEAD
# This app's own changes to core's code, made for the commit in tools/core-commit. After a core update a patch
# that no longer fits stops here; the go-back build of an older release passes its own app folder's patches.
for patch in "${CORE_PATCHES:-tools/core-patches}"/*.patch; do
  if [[ -f "$patch" ]]; then git -C "$2" apply "$(realpath "$patch")"; fi
done
# Kanaluma's own name and logo in place of OwnTV's; "$2" is the OwnTV_Core folder.
if [[ -f tools/rebrand/apply.py ]]; then python3 tools/rebrand/apply.py "$2"; fi
