# Stoatmeal

A native Android app for [Stoat](https://stoat.chat) chat servers, including ones you host yourself.
It is a fork of [Stoat for Android](https://github.com/stoatchat/for-android) 2.0.4, written in Kotlin
with Jetpack Compose. It is not made or endorsed by the Stoat team.

## What is different from Stoat for Android

- **Pick your server.** Type its domain on the first screen. The app reads
  `https://<domain>/.well-known/stoat`, falls back to `https://<domain>/api`, and takes the addresses
  for files, live updates and voice from the server's answer. One server is active at a time.
- **Notifications without Firebase.** They use standard Web Push (UnifiedPush), which self-hosted
  servers support out of the box. Google Play services deliver them. Phones without those can use a
  UnifiedPush app such as ntfy, but then servers up to 0.16.6 only produce a generic "something new"
  notice, because the message text is encrypted in a format ntfy cannot pass on.
- **Updates itself** from the GitHub releases of the repository that built it. The Flatpak, RPM and tar.gz
  only tell you about a new version and download it.
- **Your login stays with your server.** The session token is only sent to the server that issued it.
- **Its own look**, in light and dark, with an accent colour everyone can change under
  Settings > Appearance.
- Features that only exist on the official deployment (Discover, release notes, region
  checks) are hidden on other servers.

## Building

You need the Android SDK and a JDK. Copying `stoatbuild.properties.example` to
`stoatbuild.properties` is optional and lets you change the settings below.

    ./gradlew :app:assembleRelease
    ./gradlew :core:api:testAndroidHostTest :shared:testAndroidHostTest :app:testDebugUnitTest

APKs end up in `app/build/outputs/apk/`. Phones need the `arm64-v8a` one.

| Setting in `stoatbuild.properties` | Purpose |
|---|---|
| `instance.host` | Domain whose links open in the app. The server must also serve `/.well-known/assetlinks.json`. |
| `update.repo` | `OWNER/REPO` whose releases the app updates from. GitHub Actions fills this in. |
| `build.allow_http` | `true` allows servers without HTTPS. Passwords then travel unprotected. |

Release builds are signed when `keystore.local.properties` exists, with `storeFile`, `keyAlias` and
`storePassword`. Keep that key: updates only install over builds signed with the same one.

## Releasing an update

GitHub Actions tests, builds, signs and publishes each release. Either push a tag:

    git tag v1.0.1
    git push origin v1.0.1

or, with the GitHub CLI, `gh workflow run release.yml -f version=1.0.1`. The APKs appear under
Releases, and installed copies offer the update within about 12 hours, or straight away under
Settings > Check for updates. This needs a public repository. Every version must be higher than the
last, or phones refuse the update.

One-time setup: run `scripts/upload-signing-key.sh OWNER/REPO` on the computer that has the signing
key. To make links to your server open in the app, also add a repository variable named
`INSTANCE_HOST` with its domain.

## Updating from Stoat for Android

    git fetch upstream
    git merge upstream/dev

The `chat.stoat` package names are unchanged to keep merges small.

## Licence

AGPL-3.0, like the original; see `LICENCE`. If you give somebody the app, you must also offer them
its source code, including your changes.

Our own changes to the Stoat server are in [`server`](server).
