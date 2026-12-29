# Rustcord backend API (development stage)

The `rustcord-server` crate includes an Axum HTTP service and a SQLite-backed message repository. Messages are stored in a local database file and survive server restarts. This remains a development scaffold, not a production multi-user service.

## Start locally

From the repository root:

```sh
RUSTCORD_API_TOKEN='replace-this-with-a-long-random-value' cargo run -p rustcord-server
```

The server binds to `127.0.0.1:8080` by default and creates `rustcord.db` in the current directory. Set `RUSTCORD_DATABASE_PATH` to choose another database file. Set `RUSTCORD_BIND` only when deliberately testing from another device. Do not expose this development service to the public internet.

## Endpoints

- `GET /health` — public service health check.
- `POST /v1/channels/{channel_id}/messages` — create a message.
- `GET /v1/channels/{channel_id}/messages?limit=50&offset=0` — list a channel's messages.

All message endpoints require `Authorization: Bearer <RUSTCORD_API_TOKEN>`.

### Create a message

```sh
curl -X POST 'http://127.0.0.1:8080/v1/channels/general/messages' \
  -H 'Authorization: Bearer replace-this-with-a-long-random-value' \
  -H 'Content-Type: application/json' \
  -d '{"author_id":"local-user","content":"Hello Rustcord"}'
```

### Read messages

```sh
curl 'http://127.0.0.1:8080/v1/channels/general/messages?limit=50&offset=0' \
  -H 'Authorization: Bearer replace-this-with-a-long-random-value'
```

The page response contains `items` and `next_offset`. Page sizes are limited to 100, and message content is limited to 4,000 Unicode characters. Message IDs are generated as UUIDs to avoid collisions when the server restarts.

## Storage and current limitations

SQLite uses a unique message ID, a channel/time index, and WAL journaling. Schema creation runs automatically when the server starts. The in-memory repository remains available for isolated tests.

This initial API still uses one shared bearer token and accepts `author_id` in the request body for local development. It does not yet provide real user identity, channel-membership authorization, rate limiting, abuse controls, WebSocket events, or production secret management. Before exposing message creation to users, replace the shared token with per-user authentication and derive author identity from the authenticated session. Synchronous SQLite calls should move to a dedicated blocking worker pool or async database driver as concurrency grows. The server is not connected to the web UI or Discord yet.
