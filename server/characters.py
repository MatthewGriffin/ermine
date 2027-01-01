"""Characters that people post as. Each person's list is in their account's settings, which only they can read."""
import io
import json
import re
import secrets
import warnings

from PIL import Image, ImageOps

import media

KEY = "own_characters"
MOST = 50
NAME_MAX = 32  # Stoat's limit for a name on a message
TAG_MAX = 16
SIZE = 256
MAX_BYTES = 20_000_000
MAX_PIXELS = 40_000_000
# Nothing else, or people could make the server open addresses in its own network
HOSTS = {"cdn.tupperbox.app", "cdn.discordapp.com", "media.discordapp.net", "cdn.pluralkit.me"}
FILE = re.compile(r"faces/[0-9a-f]{32}\.webp")


def clean_name(text):
    name = " ".join("".join(c if c.isprintable() else " " for c in str(text)).split())
    if not 1 <= len(name) <= NAME_MAX:
        raise media.Problem(f"a name needs 1 to {NAME_MAX} letters")
    return name


def clean_tag(text):
    """What goes before or after a message to post it as a character."""
    tag = str(text or "").strip()
    if len(tag) > TAG_MAX:
        raise media.Problem(f"a prefix can have up to {TAG_MAX} letters")
    if tag.startswith(("!", "/")):
        raise media.Problem("a prefix can't start with ! or /, as those are for commands")
    return tag


def read(text):
    try:
        found = json.loads(text)["characters"]
    except (TypeError, ValueError, KeyError):
        return []
    return [c for c in found if isinstance(c, dict) and isinstance(c.get("name"), str)
            and (c.get("file") is None or FILE.fullmatch(str(c["file"])))] if isinstance(found, list) else []


def write(items):
    return json.dumps({"v": 1, "characters": items}, ensure_ascii=False, separators=(",", ":"))


def find(items, name):
    key = " ".join(name.split()).casefold()
    return next((c for c in items if c["name"].casefold() == key), None)


def put(items, name, file=None, before=None, after=None):
    """The list with this character added, or changed if there's one with that name. None leaves something as it is."""
    old = find(items, name)
    new = {**(old or {}), "name": name}
    for field, value in (("file", file), ("before", before), ("after", after)):
        if value is not None:
            new[field] = value
            if not value:
                del new[field]
    left = [c for c in items if c is not old]
    if len(left) >= MOST:
        raise media.Problem(f"you have {MOST} characters, which is the most. Remove one first")
    tags = tag_of(new)
    if tags != ("", "") and any(tag_of(c) == tags for c in left):
        raise media.Problem(f"you already use {' … '.join(t for t in tags if t)} for another character")
    return sorted(left + [new], key=lambda c: c["name"].casefold())


def tag_of(character):
    return character.get("before", "").casefold(), character.get("after", "").casefold()


def rename(items, arg):
    """For `old name to new name`, where both can have a "to" in them."""
    for m in re.finditer(r"\s+to\s+", arg, re.I):
        old = find(items, arg[:m.start()])
        if old:
            new = clean_name(arg[m.end():])
            if find(items, new) not in (None, old):
                raise media.Problem("you already have a character with that name")
            return sorted([{**old, "name": new} if c is old else c for c in items], key=lambda c: c["name"].casefold()), new
    raise media.Problem("write it like `!renamecharacter Old name to New name`")


def face(data):
    """Any picture as a small square. An animation keeps its first frame."""
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", Image.DecompressionBombWarning)
            with Image.open(io.BytesIO(data), formats=["PNG", "JPEG", "GIF", "WEBP"]) as source:
                if source.width * source.height > MAX_PIXELS:
                    raise media.Problem("that picture is too large")
                image = ImageOps.exif_transpose(source).convert("RGBA")
        out = io.BytesIO()
        ImageOps.fit(image, (SIZE, SIZE), Image.LANCZOS).save(out, "WEBP", quality=90)
        return out.getvalue()
    except media.Problem:
        raise
    except Exception:
        raise media.Problem("that isn't a picture I can read. Use a PNG, JPG, GIF or WebP")


def keep(data):
    """Saves a picture. It stays for good, as messages that were sent with it show it from here."""
    file = f"faces/{secrets.token_hex(16)}.webp"
    media.write(media.FOLDER / file, data)
    return file


def from_export(data):
    """The characters in a file that Tupperbox or PluralKit made: name, what goes before and after, picture address."""
    try:
        d = json.loads(data)
        found = d.get("tuppers") or d.get("members")
        assert isinstance(found, list) and found
    except (ValueError, AttributeError, AssertionError, RecursionError):
        raise media.Problem("that isn't a file from Tupperbox or PluralKit. Use `tul!export` or `pk;export` on Discord to get one")
    out, used = [], set()
    for c in found:
        if not isinstance(c, dict) or not isinstance(c.get("name"), str):
            continue
        tags = c.get("brackets") or next(
            ([t.get("prefix"), t.get("suffix")] for t in c.get("proxy_tags") or [] if isinstance(t, dict)), None) or []
        before, after = (list(tags) + ["", ""])[:2] if isinstance(tags, list) else ("", "")
        try:
            name = clean_name(" ".join(str(c.get("display_name") or c["name"]).split())[:NAME_MAX])
        except media.Problem:
            continue
        try:
            before, after = clean_tag(before), clean_tag(after)
        except media.Problem:
            before = after = ""
        if name.casefold() in used:
            continue
        used.add(name.casefold())
        out.append((name, before, after, c.get("avatar_url") if isinstance(c.get("avatar_url"), str) else None))
    if not out:
        raise media.Problem("there are no characters in that file")
    return out
