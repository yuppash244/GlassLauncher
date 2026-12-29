# Rustcord production roadmap

## Implemented in this milestone
- Responsive mobile-first chat shell with server rail, channel navigation, DM list, message composer and member panel.
- Theme Studio controls for dark/light/AMOLED, accent, glass intensity and background atmosphere.
- Local theme JSON export.
- Shared Rust domain models and theme validation.
- Runnable Axum API with SQLite-backed users, sessions, channels, membership and messages.
- Argon2 password hashing, random bearer sessions stored as SHA-256 digests, session expiry and logout revocation.
- Channel owner/member checks; message authorship is derived from the authenticated session.
- Persistent message history with UUID identifiers and channel/time index.
- Web client integration for Rustcord account registration/sign-in, channel creation/listing, and API-backed message send/history.
- Channel member roster and owner-only username invitations, with membership-based access checks.

## Next implementation milestones
1. Replace five-second message polling with authenticated real-time events (WebSockets) and reconnect handling.
2. Add rate limiting, login throttling, account recovery and deployment hardening.
3. Move synchronous database and password-hashing work into bounded blocking workers; add performance/load tests.
4. Add durable direct-message conversations, friend requests, presence and real-time message events.
5. Add database migrations, backups, observability and production operations.
6. Supported Discord server integration through an appropriately permissioned bot; OAuth2 user scopes do not grant unrestricted personal-account messaging.
7. Tauri 2 Android/iOS build pipelines, native secure credential storage, voice/video, accessibility and signed releases.

When signed out, the chat shell uses local preview data. When signed in to a Rustcord account, joined channels, member rosters, and messages are loaded from the configured Rustcord API; new messages refresh through five-second polling. This does not synchronize Discord DMs or messages.

## Discord OAuth2 foundation

The web client includes an Authorization Code + PKCE (S256) sign-in flow requesting only `identify` and `guilds`. Configure `VITE_DISCORD_CLIENT_ID` and `VITE_DISCORD_REDIRECT_URI` in `apps/web/.env.local` using the exact redirect URI registered in the Discord Developer Portal. Never add a client secret to the app. The access token is held in memory only in this initial web implementation. Discord OAuth2 scopes do not grant unrestricted personal-account messaging.

## Discord guild list

After OAuth2 sign-in, Rustcord reads the current user's guild list using `GET /users/@me/guilds` and the `guilds` scope. This is a read-only server list, not channel or message synchronization. OAuth2 user scopes do not provide an unrestricted third-party personal-client messaging session.

## Message preview labelling

The chat view explicitly labels the current conversation as a local preview. Sample messages and the composer are local-only and are not sent to Discord.

## Rust backend API

See [BACKEND.md](BACKEND.md) for startup and endpoint examples. The service supports local accounts, sessions, owned/joined channels, membership rosters, owner-only member invitations, and persisted messages. The web client is connected to these endpoints. Message updates currently use five-second polling; real-time push, deployment hardening, and Android secure credential storage remain future work.
