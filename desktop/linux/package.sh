#!/bin/bash
# Packs the built Linux app: package.sh <version> <output folder> [tar] [appimage] [rpm] [flatpak]
# Needs mksquashfs and curl for the AppImage, rpmbuild for the RPM, and for the Flatpak
# flatpak with org.freedesktop.Platform installed.
set -euo pipefail

version=$1
mkdir -p "$2"
out=$(realpath "$2")
shift 2

here=$(dirname "$(realpath "$0")")
app=$here/../build/compose/binaries/main/app/Stoatmeal
icon=$here/../icons/stoatmeal.png
id=io.github.erminechat.Ermine
name=$out/Stoatmeal-$version-linux-x64
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

pack_tar() {
    tar -C "$app/.." -czf "$name.tar.gz" Stoatmeal
}

pack_appimage() {
    local runtime=https://github.com/AppImage/type2-runtime/releases/download/20251108/runtime-x86_64
    curl -sSfL "$runtime" -o "$work/runtime"
    echo "2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d  $work/runtime" | sha256sum -c --quiet

    local dir=$work/AppDir
    cp -a "$app" "$dir"
    ln -s bin/Stoatmeal "$dir/AppRun"
    cp "$icon" "$dir/$id.png"
    ln -s "$id.png" "$dir/.DirIcon"
    sed "s/^Exec=.*/Exec=Stoatmeal/; \$aX-AppImage-Version=$version" "$here/$id.desktop" > "$dir/$id.desktop"
    mksquashfs "$dir" "$work/app.squashfs" -root-owned -noappend -comp zstd -quiet -no-progress
    cat "$work/runtime" "$work/app.squashfs" > "$name.AppImage"
    chmod +x "$name.AppImage"
}

pack_rpm() {
    rpmbuild -bb --quiet --target x86_64 \
        --define "_topdir $work/rpm" --define "app_version $version" --define "app_id $id" \
        --define "app_dir $(realpath "$app")" --define "desktop_file $here/$id.desktop" \
        --define "icon_file $(realpath "$icon")" "$here/stoatmeal.spec"
    cp "$work"/rpm/RPMS/x86_64/*.rpm "$name.rpm"
}

pack_flatpak() {
    local platform=org.freedesktop.Platform branch=26.08 dir=$work/flatpak
    flatpak build-init "$dir" "$id" "$platform" "$platform" "$branch"
    mkdir -p "$dir/files/bin"
    cp -a "$app" "$dir/files/stoatmeal"
    ln -s ../stoatmeal/bin/Stoatmeal "$dir/files/bin/stoatmeal"
    install -Dm644 "$here/$id.desktop" "$dir/files/share/applications/$id.desktop"
    install -Dm644 "$icon" "$dir/files/share/icons/hicolor/512x512/apps/$id.png"
    flatpak build-finish "$dir" --command=stoatmeal \
        --share=network --share=ipc --socket=x11 --socket=pulseaudio --device=dri --env=MALLOC_ARENA_MAX=2 \
        --talk-name=org.freedesktop.Notifications --talk-name=org.kde.StatusNotifierWatcher
    flatpak build-export --disable-sandbox "$work/repo" "$dir" stable > /dev/null
    flatpak build-bundle --runtime-repo=https://dl.flathub.org/repo/flathub.flatpakrepo \
        "$work/repo" "$name.flatpak" "$id" stable
}

for format in "$@"; do
    "pack_$format"
done
