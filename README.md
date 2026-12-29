# Rustcord

Rust-first, mobile-first community client foundation.

## Stack
- Rust workspace for shared domain logic.
- React + TypeScript UI shell.
- Tauri 2 is the planned native desktop/mobile host.
- Supported Discord OAuth2/API integrations only.

## Development
```bash
cargo test --workspace
cd apps/web
npm install
npm run dev
```

This is the initial foundation. Authentication, live messaging, voice/video, and native packaging are subsequent milestones.
