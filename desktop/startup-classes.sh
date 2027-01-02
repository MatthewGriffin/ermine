#!/bin/bash
# Writes down which classes the app uses while it starts, for the startup cache: startup-classes.sh <built app's folder>
# Worth doing after bigger changes. Classes that are gone are skipped, new ones only make the start a little slower.
# Opens the app. Log in, open a few chats, then quit it from its icon.
set -euo pipefail
list=$(mktemp)
trap 'rm -f "$list"' EXIT
JAVA_TOOL_OPTIONS="-Xshare:auto -XX:DumpLoadedClassList=$list" "$1/bin/Stoatmeal"
gzip -9nc "$list" > "$(dirname "$(realpath "$0")")/startup-classes.gz"
