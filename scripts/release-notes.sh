#!/usr/bin/env bash
# Prints the release notes of a version such as 1.0.7, or the newest ones for a test release (1.0.6-test7).
# Fails if there are none.
set -euo pipefail
file="$(dirname "$0")/../shared/src/commonMain/composeResources/files/changelog.md"
version="${1#v}"
[[ "$version" == *-test* ]] && version=$(sed -n 's/^## //p' "$file" | head -1)
notes=$(awk -v heading="## $version" '/^## /{ on = ($0 == heading); next } on' "$file")
if [[ "$notes" != *[![:space:]]* ]]; then
  echo "::error::Write what changed in $version in changelog.md first" >&2
  exit 1
fi
sed '/./,$!d' <<<"$notes"
