"""Stickers and sounds: turns what an admin sends into small, safe files and keeps the list the apps read.

Everything is decoded and written again, so the files served are always ours and never the upload itself.
The list, media.json, is replaced in one step, so an app never reads half of it.
"""
import array
import hashlib
import io
import json
import math
import os
import re
import subprocess
import tempfile
import wave
from pathlib import Path

import imageio_ffmpeg
from PIL import Image, ImageSequence

FOLDER = Path(os.environ.get("MEDIA_DIR", "/media"))
NAME = re.compile(r"[a-z0-9][a-z0-9_-]{0,31}")
MAX_INPUT = 20_000_000
MAX_COUNT = {"stickers": 300, "sounds": 100}

STICKER_SIDE = 320
MAX_FRAMES = 200
MAX_STICKER_BYTES = 3_000_000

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
    new = path.with_name(f".{path.name}.new")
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


def add(kind, name, data):
    """Returns True if it replaced one with the same name."""
    items = load()
    others = [i for i in items[kind] if i["name"] != name]
    if len(others) >= MAX_COUNT[kind]:
        raise Problem(f"there are already {MAX_COUNT[kind]} {kind}, remove one first")
    out, about = sticker(data) if kind == "stickers" else sound(data)
    file = f"{kind}/{hashlib.sha256(out).hexdigest()[:20]}.{'webp' if kind == 'stickers' else 'wav'}"
    write(FOLDER / file, out)
    replaced = len(others) < len(items[kind])
    items[kind] = sorted([*others, {"name": name, "file": file, **about}], key=lambda i: i["name"])
    save(items)
    return replaced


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


def sticker(data):
    if data[:2] == b"\x1f\x8b":
        raise Problem("Telegram's .tgs stickers don't work, send a PNG, WebP, GIF or WebM")
    if data[:4] == b"\x1a\x45\xdf\xa3":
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
            raise Problem("I can't read that picture, send a PNG, WebP, GIF or WebM")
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
