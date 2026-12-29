# Native application shell

Rustcord now includes a Tauri 2 application host under `apps/web/src-tauri`.
The same React interface is used for web preview and native desktop/mobile builds.

## Requirements

- Node.js 20.19+ or 22.12+
- Rust stable toolchain
- For Android: Android Studio / Android SDK, Android NDK, Java 17, and the Rust Android targets
- For iOS: macOS with Xcode and the iOS Rust targets

## Run the desktop host

```bash
cd apps/web
npm install
npm run tauri dev
```

## Initialize Android

```bash
cd apps/web
npm install
npm run tauri:android:init
npm run tauri:android:dev
```

Build an Android package with:

```bash
npm run tauri:android:build
```

The first Android initialization generates platform project files and may require accepting Android SDK licenses. Release signing and store distribution still need to be configured.

## Native bridge

`src/native.ts` exposes a typed wrapper for the Rust `get_app_info` command. The bridge is intentionally small until authentication and data access are implemented using supported Discord OAuth2/API flows.


## Runtime bridge status

The app header displays whether Rustcord is running in a browser preview or inside the Tauri native host. In a native host it calls the Rust `get_app_info` command and reports the native app version and operating-system platform in the status tooltip. A bridge error is shown if the native command cannot be reached; browser previews do not attempt the native call.


## Running the Rustcord API

From the repository root, run:

```sh
cargo run -p rustcord-server
```

The API listens on `http://127.0.0.1:8787` by default and creates `rustcord.sqlite3` in the current directory. Override the bind address with `RUSTCORD_BIND` and the database path with `RUSTCORD_DATABASE`.

The web client account screen uses `VITE_RUSTCORD_API_URL` (default `http://127.0.0.1:8787`). Create `apps/web/.env.local` with that variable if the API is hosted elsewhere. The development API currently permits cross-origin requests; production deployment should put the API behind a same-origin HTTPS reverse proxy and add rate limiting/TLS and operational hardening.


## Live channel updates

Authenticated Rustcord chat uses a WebSocket at
`/v1/channels/{channel_id}/ws`. The client sends its access token in the first
WebSocket frame (not in the URL); the server checks that the session is valid
and that the user belongs to the requested channel. New messages are broadcast
to connected members of that channel. The browser client falls back to
15-second REST refreshes while the socket is unavailable and retries the
connection. The current broadcast fan-out is process-local; horizontally
scaled deployments will need a shared event broker.


## Automated Android test build

The repository's `.github/workflows/android-build.yml` workflow initializes the
Tauri Android project in CI using the current Android setup action (the retired
SDK `tools` package is not requested) and creates an ARM64 debug APK. The APK is uploaded
as the `rustcord-android-debug-arm64` workflow artifact. It is a test build,
not a Play Store-signed production release.

To build locally, install Java 17, Android SDK Platform/Platform-Tools,
Build-Tools, NDK side-by-side, and the `aarch64-linux-android` Rust target,
then run:

```sh
cd apps/web
npm install
npm run tauri:android:init -- --ci --skip-targets-install
npm run tauri:android:build:apk
```

Set the GitHub repository variable `RUSTCORD_API_URL` to the deployed Rustcord
API base URL before producing a device-connected build. It must be reachable
from the phone over HTTPS (with WebSocket support for live updates). Without
that variable, the current development default `127.0.0.1:8787` points to the
phone itself when installed on a device, so account and server chat will not
connect until an API endpoint is configured.
