# Upstream engine integration

The complete upstream source is pinned at `vendor/desktop-rustcord` (upstream
commit `98bfd4e`). This is the first source-import step: the upstream tree is
available to this repository without replacing our Android application.

**Do not replace the existing mobile UI or theme engine.** The React/Tauri
application remains the Android presentation layer. The upstream source is
being adapted behind Rust interfaces and mobile-native bridges.

## Imported upstream components

| Upstream path | Purpose | Android status |
|---|---|---|
| `crates/discord` | Discord REST models/client and Gateway protocol | Source pinned; Android build/runtime integration not verified |
| `crates/rencord` | Native plugin hooks, settings, WASM plugin runtime and theme translation | Source pinned; Android sandbox/UI bridge not integrated |
| `crates/voice` | Voice protocol, audio/video and Go Live support | Source pinned; excluded from Android build pending platform port |
| `apps/rustcord` | Complete upstream desktop application and UI | Reference implementation; desktop shell is not copied into the Android UI |

## Current Rust feature gates

- `upstream-discord`: optional upstream Discord protocol crate.
- `upstream-plugins`: optional Rencord plugin engine and Discord models.
- `upstream-full`: enables the currently wired Discord and plugin crates.

All gates remain off by default. A dependency declaration or source checkout is
not counted as an implemented feature. Each gate must compile for Android and
be called by the application before it can be marked integrated.

## Port sequence

1. Preserve the current React mobile UI, navigation, and theme system.
2. Adapt and compile the protocol/model layer for Android, then connect it to
   the app's native command/event bridge.
3. Integrate Rencord hooks with message lifecycle events and expose plugin
   settings in the existing settings UI. Keep WASM plugins sandboxed and
   permission-gated.
4. Port voice using Android audio capture/playback APIs and the required
   foreground-service and runtime-permission lifecycle. Add MediaProjection
   only for user-approved screen sharing.
5. Replace desktop-only storage, notifications, clipboard, file picking,
   image/video decoding, and window APIs with Android equivalents.
6. Run Android builds and feature-level tests; mark features complete only
   after runtime verification.

## Discord account compatibility

The upstream desktop project warns that unofficial third-party clients can
put Discord accounts at risk. This Android port will not collect passwords or
ask users to paste session tokens. Discord OAuth scopes and supported API
routes do not provide unrestricted parity with the official personal-account
client; unsupported account actions must not be represented as working.

## Licensing

The upstream project is under PolyForm Noncommercial 1.0.0 and includes
separately licensed dependencies. Preserve its `LICENSE`,
`THIRD_PARTY_NOTICES.md`, and crate-level notices when copying or
redistributing source or binaries. This integration is for noncommercial use
under the upstream grant.
