# Changes to the Stoat server

The server this app is made for runs changed versions of two parts of Stoat. As the AGPL-3.0 asks,
here are the changes. The app doesn't need them, and works with any Stoat server.

| File | Applies to | What it does |
|---|---|---|
| `file-server.patch` | [stoatchat/stoatchat](https://github.com/stoatchat/stoatchat) `v0.16.5` | Uploads of up to 6 GB without loading them into memory, and an upload limit per person |
| `web-app.patch` | [stoatchat/for-web](https://github.com/stoatchat/for-web) `7e46da7` | Files view, display names, login page, clearer upload errors |
| `uploads.sh` | | Keeps uploads in their own folder and moves them between drives |

Apply a patch with `git apply`, then build as the original project describes.
