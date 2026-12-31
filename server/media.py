"""Stickers and sounds: turns what an admin sends into small, safe files and keeps the list the apps read.

Everything is decoded and written again, so the files served are always ours and never the upload itself.
The list, media.json, is replaced in one step, so an app never reads half of it.
"""
import array
import gzip
import hashlib
import io
import json
import math
import os
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import wave
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import imageio_ffmpeg
from PIL import Image, ImageSequence

FOLDER = Path(os.environ.get("MEDIA_DIR", "/media"))
NAME = re.compile(r"[a-z0-9][a-z0-9_-]{0,31}")
MAX_INPUT = 20_000_000
MAX_COUNT = {"stickers": 1000, "sounds": 300}
MAX_OWN = {"stickers": 500, "sounds": 50}  # for each person
MAX_OWN_BYTES = {"stickers": 100_000_000, "sounds": 50_000_000}
ENDING = {"stickers": "webp", "sounds": "wav"}
OWN_FILE = {kind: re.compile(rf"own/[0-9a-f]{{32}}\.{end}") for kind, end in ENDING.items()}

STICKER_SIDE = 320
MAX_FRAMES = 200
MAX_STICKER_BYTES = 3_000_000
MAX_DRAWING = 10_000_000  # a Telegram .tgs, unpacked

RATE = 48000
MAX_SECONDS = 10
LOUDNESS, PEAK = 0.12, 0.7  # of full scale

# Without these, a playlist dressed up as a sound could make ffmpeg open other files.
FFMPEG = [imageio_ffmpeg.get_ffmpeg_exe(), "-nostdin", "-v", "error", "-protocol_whitelist", "file,pipe",
          "-format_whitelist", "mov,mp4,m4a,3gp,3g2,mj2,mp3,ogg,wav,flac,aac,matroska,webm"]


class Problem(Exception):
    """Something the person who sent the file can fix. The text is shown to them."""


def clean_name(text):
    name = re.sub(r"[^a-z0-9_-]+", "-", text.lower()).strip("-_")[:32]
    return name if NAME.fullmatch(name) else None


def load():
    try:
        data = json.loads((FOLDER / "media.json").read_text())
    except FileNotFoundError:
        data = {}
    return {"version": 1, "stickers": data.get("stickers", []), "sounds": data.get("sounds", [])}


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    new = path.with_name(f".{path.name}.{secrets.token_hex(4)}.new")
    new.write_bytes(data)
    new.chmod(0o644)
    new.replace(path)


def save(items):
    write(FOLDER / "media.json", json.dumps(items, separators=(",", ":")).encode())
    used = {i["file"] for kind in MAX_COUNT for i in items[kind]}
    for kind in MAX_COUNT:
        for f in (FOLDER / kind).glob("*"):
            if f"{kind}/{f.name}" not in used:
                f.unlink()


def in_pack(pack):
    return {"pack": pack} if pack else {}


def add(kind, name, data, pack=None):
    """Returns True if it replaced one with the same name. Without a pack, that one's pack is kept."""
    items = load()
    others = [i for i in items[kind] if i["name"] != name]
    pack = in_pack(pack or next((i.get("pack") for i in items[kind] if i["name"] == name), None))
    if len(others) >= MAX_COUNT[kind]:
        raise Problem(f"there are already {MAX_COUNT[kind]} {kind}, remove one first")
    file, out, about = convert(kind, data)
    write(FOLDER / file, out)
    replaced = len(others) < len(items[kind])
    items[kind] = sorted([*others, {"name": name, "file": file, **about, **pack}], key=lambda i: i["name"])
    save(items)
    return replaced


def convert(kind, data):
    out, about = sticker(data) if kind == "stickers" else sound(data)
    return f"{kind}/{hashlib.sha256(out).hexdigest()[:20]}.{ENDING[kind]}", out, about


def convert_all(sources):
    """Converts a pack's files, given as (kind, file name, a function that reads it), and keeps them aside for add_pack.

    Returns what worked as (kind, file name, file, about), and what didn't as (file name, why).
    """
    shutil.rmtree(FOLDER / ".new", ignore_errors=True)  # left over if the bot was stopped halfway

    def one(source):
        kind, title, read = source
        try:
            file, out, about = convert(kind, read())
            write(FOLDER / ".new" / file, out)
            return kind, title, file, about
        except Problem as e:
            return title, str(e)
        except Exception as e:
            print(f"could not convert {title!r}:", repr(e), flush=True)
            return title, "something went wrong on the server"
    with ThreadPoolExecutor(2) as pool:
        done = list(pool.map(one, sources))
    return [d for d in done if len(d) == 4], [d for d in done if len(d) == 2]


def merge(items, pack, new, most):
    """Adds new files, given as (file name, file, about), to a list in place of an older pack with the same name."""
    keep = [i for i in items if i.get("pack") != pack]
    if len(keep) + len(new) > most:
        raise Problem(f"that would make {len(keep) + len(new)}, and {most} is the most")
    taken = {i["name"] for i in keep}
    for n, (title, file, about) in enumerate(new, 1):
        name = clean_name(Path(title).stem)
        if not name or not re.search("[a-z]", name):  # an emoji, or just a number
            name = numbered(pack, f"{n:03}")
        base, again = name, 2
        while name in taken:
            name, again = numbered(base, again), again + 1
        taken.add(name)
        keep.append({"name": name, "file": file, **about, "pack": pack})
    return sorted(keep, key=lambda i: i["name"])


def add_pack(pack, converted, kinds):
    """Puts converted files of these kinds in everyone's list. Returns whether they replaced an older pack."""
    items = load()
    replaced = any(i.get("pack") == pack for kind in kinds for i in items[kind])
    for kind in kinds:
        items[kind] = merge(items[kind], pack, [c[1:] for c in converted if c[0] == kind], MAX_COUNT[kind])
    for _, _, file, _ in converted:
        write(FOLDER / file, (FOLDER / ".new" / file).read_bytes())
    save(items)
    return replaced


# Somebody's own stickers and sounds. Their lists are in their Stoat account, which only they can read, and the files have
# names that can't be guessed. People can change their own account's settings, so nothing in them is trusted.

def read_own(kind, text):
    most = {"width": STICKER_SIDE, "height": STICKER_SIDE} if kind == "stickers" else {"ms": MAX_SECONDS * 1000 + 100}
    try:
        found = json.loads(text)[kind]
        return [{k: i[k] for k in ("name", "file", *most, "pack") if k in i} for i in found
                if NAME.fullmatch(i["name"]) and OWN_FILE[kind].fullmatch(i["file"]) and (FOLDER / i["file"]).is_file()
                and all(type(i[k]) is int and 0 < i[k] <= m for k, m in most.items())
                and ("pack" not in i or NAME.fullmatch(i["pack"]))][:MAX_OWN[kind]]
    except (ValueError, KeyError, TypeError, AttributeError, RecursionError):
        return []


def write_own(kind, items):
    return json.dumps({kind: items}, separators=(",", ":"))


def keep_own(kind, files):
    """Writes files, given as (title, its bytes, about), under secret names. Returns them as merge wants them."""
    out = []
    for title, data, about in files:
        new = f"own/{secrets.token_hex(16)}.{ENDING[kind]}"
        write(FOLDER / new, data)
        out.append((title, new, about))
    return out


def drop_own(new):
    for _, file, _ in new:
        (FOLDER / file).unlink(missing_ok=True)


def converted_own(converted):
    return [(title, (FOLDER / ".new" / file).read_bytes(), about) for _, title, file, about in converted]


def check_own_size(kind, items):
    if sum((FOLDER / i["file"]).stat().st_size for i in items) > MAX_OWN_BYTES[kind]:
        raise Problem(f"your {kind} would take more than {MAX_OWN_BYTES[kind] // 1_000_000} MB, remove some first")


def clean_own(used):
    """Removes files that are in nobody's list. Call it only while no other list is being changed."""
    for f in (FOLDER / "own").glob("*"):
        if f"own/{f.name}" not in used:
            f.unlink()


def numbered(name, n):
    end = f"-{n}"
    return name[:32 - len(end)].rstrip("-_") + end


def remove_pack(pack, kinds=tuple(MAX_COUNT)):
    items = load()
    left = {kind: [i for i in items[kind] if i.get("pack") != pack] for kind in kinds}
    gone = sum(len(items[kind]) - len(left[kind]) for kind in kinds)
    if gone:
        save({**items, **left})
    return gone


def moved(items, name, pack):
    """The list with one of them in another pack, or in none. Nothing if there's none with that name."""
    if not any(i["name"] == name for i in items):
        return None
    return [{**{k: v for k, v in i.items() if k != "pack"}, **in_pack(pack)} if i["name"] == name else i for i in items]


def move(kind, name, pack):
    items = load()
    now = moved(items[kind], name, pack)
    if now is None:
        return False
    save({**items, kind: now})
    return True


def remove(kind, name):
    items = load()
    left = [i for i in items[kind] if i["name"] != name]
    if len(left) == len(items[kind]):
        return False
    items[kind] = left
    save(items)
    return True


def run(args, data):
    # A real file, because some formats can't be read from a pipe.
    with tempfile.NamedTemporaryFile() as f:
        f.write(data)
        f.flush()
        try:
            r = subprocess.run([*FFMPEG, *[f.name if a == "INPUT" else a for a in args]], capture_output=True, timeout=60)
        except subprocess.TimeoutExpired:
            raise Problem("it took too long to convert")
    return r.stdout if r.returncode == 0 else b""


def video_frames(data):
    """Telegram's moving stickers are WebM videos with see-through parts."""
    side, fps = STICKER_SIDE, 25
    raw = run(["-c:v", "libvpx-vp9", "-i", "INPUT", "-an", "-t", str(MAX_FRAMES / fps), "-vf",
               f"fps={fps},scale={side}:{side}:force_original_aspect_ratio=decrease,"
               f"format=rgba,pad={side}:{side}:-1:-1:color=0x00000000", "-f", "rawvideo", "-pix_fmt", "rgba", "pipe:1"], data)
    n = side * side * 4
    frames = [Image.frombytes("RGBA", (side, side), raw[i:i + n]) for i in range(0, len(raw) - n + 1, n)]
    return frames, [1000 // fps] * len(frames)


def drawing_frames(data):
    """Telegram's animated stickers (.tgs) are drawings, which a separate process renders in case one crashes it."""
    try:
        with gzip.open(io.BytesIO(data)) as f:
            drawing = f.read(MAX_DRAWING + 1)
        if len(drawing) > MAX_DRAWING:
            raise Problem("that animated sticker is too big")
        # Pictures in a drawing are file names, which could point at our own files. Telegram doesn't allow them either.
        if any("p" in a for a in json.loads(drawing).get("assets") or []):
            raise Problem("I can't use animated stickers with pictures inside")
    except Problem:
        raise
    except Exception:
        raise Problem("I can't read that animated sticker")
    try:
        r = subprocess.run([sys.executable, Path(__file__).with_name("draw.py"), str(STICKER_SIDE), str(MAX_FRAMES)],
                           input=drawing, capture_output=True, timeout=60)
    except subprocess.TimeoutExpired:
        raise Problem("it took too long to convert")
    if r.returncode or len(r.stdout) < 4:
        print("could not draw a sticker:", r.returncode, r.stderr.decode(errors="replace")[-300:], flush=True)
        raise Problem("I can't read that animated sticker")
    n = STICKER_SIDE * STICKER_SIDE * 4
    ms, raw = int.from_bytes(r.stdout[:4], "big"), r.stdout[4:]
    frames = [Image.frombytes("RGBA", (STICKER_SIDE, STICKER_SIDE), raw[i:i + n]) for i in range(0, len(raw), n)]
    return frames, [ms] * len(frames)


def sticker(data):
    if data[:2] == b"\x1f\x8b":
        frames, times = drawing_frames(data)
    elif data[:4] == b"\x1a\x45\xdf\xa3":
        frames, times = video_frames(data)
        if not frames:
            raise Problem("I can't read that video sticker")
    else:
        try:
            im = Image.open(io.BytesIO(data), formats=["PNG", "WEBP", "GIF", "JPEG"])
            if im.width * im.height > 4096 * 4096:
                raise Problem("that picture is too large, 4096x4096 is the most")
            if getattr(im, "n_frames", 1) > MAX_FRAMES:
                raise Problem(f"that has too many frames, {MAX_FRAMES} is the most")
            frames, times = [], []
            for f in ImageSequence.Iterator(im):
                times.append(max(20, int(f.info.get("duration") or 100)))
                f = f.convert("RGBA")
                f.thumbnail((STICKER_SIDE, STICKER_SIDE), Image.Resampling.LANCZOS)
                frames.append(f)
        except Problem:
            raise
        except Exception:
            raise Problem("I can't read that picture, send a PNG, WebP, GIF, WebM or .tgs")
    for quality in (90, 70, 45):
        out = io.BytesIO()
        more = {"save_all": True, "append_images": frames[1:], "duration": times, "loop": 0} if len(frames) > 1 else {}
        frames[0].save(out, "WEBP", quality=quality, method=4, **more)
        if out.tell() <= MAX_STICKER_BYTES:
            return out.getvalue(), {"width": frames[0].width, "height": frames[0].height}
    raise Problem("that's too big even after shrinking, try a shorter one")


def sound(data):
    raw = run(["-i", "INPUT", "-vn", "-map", "0:a:0", "-t", str(MAX_SECONDS + 1), "-ac", "1", "-ar", str(RATE),
               "-f", "s16le", "pipe:1"], data)
    pcm = array.array("h", raw[:len(raw) // 2 * 2])
    if len(pcm) < RATE // 20:
        raise Problem("I can't find any sound in that, send an MP3, OGG, WAV, FLAC or M4A")
    if len(pcm) > MAX_SECONDS * RATE + RATE // 10:
        raise Problem(f"that's too long, {MAX_SECONDS} seconds is the most")
    peak = max(max(pcm), -min(pcm)) / 32768
    loud = math.sqrt(sum(s * s for s in pcm) / len(pcm)) / 32768
    if peak < 0.001:
        raise Problem("that's silent")
    # Every sound gets about the same loudness, so none of them hurts.
    gain = min(LOUDNESS / loud, PEAK / peak)
    pcm = array.array("h", (round(s * gain) for s in pcm))
    out = io.BytesIO()
    with wave.open(out, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(pcm.tobytes())
    return out.getvalue(), {"ms": len(pcm) * 1000 // RATE}
