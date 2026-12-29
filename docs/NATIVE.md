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
