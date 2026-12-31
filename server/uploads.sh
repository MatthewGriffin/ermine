#!/usr/bin/env bash
# Looks after where Stoat keeps its uploads, and our versions of its web app and file server.
#   uploads.sh list             show the drives, and which one is in use
#   uploads.sh add NAME FOLDER  offer another drive to the bot; FOLDER is where it's mounted
#   uploads.sh move NAME        move every upload to a drive (same as the bot's "!set upload-drive")
#   uploads.sh custom off|on    switch to the official web app and file server, and back
#   uploads.sh check            run by cron every minute: does what the bot was asked to
# Uploads live in a "stoat-uploads" folder of their own on the drive.
set -euo pipefail
TOOLS=~/stoat-tools; STOAT=~/stoat; BACKUP=~/stoat-backup; BOT=~/stoat-invite-bot/state
DRIVES=$TOOLS/upload-drives.conf    # name=folder. Only edited here, never by the bot
CURRENT=$TOOLS/upload-drive.current # name of the drive in use
IMAGE=docker.io/mongo:8             # already here, and has the tools needed

fail() { echo "$1" >&2; exit 1; }
folder() { sed -n "s/^$1=//p" "$DRIVES" | head -1; }
current() { cat "$CURRENT"; }
valid() { [[ $1 =~ ^[a-z0-9][a-z0-9_-]{0,30}$ ]] && [ -n "$(folder "$1")" ]; }
stoat() { (cd "$STOAT" && docker compose "$@" 2>&1); }
backup() { (cd "$BACKUP" && docker compose "$@" 2>&1); }
# The uploads belong to root, so they're handled from a container that sees only these two folders
as_root() { local A=$1 B=$2; shift 2; docker run --rm -i --network none -v "$A:/from" -v "$B:/to" "$IMAGE" bash -euo pipefail -s -- "$@"; }
put() { local T; T=$(mktemp "$1.XXXXXX"); cat > "$T"; chmod 644 "$T"; mv -f "$T" "$1"; }

# Tell Stoat and the backup where the uploads are. A missing drive is an error,
# instead of quietly starting again with an empty folder.
write_compose() {
  local DIR=$1
  {
    echo "# Written by ~/stoat-tools/uploads.sh. Don't delete this: it says where the uploads are."
    printf 'services:\n  minio:\n    volumes:\n      - type: bind\n        source: %s\n        target: /data\n        bind: {create_host_path: false}\n' "$DIR"
    if [ -d "$STOAT/custom" ]; then
      printf '  web:\n    volumes:\n      - ./custom/web-custom:/app/dist:ro\n'
      printf '  autumn:\n    volumes:\n      - ./custom/revolt-autumn:/home/nonroot/revolt-autumn:ro\n'
    fi
  } | put "$STOAT/compose.override.yml"
  {
    echo "# Written by ~/stoat-tools/uploads.sh"
    printf 'services:\n  backup:\n    volumes:\n      - type: bind\n        source: %s\n        target: /src/uploads\n        read_only: true\n        bind: {create_host_path: false}\n' "$DIR"
  } | put "$BACKUP/compose.override.yml"
}

stop_all() { stoat stop autumn crond minio; backup stop; }
start_all() { stoat up -d minio autumn crond; backup up -d; }

# Download a stored upload through the file server, to be sure it finds them in the new place
can_read() {
  local FILE
  FILE=$(stoat exec -T database mongosh --quiet revolt --eval \
    'const f=db.attachments.find({tag:"attachments",deleted:{$ne:true}}).sort({size:1}).limit(1).toArray()[0]; print("file="+(f?f._id+"/"+encodeURIComponent(f.filename):""))' \
    | tr -d '\r' | sed -n 's/^file=/=/p')
  [ -n "$FILE" ] || return 1
  [ "$FILE" != = ] || return 0   # nothing was ever uploaded
  for _ in $(seq 20); do
    if stoat exec -T database bash -c 'exec 3<>/dev/tcp/autumn/14704 || exit 1
      printf "GET /attachments/%s HTTP/1.0\r\nHost: autumn\r\n\r\n" "$1" >&3
      IFS= read -r STATUS <&3; [[ $STATUS == *" 200 "* ]] && [ "$(cat <&3 | wc -c)" -gt 0 ]' _ "${FILE#=}" >/dev/null; then return 0; fi
    sleep 2
  done
  return 1
}

backup_is_idle() {   # it sleeps between backups
  local C; C=$(backup ps -q backup | tail -1)
  [ -z "$C" ] || docker exec "$C" sh -c 'cat /proc/[0-9]*/comm' 2>/dev/null | grep -qx sleep
}

move() {
  local NAME=$1 OLD NEW PARENT NEED FREE
  valid "$NAME" || fail "There's no drive called $NAME. Add it first with: uploads.sh add $NAME FOLDER"
  [ "$NAME" != "$(current)" ] || { echo "Uploads are already on $NAME."; return; }
  OLD=$(folder "$(current)"); NEW=$(folder "$NAME"); PARENT=$(dirname "$NEW")
  [ -d "$OLD/revolt-uploads" ] || fail "The drive the uploads are on now isn't connected."
  [ -d "$PARENT" ] && usable "$PARENT" "$NAME" || fail "The $NAME drive isn't connected."
  as_root "$OLD" "$PARENT" "$NAME" <<'IN' || fail "The $NAME drive already has other uploads on it, so nothing was moved."
[ ! -e /to/stoat-uploads ] || [ -z "$(ls -A /to/stoat-uploads)" ]
IN
  NEED=$(as_root "$OLD" "$PARENT" <<'IN'
mkdir -p /to/stoat-uploads.partial
echo $(( $(du -sB1 /from | cut -f1) - $(du -sB1 /to/stoat-uploads.partial | cut -f1) + 2000000000 ))
IN
) || fail "The $NAME drive can't be written to."
  FREE=$(df -B1 --output=avail "$PARENT" | tail -1)
  [ "$FREE" -gt "$NEED" ] || fail "The $NAME drive needs $((NEED / 1000000000)) GB free, but has $((FREE / 1000000000)) GB."

  echo "Copying while Stoat keeps running"
  as_root "$OLD" "$PARENT" <<'IN' || fail "Some uploads didn't copy correctly to $NAME, so nothing was moved."
touch /to/.stoat-copy-started
cp -au /from/. /to/stoat-uploads.partial/ 2>/tmp/errors || true
if grep -v "No such file" /tmp/errors >&2; then exit 1; fi   # those were deleted meanwhile
# Compare the contents of everything now, so the pause later can be short
cd /from/revolt-uploads; find . -type f -print0 | xargs -0r sha256sum 2>/dev/null > /tmp/sums || true
cd /to/stoat-uploads.partial/revolt-uploads; sync
while read -r SUM FILE; do
  [ ! -e "/from/revolt-uploads/$FILE" ] || echo "$SUM  $FILE"
done < /tmp/sums > /tmp/still-there
sha256sum -c --quiet /tmp/still-there > /tmp/bad 2>&1 || {
  # Uploads that arrived meanwhile are copied in the next step; anything else is a real problem
  sed -n 's/: FAILED.*//p' /tmp/bad | while read -r FILE; do
    [ -e "$FILE" ] || continue
    [ "/from/revolt-uploads/$FILE" -nt /to/.stoat-copy-started ] || { echo "$FILE is different" >&2; exit 1; }
  done; }
IN

  for _ in $(seq 60); do backup_is_idle && break; sleep 10; done
  backup_is_idle || fail "A backup was running for too long. Try again later."
  echo "Pausing uploads to finish"
  trap 'write_compose "$(folder "$(current)")"; start_all >/dev/null' EXIT
  stop_all >/dev/null
  as_root "$OLD" "$PARENT" <<'IN' || fail "The last uploads didn't copy correctly to $NAME, so nothing was moved."
cp -au /from/. /to/stoat-uploads.partial/
cd /to/stoat-uploads.partial
find . -mindepth 1 -depth -print0 | while IFS= read -r -d '' F; do [ -e "/from/$F" ] || rm -rf -- "$F"; done
list() { (cd "$1" && find . -type f -printf '%P\t%s\t%T@\n' | sort); }
cmp <(list /from) <(list /to/stoat-uploads.partial)
(cd /from && find . -type f -cnewer /to/.stoat-copy-started -print0 | xargs -0r sha256sum) | sha256sum -c --quiet
sync
[ ! -d /to/stoat-uploads ] || rmdir /to/stoat-uploads
mv /to/stoat-uploads.partial /to/stoat-uploads; rm -f /to/.stoat-copy-started
IN
  write_compose "$NEW"
  if start_all >/dev/null && can_read; then
    echo "$NAME" | put "$CURRENT"; trap - EXIT
  else
    stop_all >/dev/null
    as_root "$OLD" "$PARENT" <<< 'mv /to/stoat-uploads /to/stoat-uploads.partial'
    fail "Stoat couldn't read the uploads on $NAME, so it's using the old place again."
  fi
  as_root "$OLD" "$(dirname "$OLD")" "$(basename "$OLD")" <<'IN' || echo "The old copy in $OLD couldn't be removed."
[ -d "/to/$1/revolt-uploads" ] && rm -rf -- "/to/$1"
IN
  echo "Uploads are now on $NAME."
}

# A drive other than main has to be a mounted drive with a file system that keeps Linux permissions
usable() {
  [ "$2" = main ] || { mountpoint -q "$1" && [[ $(findmnt -no FSTYPE --target "$1") =~ ^(ext4|xfs|btrfs)$ ]]; }
}

add() {
  local NAME=$1 MOUNT; MOUNT=$(realpath -e "$2")
  [[ $NAME =~ ^[a-z0-9][a-z0-9_-]{0,30}$ ]] || fail "Use a short name: lower case letters, numbers, - and _"
  [ -z "$(folder "$NAME")" ] || fail "There's already a drive called $NAME."
  [[ $MOUNT =~ ^/[A-Za-z0-9/._-]+$ ]] || fail "Mount the drive somewhere without spaces or symbols in the name."
  usable "$MOUNT" "$NAME" || fail "$MOUNT has to be where an ext4, xfs or btrfs drive is mounted."
  echo "$NAME=$MOUNT/stoat-uploads" >> "$DRIVES"; status
  echo "Added. Move the uploads there with \"!set upload-drive $NAME\" in chat."
}

status() {   # for the bot: name, free and total bytes of each drive ("-" if it's not connected)
  local LINE NAME DIR
  { echo "current=$(current)"
    while IFS= read -r LINE; do
      NAME=${LINE%%=*}; DIR=$(dirname "${LINE#*=}")
      if [ -d "$DIR" ] && usable "$DIR" "$NAME"; then echo "drive=$NAME $(df -B1 --output=avail,size "$DIR" | tail -1 | xargs)"
      else echo "drive=$NAME - -"; fi
    done < <(grep -E '^[a-z0-9][a-z0-9_-]*=/' "$DRIVES")
  } | put "$BOT/upload-drives"
}

check() {
  local WANT OUT C
  # A drive that was slow to appear when the computer started: start Stoat's storage now it's there
  C=$(stoat ps -aq minio | tail -1)
  if [ -n "$C" ] && [[ $(docker inspect -f '{{.State.Running}} {{.State.Error}}' "$C") == "false "?* ]] \
    && [ -d "$(folder "$(current)")/revolt-uploads" ]; then start_all >/dev/null; fi
  if [ -f "$BOT/move-uploads" ]; then
    WANT=$(head -c 40 "$BOT/move-uploads" | tr -cd 'a-z0-9_-')
    if OUT=$(bash "$0" move-now "$WANT" 2>&1); then :; else OUT="Moving uploads didn't work. ${OUT##*$'\n'}"; fi
    echo "$(date '+%F %T') $OUT"
    echo "${OUT##*$'\n'}" | put "$BOT/move-uploads-result"
    rm -f "$BOT/move-uploads"
  fi
  status
}

custom() {
  case $1 in
    off) [ -d "$STOAT/custom" ] || fail "Already off."; mv "$STOAT/custom" "$STOAT/custom-off";;
    on) [ -d "$STOAT/custom-off" ] || fail "Already on."; mv "$STOAT/custom-off" "$STOAT/custom";;
    *) fail "Use: uploads.sh custom off|on";;
  esac
  write_compose "$(folder "$(current)")"; stoat up -d web autumn
}

[ "$(id -u)" != 0 ] || fail "Run this as your normal user, not root."
exec 9> "$TOOLS/.uploads.lock"
case ${1:-} in
  move-now) move "$2" 9>&-;;   # for check, which already has the lock
  check) flock -n 9 || exit 0; check 9>&-;;
  list) echo "In use: $(current)"; grep -v '^#' "$DRIVES";;
  add) flock 9; [ $# = 3 ] || fail "Use: uploads.sh add NAME FOLDER"; add "$2" "$3";;
  move) flock 9; [ $# = 2 ] && valid "$2" || fail "Use: uploads.sh move NAME, with a drive from: uploads.sh list"
    echo "$2" | put "$BOT/move-uploads"   # so that it carries on by itself if the computer restarts
    echo "This can take hours if there are a lot of uploads."; check 9>&-;;
  custom) flock 9; custom "${2:-}";;
  write) flock 9; write_compose "$(folder "$(current)")"; status;;
  *) sed -n '2,9s/^# \{0,1\}//p' "$0";;
esac
