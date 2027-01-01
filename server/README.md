# Changes to the Stoat server

The server this app is made for runs changed versions of two parts of Stoat. As the AGPL-3.0 asks,
here are the changes. The app doesn't need them, and works with any Stoat server.

| File | Applies to | What it does |
|---|---|---|
| `file-server.patch` | [stoatchat/stoatchat](https://github.com/stoatchat/stoatchat) `v0.16.5` | Uploads of up to 6 GB without loading them into memory, an upload limit per person, photos of up to 210 megapixels, cancelled uploads that leave nothing behind, files that can be forwarded without uploading them again, and pictures, videos, sounds and PDFs that open in the browser instead of being downloaded |
| `web-app.patch` | [stoatchat/for-web](https://github.com/stoatchat/for-web) `7e46da7` | Files view, stickers, soundboard, own characters, friends that update by themselves, emoji codes typed in full, display names, login page, clearer upload errors, waiting when uploads come too fast, cancelling uploads, forwarding messages, and a third of the download at the first visit |
| `uploads.sh` | | Keeps uploads in their own folder and moves them between drives |
| `media.py`, `draw.py` | | Turns pictures and sounds into the files below. Our bot uses it |
| `characters.py` | | Keeps the characters people post as, and reads them from Tupperbox and PluralKit. Our bot uses it |
| `packs.py` | | Reads whole packs from a zip, or from a Signal or Telegram link |

Apply a patch with `git apply`, then build as the original project describes. `web-app.patch` also changes the
`packages/stoat.js` submodule, so run `git submodule update --init packages/stoat.js` first.

## A faster start of the web app

Stoat's own Caddyfile sends the web app uncompressed, and browsers fetch all of it at every visit. This in place of
the last `reverse_proxy` in it helps with both:

```
# The web app. Its files have new names whenever they change, so browsers can keep them.
route {
	encode zstd gzip
	@kept path /assets/*
	reverse_proxy @kept http://web:5000 {
		@found header Content-Type *
		@page header Content-Type text/html*
		handle_response @page {
			header Cache-Control no-cache
			copy_response
		}
		handle_response @found {
			header Cache-Control "public, max-age=31536000, immutable"
			copy_response
		}
	}
	header Cache-Control no-cache
	reverse_proxy http://web:5000
}
```

## Stickers and sounds

The app and the web app show a sticker tab and a soundboard if the server has
`/stoat-assets/custom/media.json`. Stoat's own Caddyfile already serves that folder, `assets/custom`:

```json
{
  "version": 1,
  "stickers": [{ "name": "wave", "file": "stickers/1f3a.webp", "width": 320, "height": 320, "pack": "cats" }],
  "sounds": [{ "name": "airhorn", "file": "sounds/9c2e.wav", "ms": 1200 }]
}
```

People can also have their own stickers and sounds. Our bot keeps those lists, in the same form, in their
account's `own_stickers` and `own_sounds` settings, which only they can read. The files are
`own/<32 random hex digits>.webp` and `.wav`.

`pack` can be left out. Stickers or sounds with the same one are shown together under its name. Names must be unique.

Stickers are sent as pictures named `sticker-<name>.webp`, so every app can show them. Sounds must be
WAV files with 48 kHz, 16-bit, mono sound. They are mixed into the microphone, so every app plays them.

## Characters

People can post under another name and picture, which Stoat calls a masquerade. Our bot keeps each person's
characters in their `own_characters` setting, and the pictures in `faces/`. In a server, this needs the
Masquerade permission, which new servers don't give to anyone.

`packs.py` needs Signal's own certificate authority as `signal-ca.pem` beside it, which is part of
[signalstickers-client](https://github.com/signalstickers/signalstickers-client).

## Files per message

The app sends as many files in one message as the server allows. That's 5, unless `Revolt.toml` says otherwise:

```toml
[features.limits.default]
message_attachments = 20
```
