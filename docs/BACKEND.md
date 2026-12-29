# Rustcord backend API (development stage)

Rustcord now has a SQLite-backed API with account registration, password login, revocable bearer sessions, channel ownership/membership, and persistent messages. This is an early self-hosted service foundation, not yet a public production service.

## Start locally

From the repository root:

```sh
cargo run -p rustcord-server
```

The server binds to `127.0.0.1:8080` by default and creates `rustcord.db` in the current directory. Set `RUSTCORD_DATABASE_PATH` to choose a database file and `RUSTCORD_BIND` to change the listening address. Keep it bound to loopback unless you have deliberately configured a trusted network and firewall.

## Authentication endpoints

- `POST /v1/auth/register` — create an account and return a session.
- `POST /v1/auth/login` — verify a password and create a session.
- `GET /v1/auth/me` — return the authenticated user.
- `POST /v1/auth/logout` — revoke the current session.
- `GET /health` — public health check.

Usernames must be 3–24 ASCII letters, numbers, or underscores. Passwords must be 10–128 characters. Passwords are hashed with Argon2id using a random salt. The server issues a 256-bit random bearer token, stores only its SHA-256 digest, and expires sessions after 30 days. Keep the returned access token private; never place it in logs or source control.

### Register

```sh
curl -X POST 'http://127.0.0.1:8080/v1/auth/register' \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"a-long-unique-password"}'
```

The response contains `user`, `access_token`, `token_type`, and `expires_at` (Unix seconds).

### Use the session

```sh
curl 'http://127.0.0.1:8080/v1/auth/me' \
  -H 'Authorization: Bearer YOUR_ACCESS_TOKEN'
```

## Channels and messages

- `POST /v1/channels` — create a channel; the creator becomes its owner and first member.
- `POST /v1/channels/{channel_id}/members` — owner adds an existing user by username.
- `POST /v1/channels/{channel_id}/messages` — create a message.
- `GET /v1/channels/{channel_id}/messages?limit=50&offset=0` — retrieve channel history.

All channel and message endpoints require a valid bearer session. Only channel members can read or write messages; only the channel owner can add members. Message authorship is derived from the authenticated session, not accepted from the request body.

### Create a channel and send a message

```sh
curl -X POST 'http://127.0.0.1:8080/v1/channels' \
  -H 'Authorization: Bearer YOUR_ACCESS_TOKEN' \
  -H 'Content-Type: application/json' \
  -d '{"name":"general"}'
```

Use the returned channel `id`:

```sh
curl -X POST 'http://127.0.0.1:8080/v1/channels/CHANNEL_ID/messages' \
  -H 'Authorization: Bearer YOUR_ACCESS_TOKEN' \
  -H 'Content-Type: application/json' \
  -d '{"content":"Hello Rustcord"}'
```

## Security and remaining work

SQLite stores Argon2 password hashes, hashed session tokens, channel membership, and messages. Raw bearer tokens are not stored. This is still an early version: add rate limiting and login throttling, account recovery, email verification or another anti-abuse policy, security headers, TLS/reverse-proxy deployment guidance, automated database backups, and load testing before public exposure. Synchronous SQLite and password hashing currently run in request handlers; move CPU/blocking work to a bounded blocking pool before higher concurrency. The web UI is not yet connected to this account/API flow, and Discord OAuth2 remains a separate integration.
