#!/bin/bash
# Checks that Ctrl + R opens a Flatpak that was installed over the running one: check-reload.sh <older.flatpak> <newer.flatpak>
# Installs the app for this user, so it's meant for the build. Needs xvfb, openbox and xdotool.
set -euo pipefail

id=io.github.erminechat.Ermine
if [ -z "${IN_SESSION:-}" ]; then
    IN_SESSION=1 exec xvfb-run -a -s "-screen 0 1400x900x24" dbus-run-session -- "$0" "$@"
fi

commit() { flatpak info --user --show-commit "$id"; }
# The versions that are running, as the start of their commits
running() { flatpak ps --columns=application,commit | awk -v id="$id" '$1 == id { print substr($2, 1, 10) }' | sort -u; }
wait_for() {
    for _ in $(seq 60); do
        if [ "$(running)" = "$1" ]; then return; fi
        sleep 0.5
    done
    echo "::error::$2. Running: $(running | tr '\n' ' ')instead of $1"
    tail -n 60 app.log
    mkdir -p desktop/build/look
    import -window root desktop/build/look/reload.png || true
    exit 1
}

openbox > /dev/null 2>&1 &
flatpak install --user -y --noninteractive --reinstall "$1" > /dev/null
old=$(commit | cut -c1-10)
flatpak run --user "$id" > app.log 2>&1 &
trap 'flatpak kill "$id" 2> /dev/null || true' EXIT
wait_for "$old" "The app didn't start"
timeout 30 xdotool search --sync --onlyvisible --name '^Stoatmeal$' > /dev/null
sleep 5

flatpak install --user -y --noninteractive --reinstall "$2" > /dev/null
new=$(commit | cut -c1-10)
if [ "$old" = "$new" ]; then echo "::error::Both are the same version"; exit 1; fi
if [ "$(running)" != "$old" ]; then echo "::error::The older one doesn't run anymore"; exit 1; fi

xdotool search --onlyvisible --name '^Stoatmeal$' windowactivate --sync
sleep 1
# On its own, as after a search it goes to that window as a made-up event, which Java ignores
xdotool key ctrl+r
wait_for "$new" "Ctrl + R didn't open the newer Flatpak"
sleep 3
wait_for "$new" "The newer Flatpak didn't stay open"
timeout 30 xdotool search --sync --onlyvisible --name '^Stoatmeal$' > /dev/null
echo "ok   Ctrl + R went from Flatpak $old to $new"
