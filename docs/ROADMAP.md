# Rustcord production roadmap

## Implemented in this milestone
- Responsive mobile-first chat shell with server rail, channel navigation, DM list, message composer and member panel.
- Theme Studio controls for dark/light/AMOLED, accent, glass intensity and background atmosphere.
- Local theme JSON export.
- Shared Rust domain models and theme validation.

## Next implementation milestones
1. Tauri 2 native shell, Android/iOS project generation and platform build workflows.
2. Secure OAuth2 flow and documented Discord API integration.
3. Real data repositories, message history, pagination and real-time event handling.
4. Backend service, database schema, rate limiting and observability for any Rustcord-owned services.
5. Voice/video transport, permissions and call lifecycle.
6. Automated tests, accessibility, threat modelling and signed releases.

The current UI uses sample data and local state. It is not yet connected to Discord or a production messaging backend. Do not represent sample messages as live messages.


## Discord OAuth2 foundation

The web client now includes an Authorization Code + PKCE (S256) sign-in flow requesting only `identify` and `guilds`. Configure `VITE_DISCORD_CLIENT_ID` and `VITE_DISCORD_REDIRECT_URI` in `apps/web/.env.local` using the exact redirect URI registered in the Discord Developer Portal. Enable Public Client for a client-secret-free PKCE exchange. Never add a client secret to the app. The access token is held in memory only in this initial web implementation; it is not persisted. Native secure token storage, refresh/re-authentication, guild synchronization, and message capabilities remain separate milestones. Discord OAuth2 scopes do not grant unrestricted personal-account messaging.
