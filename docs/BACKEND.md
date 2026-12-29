# Rustcord backend API (development stage)

The `rustcord-server` crate now includes a runnable Axum HTTP service. It is a development scaffold, not a production messaging service: messages are held in memory and are lost when the process exits.

## Start locally

From the repository root:

```sh
RUSTCORD_API_TOKEN='replace-this-with-a-long-random-value' cargo run -p rustcord-server
```

The server binds to `127.0.0.1:8080` by default. You can set `RUSTCORD_BIND` to another socket address when deliberately testing from another device. Do not expose this development service to the public internet.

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

The page response contains `items` and `next_offset`. Page sizes are limited to 100, and message content is limited to 4,000 Unicode characters.

## Before production

This initial API uses one shared bearer token and accepts `author_id` in the request body for local development. It does not yet provide user identity, authorization rules, durable database storage, rate limiting, abuse controls, WebSocket events, or secure production secret management. Replace the development token with real per-user authentication and derive the author identity from the authenticated session before exposing message creation to users. The server is not connected to the web UI or Discord yet.
