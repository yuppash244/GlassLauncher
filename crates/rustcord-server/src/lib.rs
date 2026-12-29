//! Rustcord's first HTTP API service.
//!
//! The current server intentionally uses in-memory storage and a single
//! development bearer token. Bind to loopback by default; this is not a
//! production deployment configuration.

use axum::{
    body::{to_bytes, Body},
    extract::{Path, Query, State},
    http::{header::AUTHORIZATION, HeaderMap, Request, StatusCode},
    response::{IntoResponse, Response},
    routing::get,
    Json, Router,
};
use chrono::{SecondsFormat, Utc};
use rustcord_core::Message;
use serde::{Deserialize, Serialize};
use std::{
    collections::HashMap,
    sync::{
        atomic::{AtomicU64, Ordering},
        Arc, RwLock,
    },
};

const MAX_PAGE_SIZE: usize = 100;
const DEFAULT_PAGE_SIZE: usize = 50;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum StoreError {
    EmptyField(&'static str),
    EmptyContent,
    ContentTooLong { max_chars: usize },
    InvalidPageSize { max: usize },
    DuplicateMessageId,
    LockPoisoned,
}

pub type StoreResult<T> = Result<T, StoreError>;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MessagePage {
    pub items: Vec<Message>,
    /// Offset to pass to the next request, or None when the page is complete.
    pub next_offset: Option<usize>,
}

/// Persistence boundary. A database-backed implementation can replace the
/// in-memory store without changing HTTP handlers.
pub trait MessageRepository: Send + Sync {
    fn append(&self, message: Message) -> StoreResult<()>;
    fn list_channel(
        &self,
        channel_id: &str,
        offset: usize,
        limit: usize,
    ) -> StoreResult<MessagePage>;
}

#[derive(Default)]
pub struct InMemoryMessageRepository {
    messages: RwLock<HashMap<String, Vec<Message>>>,
}

impl InMemoryMessageRepository {
    pub fn new() -> Self {
        Self::default()
    }
}

impl MessageRepository for InMemoryMessageRepository {
    fn append(&self, message: Message) -> StoreResult<()> {
        if message.id.trim().is_empty() {
            return Err(StoreError::EmptyField("id"));
        }
        if message.channel_id.trim().is_empty() {
            return Err(StoreError::EmptyField("channel_id"));
        }
        if message.author_id.trim().is_empty() {
            return Err(StoreError::EmptyField("author_id"));
        }
        if message.created_at.trim().is_empty() {
            return Err(StoreError::EmptyField("created_at"));
        }
        if message.content.trim().is_empty() {
            return Err(StoreError::EmptyContent);
        }
        if message.content.chars().count() > 4_000 {
            return Err(StoreError::ContentTooLong { max_chars: 4_000 });
        }

        let mut channels = self.messages.write().map_err(|_| StoreError::LockPoisoned)?;
        if channels
            .values()
            .any(|items| items.iter().any(|item| item.id == message.id))
        {
            return Err(StoreError::DuplicateMessageId);
        }

        let channel = channels.entry(message.channel_id.clone()).or_default();
        channel.push(message);
        channel.sort_by(|a, b| {
            a.created_at
                .cmp(&b.created_at)
                .then_with(|| a.id.cmp(&b.id))
        });
        Ok(())
    }

    fn list_channel(
        &self,
        channel_id: &str,
        offset: usize,
        limit: usize,
    ) -> StoreResult<MessagePage> {
        if limit == 0 || limit > MAX_PAGE_SIZE {
            return Err(StoreError::InvalidPageSize { max: MAX_PAGE_SIZE });
        }

        let channels = self.messages.read().map_err(|_| StoreError::LockPoisoned)?;
        let all = channels.get(channel_id).map(Vec::as_slice).unwrap_or(&[]);
        let start = offset.min(all.len());
        let end = start.saturating_add(limit).min(all.len());
        let items = all[start..end].to_vec();
        let next_offset = (end < all.len()).then_some(end);

        Ok(MessagePage { items, next_offset })
    }
}

#[derive(Clone)]
struct ApiState {
    repository: Arc<dyn MessageRepository>,
    api_token: Arc<str>,
    next_message_id: Arc<AtomicU64>,
}

impl ApiState {
    fn new(api_token: String) -> Self {
        Self {
            repository: Arc::new(InMemoryMessageRepository::new()),
            api_token: Arc::from(api_token),
            next_message_id: Arc::new(AtomicU64::new(1)),
        }
    }
}

#[derive(Debug, Deserialize)]
struct Pagination {
    limit: Option<usize>,
    offset: Option<usize>,
}

#[derive(Debug, Deserialize)]
struct CreateMessageRequest {
    author_id: String,
    content: String,
}

#[derive(Debug, Serialize)]
struct ErrorBody {
    error: String,
}

fn error(status: StatusCode, message: impl Into<String>) -> Response {
    (status, Json(ErrorBody { error: message.into() })).into_response()
}

fn token_matches(candidate: &str, expected: &str) -> bool {
    let candidate = candidate.as_bytes();
    let expected = expected.as_bytes();
    let mut difference = candidate.len() ^ expected.len();
    for index in 0..candidate.len().max(expected.len()) {
        difference |= usize::from(
            candidate.get(index).copied().unwrap_or(0)
                ^ expected.get(index).copied().unwrap_or(0),
        );
    }
    difference == 0
}

fn is_authorized(headers: &HeaderMap, expected_token: &str) -> bool {
    let Some(value) = headers.get(AUTHORIZATION).and_then(|value| value.to_str().ok()) else {
        return false;
    };
    let Some(candidate) = value.strip_prefix("Bearer ") else {
        return false;
    };
    token_matches(candidate, expected_token)
}

fn store_error_response(store_error: StoreError) -> Response {
    match store_error {
        StoreError::EmptyField(field) => error(
            StatusCode::BAD_REQUEST,
            format!("'{field}' must not be empty"),
        ),
        StoreError::EmptyContent => error(StatusCode::BAD_REQUEST, "Message content is empty"),
        StoreError::ContentTooLong { max_chars } => error(
            StatusCode::PAYLOAD_TOO_LARGE,
            format!("Message exceeds the {max_chars}-character limit"),
        ),
        StoreError::InvalidPageSize { max } => error(
            StatusCode::BAD_REQUEST,
            format!("Page size must be between 1 and {max}"),
        ),
        StoreError::DuplicateMessageId => error(
            StatusCode::CONFLICT,
            "Message identifier already exists",
        ),
        StoreError::LockPoisoned => error(
            StatusCode::INTERNAL_SERVER_ERROR,
            "Message storage is temporarily unavailable",
        ),
    }
}

async fn health() -> Json<serde_json::Value> {
    Json(serde_json::json!({ "status": "ok", "service": "rustcord-server" }))
}

async fn list_messages(
    State(state): State<ApiState>,
    Path(channel_id): Path<String>,
    Query(pagination): Query<Pagination>,
    headers: HeaderMap,
) -> Response {
    if !is_authorized(&headers, &state.api_token) {
        return error(StatusCode::UNAUTHORIZED, "A valid bearer token is required");
    }
    if channel_id.trim().is_empty() {
        return error(StatusCode::BAD_REQUEST, "Channel identifier must not be empty");
    }

    let limit = pagination.limit.unwrap_or(DEFAULT_PAGE_SIZE);
    let offset = pagination.offset.unwrap_or(0);
    match state.repository.list_channel(&channel_id, offset, limit) {
        Ok(page) => Json(page).into_response(),
        Err(store_error) => store_error_response(store_error),
    }
}

async fn create_message(
    State(state): State<ApiState>,
    Path(channel_id): Path<String>,
    headers: HeaderMap,
    Json(request): Json<CreateMessageRequest>,
) -> Response {
    if !is_authorized(&headers, &state.api_token) {
        return error(StatusCode::UNAUTHORIZED, "A valid bearer token is required");
    }
    if channel_id.trim().is_empty() {
        return error(StatusCode::BAD_REQUEST, "Channel identifier must not be empty");
    }

    let message = Message {
        id: format!(
            "msg-{}",
            state.next_message_id.fetch_add(1, Ordering::Relaxed)
        ),
        channel_id,
        author_id: request.author_id,
        content: request.content,
        created_at: Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true),
        edited_at: None,
    };

    match state.repository.append(message.clone()) {
        Ok(()) => (StatusCode::CREATED, Json(message)).into_response(),
        Err(store_error) => store_error_response(store_error),
    }
}

/// Build the API router with a required bearer token.
///
/// `GET /health` is public. Message routes require
/// `Authorization: Bearer <token>`.
pub fn router(api_token: impl Into<String>) -> Router {
    let state = ApiState::new(api_token.into());
    Router::new()
        .route("/health", get(health))
        .route(
            "/v1/channels/{channel_id}/messages",
            get(list_messages).post(create_message),
        )
        .with_state(state)
}

/// Run the HTTP server on the provided Tokio listener.
pub async fn serve(
    listener: tokio::net::TcpListener,
    api_token: impl Into<String>,
) -> std::io::Result<()> {
    axum::serve(listener, router(api_token)).await
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::body::to_bytes;
    use tower::ServiceExt;

    #[test]
    fn bearer_token_comparison_checks_full_value() {
        assert!(token_matches("secret", "secret"));
        assert!(!token_matches("secret", "secret2"));
        assert!(!token_matches("Secret", "secret"));
    }

    #[tokio::test]
    async fn health_is_public_but_message_routes_are_protected() {
        let app = router("test-token");

        let health_response = app
            .clone()
            .oneshot(Request::builder().uri("/health").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(health_response.status(), StatusCode::OK);

        let protected_response = app
            .oneshot(
                Request::builder()
                    .uri("/v1/channels/general/messages")
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(protected_response.status(), StatusCode::UNAUTHORIZED);
    }

    #[tokio::test]
    async fn authenticated_client_can_create_and_read_a_message() {
        let app = router("test-token");
        let post = Request::builder()
            .method("POST")
            .uri("/v1/channels/general/messages")
            .header(AUTHORIZATION, "Bearer test-token")
            .header("content-type", "application/json")
            .body(Body::from(
                serde_json::json!({
                    "author_id": "user-123",
                    "content": "Hello Rustcord"
                })
                .to_string(),
            ))
            .unwrap();

        let created = app.clone().oneshot(post).await.unwrap();
        assert_eq!(created.status(), StatusCode::CREATED);
        let created_body = to_bytes(created.into_body(), usize::MAX).await.unwrap();
        let message: Message = serde_json::from_slice(&created_body).unwrap();
        assert_eq!(message.content, "Hello Rustcord");
        assert_eq!(message.author_id, "user-123");

        let get = Request::builder()
            .uri("/v1/channels/general/messages")
            .header(AUTHORIZATION, "Bearer test-token")
            .body(Body::empty())
            .unwrap();
        let listed = app.oneshot(get).await.unwrap();
        assert_eq!(listed.status(), StatusCode::OK);
        let listed_body = to_bytes(listed.into_body(), usize::MAX).await.unwrap();
        let page: MessagePage = serde_json::from_slice(&listed_body).unwrap();
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].content, "Hello Rustcord");
    }

    #[test]
    fn repository_rejects_blank_and_oversized_messages() {
        let store = InMemoryMessageRepository::new();
        let base = Message {
            id: "msg-1".into(),
            channel_id: "general".into(),
            author_id: "user-1".into(),
            content: " ".into(),
            created_at: "2026-01-01T00:00:00Z".into(),
            edited_at: None,
        };
        assert_eq!(store.append(base.clone()), Err(StoreError::EmptyContent));

        let oversized = Message {
            content: "x".repeat(4_001),
            ..base
        };
        assert_eq!(
            store.append(oversized),
            Err(StoreError::ContentTooLong { max_chars: 4_000 })
        );
    }
}
