//! Rustcord's HTTP API service and message repository implementations.
//!
//! SQLite provides durable local storage. The in-memory repository remains
//! available for isolated tests and development.

use axum::{
    extract::{Path, Query, State},
    http::{header::AUTHORIZATION, HeaderMap, StatusCode},
    response::{IntoResponse, Response},
    routing::get,
    Json, Router,
};
use chrono::{SecondsFormat, Utc};
use rusqlite::{params, Connection};
use rustcord_core::Message;
use serde::{Deserialize, Serialize};
use std::{
    collections::HashMap,
    fmt,
    path::Path as FilePath,
    sync::{Arc, Mutex, RwLock},
    time::Duration,
};
use uuid::Uuid;

const MAX_PAGE_SIZE: usize = 100;
const DEFAULT_PAGE_SIZE: usize = 50;
const MAX_MESSAGE_CHARS: usize = 4_000;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum StoreError {
    EmptyField(&'static str),
    EmptyContent,
    ContentTooLong { max_chars: usize },
    InvalidPageSize { max: usize },
    InvalidOffset,
    DuplicateMessageId,
    LockPoisoned,
    Database(String),
}

impl fmt::Display for StoreError {
    fn fmt(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::EmptyField(field) => write!(formatter, "{field} must not be empty"),
            Self::EmptyContent => write!(formatter, "message content is empty"),
            Self::ContentTooLong { max_chars } => {
                write!(formatter, "message exceeds {max_chars} characters")
            }
            Self::InvalidPageSize { max } => write!(formatter, "page size must be 1..={max}"),
            Self::InvalidOffset => write!(formatter, "pagination offset is too large"),
            Self::DuplicateMessageId => write!(formatter, "message identifier already exists"),
            Self::LockPoisoned => write!(formatter, "message storage lock is poisoned"),
            Self::Database(message) => write!(formatter, "database error: {message}"),
        }
    }
}

impl std::error::Error for StoreError {}

pub type StoreResult<T> = Result<T, StoreError>;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MessagePage {
    pub items: Vec<Message>,
    /// Offset to pass to the next request, or None when the page is complete.
    pub next_offset: Option<usize>,
}

/// Persistence boundary. Storage implementations can be swapped without
/// changing HTTP handlers.
pub trait MessageRepository: Send + Sync {
    fn append(&self, message: Message) -> StoreResult<()>;
    fn list_channel(
        &self,
        channel_id: &str,
        offset: usize,
        limit: usize,
    ) -> StoreResult<MessagePage>;
}

fn validate_message(message: &Message) -> StoreResult<()> {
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
    if message.content.chars().count() > MAX_MESSAGE_CHARS {
        return Err(StoreError::ContentTooLong {
            max_chars: MAX_MESSAGE_CHARS,
        });
    }
    Ok(())
}

fn validate_page(offset: usize, limit: usize) -> StoreResult<()> {
    if limit == 0 || limit > MAX_PAGE_SIZE {
        return Err(StoreError::InvalidPageSize {
            max: MAX_PAGE_SIZE,
        });
    }
    if i64::try_from(offset).is_err() {
        return Err(StoreError::InvalidOffset);
    }
    Ok(())
}

fn map_database_error(error: rusqlite::Error) -> StoreError {
    match error {
        rusqlite::Error::SqliteFailure(code, _)
            if code.code == rusqlite::ErrorCode::ConstraintViolation =>
        {
            StoreError::DuplicateMessageId
        }
        other => StoreError::Database(other.to_string()),
    }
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
        validate_message(&message)?;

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
        validate_page(offset, limit)?;
        let channels = self.messages.read().map_err(|_| StoreError::LockPoisoned)?;
        let all = channels.get(channel_id).map(Vec::as_slice).unwrap_or(&[]);
        let start = offset.min(all.len());
        let end = start.saturating_add(limit).min(all.len());
        let items = all[start..end].to_vec();
        let next_offset = (end < all.len()).then_some(end);

        Ok(MessagePage { items, next_offset })
    }
}

/// Durable SQLite-backed message storage.
///
/// The SQLite connection is protected by a mutex because rusqlite connections
/// are synchronous. For high-throughput deployments, move database calls to a
/// dedicated blocking worker pool or an asynchronous database driver.
pub struct SqliteMessageRepository {
    connection: Mutex<Connection>,
}

impl SqliteMessageRepository {
    pub fn open(path: impl AsRef<FilePath>) -> StoreResult<Self> {
        let connection = Connection::open(path).map_err(map_database_error)?;
        connection
            .busy_timeout(Duration::from_secs(5))
            .map_err(map_database_error)?;
        connection
            .execute_batch(
                "PRAGMA journal_mode = WAL;
                 PRAGMA foreign_keys = ON;
                 CREATE TABLE IF NOT EXISTS messages (
                     id TEXT PRIMARY KEY NOT NULL,
                     channel_id TEXT NOT NULL,
                     author_id TEXT NOT NULL,
                     content TEXT NOT NULL,
                     created_at TEXT NOT NULL,
                     edited_at TEXT
                 );
                 CREATE INDEX IF NOT EXISTS idx_messages_channel_created
                     ON messages(channel_id, created_at, id);",
            )
            .map_err(map_database_error)?;

        Ok(Self {
            connection: Mutex::new(connection),
        })
    }
}

impl MessageRepository for SqliteMessageRepository {
    fn append(&self, message: Message) -> StoreResult<()> {
        validate_message(&message)?;
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        connection
            .execute(
                "INSERT INTO messages (id, channel_id, author_id, content, created_at, edited_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
                params![
                    message.id,
                    message.channel_id,
                    message.author_id,
                    message.content,
                    message.created_at,
                    message.edited_at
                ],
            )
            .map_err(map_database_error)?;
        Ok(())
    }

    fn list_channel(
        &self,
        channel_id: &str,
        offset: usize,
        limit: usize,
    ) -> StoreResult<MessagePage> {
        validate_page(offset, limit)?;
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        let mut statement = connection
            .prepare(
                "SELECT id, channel_id, author_id, content, created_at, edited_at
                 FROM messages
                 WHERE channel_id = ?1
                 ORDER BY created_at ASC, id ASC
                 LIMIT ?2 OFFSET ?3",
            )
            .map_err(map_database_error)?;
        let mut rows = statement
            .query(params![
                channel_id,
                i64::try_from(limit + 1).map_err(|_| StoreError::InvalidPageSize {
                    max: MAX_PAGE_SIZE
                })?,
                i64::try_from(offset).map_err(|_| StoreError::InvalidOffset)?
            ])
            .map_err(map_database_error)?;

        let mut items = Vec::with_capacity(limit + 1);
        while let Some(row) = rows.next().map_err(map_database_error)? {
            items.push(Message {
                id: row.get(0).map_err(map_database_error)?,
                channel_id: row.get(1).map_err(map_database_error)?,
                author_id: row.get(2).map_err(map_database_error)?,
                content: row.get(3).map_err(map_database_error)?,
                created_at: row.get(4).map_err(map_database_error)?,
                edited_at: row.get(5).map_err(map_database_error)?,
            });
        }

        let has_more = items.len() > limit;
        if has_more {
            items.pop();
        }
        let next_offset = has_more.then_some(offset.saturating_add(limit));
        Ok(MessagePage { items, next_offset })
    }
}

#[derive(Clone)]
struct ApiState {
    repository: Arc<dyn MessageRepository>,
    api_token: Arc<str>,
}

impl ApiState {
    fn new(api_token: String, repository: Arc<dyn MessageRepository>) -> Self {
        Self {
            repository,
            api_token: Arc::from(api_token),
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
        StoreError::InvalidOffset => error(StatusCode::BAD_REQUEST, "Pagination offset is too large"),
        StoreError::DuplicateMessageId => error(
            StatusCode::CONFLICT,
            "Message identifier already exists",
        ),
        StoreError::LockPoisoned | StoreError::Database(_) => error(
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
        id: Uuid::new_v4().to_string(),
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

/// Build an API router using the in-memory repository.
pub fn router(api_token: impl Into<String>) -> Router {
    router_with_repository(
        api_token,
        Arc::new(InMemoryMessageRepository::new()),
    )
}

/// Build the API router with a caller-supplied repository.
/// The public health route does not require authentication.
pub fn router_with_repository(
    api_token: impl Into<String>,
    repository: Arc<dyn MessageRepository>,
) -> Router {
    let state = ApiState::new(api_token.into(), repository);
    Router::new()
        .route("/health", get(health))
        .route(
            "/v1/channels/{channel_id}/messages",
            get(list_messages).post(create_message),
        )
        .with_state(state)
}

/// Run the HTTP server with the in-memory repository.
pub async fn serve(
    listener: tokio::net::TcpListener,
    api_token: impl Into<String>,
) -> std::io::Result<()> {
    axum::serve(listener, router(api_token)).await
}

/// Run the HTTP server with a supplied durable or in-memory repository.
pub async fn serve_with_repository(
    listener: tokio::net::TcpListener,
    api_token: impl Into<String>,
    repository: Arc<dyn MessageRepository>,
) -> std::io::Result<()> {
    axum::serve(listener, router_with_repository(api_token, repository)).await
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::{body::{to_bytes, Body}, http::Request};
    use std::{
        fs,
        path::PathBuf,
        time::{SystemTime, UNIX_EPOCH},
    };
    use tower::ServiceExt;

    fn sample_message(id: &str, content: &str) -> Message {
        Message {
            id: id.into(),
            channel_id: "general".into(),
            author_id: "user-1".into(),
            content: content.into(),
            created_at: "2026-01-01T00:00:00Z".into(),
            edited_at: None,
        }
    }

    fn temporary_database_path() -> PathBuf {
        let nonce = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        std::env::temp_dir().join(format!(
            "rustcord-test-{}-{nonce}.sqlite",
            std::process::id()
        ))
    }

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
        assert_eq!(
            store.append(sample_message("msg-1", " ")),
            Err(StoreError::EmptyContent)
        );
        assert_eq!(
            store.append(sample_message("msg-2", &"x".repeat(MAX_MESSAGE_CHARS + 1))),
            Err(StoreError::ContentTooLong {
                max_chars: MAX_MESSAGE_CHARS
            })
        );
    }

    #[test]
    fn sqlite_repository_keeps_messages_after_reopen() {
        let path = temporary_database_path();
        {
            let store = SqliteMessageRepository::open(&path).unwrap();
            store.append(sample_message("persistent-1", "Saved message")).unwrap();
        }

        {
            let store = SqliteMessageRepository::open(&path).unwrap();
            let page = store.list_channel("general", 0, 10).unwrap();
            assert_eq!(page.items.len(), 1);
            assert_eq!(page.items[0].id, "persistent-1");
            assert_eq!(page.items[0].content, "Saved message");
            assert_eq!(page.next_offset, None);
        }

        let _ = fs::remove_file(&path);
        let _ = fs::remove_file(path.with_extension("sqlite-shm"));
        let _ = fs::remove_file(path.with_extension("sqlite-wal"));
    }

    #[test]
    fn sqlite_repository_rejects_duplicate_message_ids() {
        let path = temporary_database_path();
        let store = SqliteMessageRepository::open(&path).unwrap();
        store.append(sample_message("duplicate-1", "first")).unwrap();
        assert_eq!(
            store.append(sample_message("duplicate-1", "second")),
            Err(StoreError::DuplicateMessageId)
        );
        drop(store);
        let _ = fs::remove_file(&path);
        let _ = fs::remove_file(path.with_extension("sqlite-shm"));
        let _ = fs::remove_file(path.with_extension("sqlite-wal"));
    }
}
