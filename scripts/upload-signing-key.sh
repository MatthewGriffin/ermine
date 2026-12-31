#!/usr/bin/env bash
# Stores the release signing key as encrypted GitHub Actions secrets, so that the Release workflow
# can sign updates. Run once per repository: scripts/upload-signing-key.sh OWNER/REPO
set -euo pipefail
repo="${1:?Usage: $0 OWNER/REPO}"
cd "$(dirname "$0")/.."
read_setting() { sed -n "s/^$1=//p" keystore.local.properties; }

store="$(read_setting storeFile)"
[ -f "$store" ] || { echo "Keystore not found: $store" >&2; exit 1; }

base64 -w0 "$store" | gh secret set SIGNING_KEYSTORE_BASE64 --repo "$repo"
read_setting keyAlias | tr -d '\n' | gh secret set SIGNING_KEY_ALIAS --repo "$repo"
read_setting storePassword | tr -d '\n' | gh secret set SIGNING_STORE_PASSWORD --repo "$repo"
echo "Done. $repo can now sign releases."
