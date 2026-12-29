# Rustcord production roadmap

## Implemented in this milestone
- Responsive mobile-first chat shell with server rail, channel navigation, DM list, message composer and member panel.
- Theme Studio controls for dark/light/AMOLED, accent, glass intensity and background atmosphere.
- Local theme JSON export.
- Shared Rust domain models and theme validation.
- Rust message repository contract with thread-safe in-memory storage, validation, stable ordering and offset pagination.
- Runnable Axum development API with a public health endpoint and bearer-token-protected message create/list endpoints.

## Next implementation milestones
1. Tauri 2 native shell, Android/iOS project generation and platform build workflows.
2. Secure OAuth2 flow and documented Discord API integration.
3. Replace development in-memory storage with a durable database and database migrations.
4. Replace the shared development API token with per-user authentication and server-derived identity; add channel membership/authorization.
5. Real-time event delivery, rate limiting, abuse controls and observability for Rustcord-owned services.
6. Supported Discord server integration through an appropriately permissioned bot; OAuth2 user scopes do not grant unrestricted personal-account messaging.
7. Voice/video transport, permissions and call lifecycle.
8. Automated tests, accessibility, threat modelling and signed releases.

The current UI uses sample data and local state. It is not yet connected to this API or Discord. Do not represent sample messages as live messages.

## Discord OAuth2 foundation

The web client includes an Authorization Code + PKCE (S256) sign-in flow requesting only `identify` and `guilds`. Configure `VITE_DISCORD_CLIENT_ID` and `VITE_DISCORD_REDIRECT_URI` in `apps/web/.env.local` using the exact redirect URI registered in the Discord Developer Portal. Enable Public Client for a client-secret-free PKCE exchange. Never add a client secret to the app. The access token is held in memory only in this initial web implementation; it is not persisted. Native secure token storage, refresh/re-authentication, guild synchronization, and message capabilities remain separate milestones. Discord OAuth2 scopes do not grant unrestricted personal-account messaging.

## Discord guild list

After OAuth2 sign-in, Rustcord reads the current user's guild list using the documented `GET /users/@me/guilds` endpoint and the `guilds` scope. Server icons are loaded from Discord's public CDN when an icon hash is available; server ownership is labelled. This is a read-only server list, not channel or message synchronization. OAuth2 user scopes do not provide an unrestricted third-party personal-client messaging session. The message composer remains local sample state until a supported messaging architecture is implemented.

## Message preview labelling

The chat view explicitly labels the current conversation as a local preview. Sample messages and the composer are local-only and are not sent to Discord. This prevents the connected account/server list from implying live messaging support.

## Rust message API

The server crate exposes a development Axum API. See [BACKEND.md](BACKEND.md) for local startup and endpoint examples. The health route is public; message routes require a bearer token. Data remains in memory and the shared token is a local development gate, not production user authentication. The web client is not connected to this API yet.
