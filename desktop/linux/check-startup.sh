#!/bin/bash
# Checks that the app in each Linux package starts from its startup cache: check-startup.sh <folder with the packages>
# Java silently does without the cache if a package changed the libraries' dates, and the app is slow again.
set -euo pipefail

packages=$(realpath "$1")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
failed=0

check() {
    local count
    JAVA_TOOL_OPTIONS="-Xshare:auto -Xlog:class+load:file=$work/classes.log" DISPLAY= HOME=$work XDG_DATA_HOME=$work/data \
        timeout 20 "$2/bin/Stoatmeal" > /dev/null 2>&1 || true
    count=$(grep -c "shared objects file" "$work/classes.log" || true)
    if [ "$count" -gt 2000 ]; then echo "ok   $1 starts from its cache"; else echo "::error::$1 doesn't use its startup cache"; failed=1; fi
    rm -f "$work/classes.log"
}

for file in "$packages"/*; do
    dir=$work/app
    mkdir "$dir"
    case $file in
        *.tar.gz) tar -C "$dir" -xzf "$file"; check tar "$dir/Stoatmeal" ;;
        *.AppImage) (cd "$dir" && "$file" --appimage-extract > /dev/null); check AppImage "$dir/squashfs-root" ;;
        *.rpm) (cd "$dir" && rpm2cpio "$file" | cpio -idm --quiet); check RPM "$dir/opt/stoatmeal" ;;
        *.flatpak)
            ostree init --repo="$work/repo" --mode=bare-user-only
            flatpak build-import-bundle "$work/repo" "$file" > /dev/null
            ostree checkout --repo="$work/repo" -U "$(ostree refs --repo="$work/repo" | grep '^app/')" "$dir/flatpak"
            check Flatpak "$dir/flatpak/files/stoatmeal" ;;
    esac
    chmod -R u+w "$dir"; rm -rf "$dir"
done
exit $failed
