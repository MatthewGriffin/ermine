"""Whole packs at once: from a zip, or from a Signal or Telegram pack link."""
import asyncio
import hashlib
import hmac
import io
import json
import os
import re
import ssl
import zipfile
from pathlib import Path, PurePosixPath

import aiohttp
from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

from media import MAX_INPUT, Problem

MAX_ZIP = 300_000_000
MAX_FILES = 200
PICTURES = {".png", ".webp", ".gif", ".jpg", ".jpeg", ".webm", ".tgs"}
SOUNDS = {".mp3", ".ogg", ".oga", ".opus", ".wav", ".flac", ".m4a", ".aac"}

SIGNAL_URL = os.environ.get("SIGNAL_URL", "https://cdn.signal.org")
TELEGRAM_URL = os.environ.get("TELEGRAM_URL", "https://api.telegram.org")
TELEGRAM_TOKEN = Path(os.environ.get("TELEGRAM_TOKEN_FILE", "/state/telegram-token"))

SIGNAL_LINK = re.compile(r"(?:signal\.art/addstickers/?#|sgnl://addstickers/?\?)(\S+)", re.I)
SIGNAL_ID, SIGNAL_KEY = re.compile(r"pack_id=([0-9a-f]{32})(?![0-9a-f])", re.I), re.compile(r"pack_key=([0-9a-f]{64})(?![0-9a-f])", re.I)
TELEGRAM_LINK = re.compile(r"(?:(?:t|telegram)\.me/add(?:stickers|emoji)/|tg://add(?:stickers|emoji)\?set=)([A-Za-z0-9_]{1,64})", re.I)


def is_link(text):
    return bool(SIGNAL_LINK.search(text) or TELEGRAM_LINK.search(text))


def is_zip(data):
    return data[:4] == b"PK\x03\x04"


def zip_items(data):
    """The pictures and sounds in a zip as (kind, file name, a function that reads it). Nothing is unpacked to disk."""
    try:
        z = zipfile.ZipFile(io.BytesIO(data))
        entries = z.infolist()
    except Exception:
        raise Problem("I can't open that zip")
    items = []
    for e in entries:
        path = PurePosixPath(e.filename.replace("\\", "/"))
        if e.is_dir() or path.name.startswith(".") or "__MACOSX" in path.parts:
            continue
        kind = "stickers" if path.suffix.lower() in PICTURES else "sounds" if path.suffix.lower() in SOUNDS else None
        if kind:
            items.append((kind, path.name, lambda e=e: read_entry(z, e)))
    if not items:
        raise Problem("there are no pictures or sounds in that zip")
    if len(items) > MAX_FILES:
        raise Problem(f"that has {len(items)} files, {MAX_FILES} is the most in one go")
    return sorted(items, key=lambda i: [int(p) if p.isdigit() else p for p in re.split(r"([0-9]+)", i[1].lower())])


def read_entry(z, entry):
    if entry.flag_bits & 1:
        raise Problem("it has a password")
    try:
        with z.open(entry) as f:
            data = f.read(MAX_INPUT + 1)  # what the zip says about sizes can't be trusted
    except Exception:
        raise Problem("it's damaged")
    if len(data) > MAX_INPUT:
        raise Problem("it's too big")
    return data


async def get(http, url, limit=MAX_INPUT, **kw):
    """Errors never mention the address, as Telegram's contain the token."""
    for wait in (1, 3, None):  # one lost connection shouldn't leave a sticker out
        try:
            async with http.get(url, timeout=aiohttp.ClientTimeout(total=60), allow_redirects=False, **kw) as r:
                data = bytearray()
                async for part in r.content.iter_chunked(65536):
                    data += part
                    if len(data) > limit:
                        raise Problem("it's too big")
                return r.status, bytes(data)
        except (aiohttp.ClientError, asyncio.TimeoutError) as e:
            if wait is None:
                raise Problem(f"I couldn't reach the site the pack is on ({type(e).__name__})") from None
            await asyncio.sleep(wait)


async def all_of(jobs):
    """Runs the downloads a few at a time. One that fails is returned as its problem."""
    slots = asyncio.Semaphore(4)

    async def one(job):
        async with slots:
            try:
                return await job()
            except Problem as e:
                return e
    return await asyncio.gather(*(one(j) for j in jobs))


def items_from(files, name="{:03}"):
    def reader(data):
        def read():
            if isinstance(data, Problem):
                raise data
            return data
        return read
    return [("stickers", name.format(n), reader(d)) for n, d in enumerate(files, 1)]


async def fetch(http, text):
    """Returns the pack's title and its stickers, in the same form as zip_items."""
    if m := SIGNAL_LINK.search(text):
        i, k = SIGNAL_ID.search(m[1]), SIGNAL_KEY.search(m[1])
        if not (i and k):
            raise Problem("that Signal link isn't complete, copy all of it")
        return await signal_pack(http, i[1].lower(), bytes.fromhex(k[1]))
    return await telegram_pack(http, TELEGRAM_LINK.search(text)[1])


# Signal: every file is encrypted with a key that is only in the link.

def signal_keys(key):
    """HKDF-SHA256 without a salt."""
    main = hmac.digest(bytes(32), key, "sha256")
    first = hmac.digest(main, b"Sticker Pack\x01", "sha256")
    return first, hmac.digest(main, first + b"Sticker Pack\x02", "sha256")


def signal_open(data, keys):
    aes, mac = keys
    if len(data) < 64 or not hmac.compare_digest(hmac.digest(mac, data[:-32], "sha256"), data[-32:]):
        raise Problem("the key in that link doesn't fit the pack")
    d = Cipher(algorithms.AES(aes), modes.CBC(data[:16])).decryptor()
    unpad = padding.PKCS7(128).unpadder()
    return unpad.update(d.update(data[16:-32]) + d.finalize()) + unpad.finalize()


def protobuf(data):
    """The fields of a message as (number, value)."""
    at = 0

    def varint():
        nonlocal at
        n = shift = 0
        while True:
            b = data[at]
            at += 1
            n |= (b & 127) << shift
            shift += 7
            if b < 128:
                return n
    while at < len(data):
        tag = varint()
        if tag & 7 == 0:
            value = varint()
        elif tag & 7 == 2:
            size = varint()
            value = data[at:at + size]
            at += size
        else:
            raise ValueError("unexpected field")
        yield tag >> 3, value


async def signal_pack(http, pack, key):
    tls = ssl.create_default_context(cafile=Path(__file__).with_name("signal-ca.pem")) if SIGNAL_URL.startswith("https") else False
    keys = signal_keys(key)

    async def part(path):
        status, data = await get(http, f"{SIGNAL_URL}/stickers/{pack}/{path}", ssl=tls)
        if status != 200:
            raise Problem("Signal doesn't have that pack" if status in (403, 404) else f"Signal answered with error {status}")
        return signal_open(data, keys)
    try:
        fields = list(protobuf(await part("manifest.proto")))
        title = next((v.decode() for n, v in fields if n == 1), "")
        ids = [dict(protobuf(v)).get(1, 0) for n, v in fields if n == 4]
    except (ValueError, IndexError):
        raise Problem("I can't read that Signal pack")
    if not ids or len(ids) > MAX_FILES:
        raise Problem(f"that pack has {len(ids)} stickers, it needs 1 to {MAX_FILES}")
    return title, items_from(await all_of([lambda i=i: part(f"full/{i}") for i in ids]))


# Telegram: only bots can ask for a pack.

async def telegram_pack(http, name):
    try:
        token = TELEGRAM_TOKEN.read_text().strip()
    except FileNotFoundError:
        token = ""
    if not token:
        raise Problem("Telegram packs need a one-time setup: run `set-telegram-token.sh` in the bot's folder on aibox. "
                      "Zips of Telegram packs work without it")

    async def call(method, **params):
        status, data = await get(http, f"{TELEGRAM_URL}/bot{token}/{method}", params=params)
        if status in (401, 404):
            raise Problem("Telegram doesn't accept the saved token, run `set-telegram-token.sh` again")
        try:
            answer = json.loads(data)
        except ValueError:
            answer = {}
        if not answer.get("ok"):
            raise Problem("Telegram doesn't have that pack" if status == 400 else f"Telegram answered with error {status}")
        return answer["result"]

    async def sticker(file_id):
        path = (await call("getFile", file_id=file_id))["file_path"]
        status, data = await get(http, f"{TELEGRAM_URL}/file/bot{token}/{path}")
        if status != 200:
            raise Problem(f"Telegram answered with error {status}")
        return data
    found = await call("getStickerSet", name=name)
    ids = [s["file_id"] for s in found["stickers"]]
    if not ids or len(ids) > MAX_FILES:
        raise Problem(f"that pack has {len(ids)} stickers, it needs 1 to {MAX_FILES}")
    # Titles often end with an advert, like "Cats :: @somebot".
    title = re.split(r"\s*(?:::|\||@|\bby @)", found.get("title", ""))[0]
    return title or name, items_from(await all_of([lambda i=i: sticker(i) for i in ids]))
