# Upstream RustCord Android port

This project incorporates the upstream desktop RustCord source as a Git submodule at
`vendor/desktop-rustcord`, pinned to upstream commit
`98bfd4e2495cdcb19a21305a5ddc5c48c962dea8`.

Upstream: https://github.com/VRonGitHub/RustCord

## Integration boundary

- Keep the existing Rustcord mobile UI in `apps/web`.
- Keep the existing Rustcord theme/preferences implementation and its storage format.
- Treat the upstream desktop UI and desktop shell as reference/source components, not as replacements for our mobile UI.
- Port reusable Discord protocol, networking, voice, media, and Rencord functionality into Android-compatible Rust crates incrementally.
- Replace desktop-only OS integrations with Android equivalents; do not silently drop their user-facing capabilities.

The upstream project is licensed under PolyForm Noncommercial 1.0.0, with separately licensed
components and third-party notices. Its required notice and licence are retained in the submodule.
Read `vendor/desktop-rustcord/LICENSE` and `vendor/desktop-rustcord/THIRD_PARTY_NOTICES.md`
before copying individual files into this repository or distributing builds. This repository's
own files retain their own licences; the upstream licence does not automatically relicense
unrelated Rustcord code.

The submodule is pinned intentionally: updates must be reviewed and tested rather than silently
tracking upstream main.
