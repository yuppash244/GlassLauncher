# Upstream engine integration

The upstream desktop RustCord source is pinned in `vendor/desktop-rustcord`.
The Android application keeps its existing React/Tauri UI and theme system;
upstream crates are exposed as optional Rust dependencies in the Tauri host.

## Feature gates

- `upstream-discord`: upstream Discord REST/Gateway protocol crate.
- `upstream-plugins`: Rencord plugin engine (also enables Discord models).
- `upstream-full`: enables the Discord and plugin crates that currently parse in the Android build.

These gates are deliberately **off by default**. This is a source integration
step, not a claim that all engines already compile or work on Android. The
upstream workspace targets desktop operating systems, uses a newer Rust
toolchain, and contains platform-specific capture/audio dependencies. Enable
each gate only after its Android build and runtime adapter has been validated.

## Android port requirements

1. Keep the React mobile UI and existing theme engine as the presentation layer.
2. Port and validate the upstream voice crate manifest, then replace desktop audio-device and screen-capture backends with Android AudioRecord/AudioTrack and MediaProjection integrations, including runtime permissions and foreground-service lifecycle handling.
3. Adapt the Discord protocol layer to a supported, compliant authentication
   and API model; never request or store a user's password or session token in
   the UI.
3. Replace desktop audio-device and screen-capture backends with Android
   AudioRecord/AudioTrack and MediaProjection integrations, with runtime
   permissions and foreground-service lifecycle handling.
4. Bridge plugin hooks to explicit app events and settings; sandbox untrusted
   plugin code and require user consent for privileged capabilities.
5. Gate desktop-only features behind capability checks and provide functional
   Android equivalents where possible.

## Licensing

The upstream project is under PolyForm Noncommercial 1.0.0 and includes
separately licensed dependencies. Preserve its LICENSE, THIRD_PARTY_NOTICES.md,
and crate-level notices when copying or distributing source/binaries. This
integration is for noncommercial use under the upstream grant.
