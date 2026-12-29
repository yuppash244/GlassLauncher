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
