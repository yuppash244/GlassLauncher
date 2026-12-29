//! Rustcord API with password authentication, revocable sessions,
//! channel membership, and SQLite-backed message history.
//!
//! This is an early self-hosted service foundation. It still needs rate
//! limiting, email/account recovery, deployment hardening, and load testing.

use argon2::{
    password_hash::{rand_core::OsRng as PasswordOsRng, PasswordHash, PasswordHasher, PasswordVerifier, SaltString},
    Argon2,
};
use axum::{
    extract::{ws::{Message as WsMessage, WebSocket, WebSocketUpgrade}, Path, Query, State},
    http::{header::{AUTHORIZATION, CONTENT_TYPE}, HeaderMap, StatusCode},
    response::{IntoResponse, Response},
    routing::{get, post},
    Json, Router,
};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine as _};
use chrono::{SecondsFormat, Utc};
use rand::{rngs::OsRng, RngCore};
use rusqlite::{params, Connection, OptionalExtension};
use rustcord_core::Message;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    collections::HashMap,
    fmt,
    path::Path as FilePath,
    sync::{Arc, Mutex, RwLock},
    time::Duration,
};
use uuid::Uuid;
use tokio::sync::broadcast;
use futures_util::{SinkExt, StreamExt};
use tower_http::cors::{Any, CorsLayer};

const MAX_PAGE_SIZE: usize = 100;
const DEFAULT_PAGE_SIZE: usize = 50;
const MAX_MESSAGE_CHARS: usize = 4_000;
const SESSION_LIFETIME_SECONDS: i64 = 60 * 60 * 24 * 30;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum StoreError {
    EmptyField(&'static str),
    EmptyContent,
    ContentTooLong { max_chars: usize },
    InvalidPageSize { max: usize },
    InvalidOffset,
    DuplicateMessageId,
    UsernameTaken,
    UserNotFound,
    ChannelNotFound,
    NotChannelOwner,
    NotChannelMember,
    LockPoisoned,
    Database(String),
}

impl fmt::Display for StoreError {
    fn fmt(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::EmptyField(field) => write!(formatter, "{field} must not be empty"),
            Self::EmptyContent => write!(formatter, "message content is empty"),
            Self::ContentTooLong { max_chars } => write!(formatter, "message exceeds {max_chars} characters"),
            Self::InvalidPageSize { max } => write!(formatter, "page size must be 1..={max}"),
            Self::InvalidOffset => write!(formatter, "pagination offset is too large"),
            Self::DuplicateMessageId => write!(formatter, "message identifier already exists"),
            Self::UsernameTaken => write!(formatter, "username is already taken"),
            Self::UserNotFound => write!(formatter, "user was not found"),
            Self::ChannelNotFound => write!(formatter, "channel was not found"),
            Self::NotChannelOwner => write!(formatter, "only the channel owner can add members"),
            Self::NotChannelMember => write!(formatter, "user is not a member of this channel"),
            Self::LockPoisoned => write!(formatter, "storage lock is poisoned"),
            Self::Database(message) => write!(formatter, "database error: {message}"),
        }
    }
}

impl std::error::Error for StoreError {}

pub type StoreResult<T> = Result<T, StoreError>;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct User {
    pub id: String,
    pub username: String,
    pub created_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Channel {
    pub id: String,
    pub name: String,
    pub owner_id: String,
    pub created_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MessagePage {
    pub items: Vec<Message>,
    /// Offset to pass to the next request, or None when the page is complete.
    pub next_offset: Option<usize>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AuthResponse {
    pub user: User,
    pub access_token: String,
    pub token_type: String,
    /// Unix timestamp in seconds.
    pub expires_at: i64,
}

/// Message persistence boundary.
pub trait MessageRepository: Send + Sync {
    fn append(&self, message: Message) -> StoreResult<()>;
    fn list_channel(&self, channel_id: &str, offset: usize, limit: usize) -> StoreResult<MessagePage>;
}

/// Account, session, and channel operations used by the HTTP API.
pub trait PlatformRepository: MessageRepository {
    fn register_user(&self, username: &str, password_hash: &str) -> StoreResult<User>;
    fn password_hash(&self, username: &str) -> StoreResult<Option<(User, String)>>;
    fn create_session(&self, token_hash: &str, user_id: &str, expires_at: i64) -> StoreResult<()>;
    fn user_for_session(&self, token_hash: &str, now: i64) -> StoreResult<Option<User>>;
    fn revoke_session(&self, token_hash: &str) -> StoreResult<()>;
    fn list_channels(&self, user_id: &str) -> StoreResult<Vec<Channel>>;
    fn list_channel_members(&self, channel_id: &str) -> StoreResult<Vec<User>>;
    fn create_channel(&self, name: &str, owner_id: &str) -> StoreResult<Channel>;
    fn add_channel_member(&self, owner_id: &str, channel_id: &str, username: &str) -> StoreResult<User>;
    fn ensure_channel_member(&self, user_id: &str, channel_id: &str) -> StoreResult<()>;
}

fn validate_message(message: &Message) -> StoreResult<()> {
    if message.id.trim().is_empty() { return Err(StoreError::EmptyField("id")); }
    if message.channel_id.trim().is_empty() { return Err(StoreError::EmptyField("channel_id")); }
    if message.author_id.trim().is_empty() { return Err(StoreError::EmptyField("author_id")); }
    if message.created_at.trim().is_empty() { return Err(StoreError::EmptyField("created_at")); }
    if message.content.trim().is_empty() { return Err(StoreError::EmptyContent); }
    if message.content.chars().count() > MAX_MESSAGE_CHARS {
        return Err(StoreError::ContentTooLong { max_chars: MAX_MESSAGE_CHARS });
    }
    Ok(())
}

fn validate_page(offset: usize, limit: usize) -> StoreResult<()> {
    if limit == 0 || limit > MAX_PAGE_SIZE {
        return Err(StoreError::InvalidPageSize { max: MAX_PAGE_SIZE });
    }
    if i64::try_from(offset).is_err() { return Err(StoreError::InvalidOffset); }
    Ok(())
}

fn map_database_error(error: rusqlite::Error) -> StoreError {
    match error {
        rusqlite::Error::SqliteFailure(code, _)
            if code.code == rusqlite::ErrorCode::ConstraintViolation => StoreError::DuplicateMessageId,
        other => StoreError::Database(other.to_string()),
    }
}

#[derive(Default)]
pub struct InMemoryMessageRepository {
    messages: RwLock<HashMap<String, Vec<Message>>>,
}

impl InMemoryMessageRepository {
    pub fn new() -> Self { Self::default() }
}

impl MessageRepository for InMemoryMessageRepository {
    fn append(&self, message: Message) -> StoreResult<()> {
        validate_message(&message)?;
        let mut channels = self.messages.write().map_err(|_| StoreError::LockPoisoned)?;
        if channels.values().any(|items| items.iter().any(|item| item.id == message.id)) {
            return Err(StoreError::DuplicateMessageId);
        }
        let channel = channels.entry(message.channel_id.clone()).or_default();
        channel.push(message);
        channel.sort_by(|a, b| a.created_at.cmp(&b.created_at).then_with(|| a.id.cmp(&b.id)));
        Ok(())
    }

    fn list_channel(&self, channel_id: &str, offset: usize, limit: usize) -> StoreResult<MessagePage> {
        validate_page(offset, limit)?;
        let channels = self.messages.read().map_err(|_| StoreError::LockPoisoned)?;
        let all = channels.get(channel_id).map(Vec::as_slice).unwrap_or(&[]);
        let start = offset.min(all.len());
        let end = start.saturating_add(limit).min(all.len());
        Ok(MessagePage {
            items: all[start..end].to_vec(),
            next_offset: (end < all.len()).then_some(end),
        })
    }
}

/// SQLite stores users, hashed sessions, channels, membership, and messages.
/// The raw bearer token is never persisted.
pub struct SqliteMessageRepository {
    connection: Mutex<Connection>,
}

impl SqliteMessageRepository {
    pub fn open(path: impl AsRef<FilePath>) -> StoreResult<Self> {
        let connection = Connection::open(path).map_err(map_database_error)?;
        connection.busy_timeout(Duration::from_secs(5)).map_err(map_database_error)?;
        connection.execute_batch(
            "PRAGMA journal_mode = WAL;
             PRAGMA foreign_keys = ON;
             CREATE TABLE IF NOT EXISTS users (
                 id TEXT PRIMARY KEY NOT NULL,
                 username TEXT NOT NULL UNIQUE COLLATE NOCASE,
                 password_hash TEXT NOT NULL,
                 created_at TEXT NOT NULL
             );
             CREATE TABLE IF NOT EXISTS sessions (
                 token_hash TEXT PRIMARY KEY NOT NULL,
                 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                 expires_at INTEGER NOT NULL
             );
             CREATE INDEX IF NOT EXISTS idx_sessions_expiry ON sessions(expires_at);
             CREATE TABLE IF NOT EXISTS channels (
                 id TEXT PRIMARY KEY NOT NULL,
                 name TEXT NOT NULL,
                 owner_id TEXT NOT NULL REFERENCES users(id),
                 created_at TEXT NOT NULL
             );
             CREATE TABLE IF NOT EXISTS channel_members (
                 channel_id TEXT NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
                 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                 role TEXT NOT NULL CHECK(role IN ('owner', 'member')),
                 PRIMARY KEY(channel_id, user_id)
             );
             CREATE TABLE IF NOT EXISTS messages (
                 id TEXT PRIMARY KEY NOT NULL,
                 channel_id TEXT NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
                 author_id TEXT NOT NULL REFERENCES users(id),
                 content TEXT NOT NULL,
                 created_at TEXT NOT NULL,
                 edited_at TEXT
             );
             CREATE INDEX IF NOT EXISTS idx_messages_channel_created
                 ON messages(channel_id, created_at, id);"
        ).map_err(map_database_error)?;

        Ok(Self { connection: Mutex::new(connection) })
    }
}

impl MessageRepository for SqliteMessageRepository {
    fn append(&self, message: Message) -> StoreResult<()> {
        validate_message(&message)?;
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        connection.execute(
            "INSERT INTO messages (id, channel_id, author_id, content, created_at, edited_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
            params![message.id, message.channel_id, message.author_id, message.content, message.created_at, message.edited_at],
        ).map_err(map_database_error)?;
        Ok(())
    }

    fn list_channel(&self, channel_id: &str, offset: usize, limit: usize) -> StoreResult<MessagePage> {
        validate_page(offset, limit)?;
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        let mut statement = connection.prepare(
            "SELECT id, channel_id, author_id, content, created_at, edited_at
             FROM messages WHERE channel_id = ?1
             ORDER BY created_at ASC, id ASC LIMIT ?2 OFFSET ?3"
        ).map_err(map_database_error)?;
        let mut rows = statement.query(params![
            channel_id,
            i64::try_from(limit + 1).map_err(|_| StoreError::InvalidPageSize { max: MAX_PAGE_SIZE })?,
            i64::try_from(offset).map_err(|_| StoreError::InvalidOffset)?
        ]).map_err(map_database_error)?;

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
        if has_more { items.pop(); }
        Ok(MessagePage {
            items,
            next_offset: has_more.then_some(offset.saturating_add(limit)),
        })
    }
}

impl PlatformRepository for SqliteMessageRepository {
    fn register_user(&self, username: &str, password_hash: &str) -> StoreResult<User> {
        let id = Uuid::new_v4().to_string();
        let created_at = Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true);
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        let result = connection.execute(
            "INSERT INTO users (id, username, password_hash, created_at) VALUES (?1, ?2, ?3, ?4)",
            params![id, username, password_hash, created_at],
        );
        if let Err(error) = result {
            if matches!(&error, rusqlite::Error::SqliteFailure(code, _) if code.code == rusqlite::ErrorCode::ConstraintViolation) {
                return Err(StoreError::UsernameTaken);
            }
            return Err(map_database_error(error));
        }
        Ok(User { id, username: username.to_string(), created_at })
    }

    fn password_hash(&self, username: &str) -> StoreResult<Option<(User, String)>> {
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        connection.query_row(
            "SELECT id, username, password_hash, created_at FROM users WHERE username = ?1 COLLATE NOCASE",
            params![username],
            |row| {
                Ok((
                    User { id: row.get(0)?, username: row.get(1)?, created_at: row.get(3)? },
                    row.get(2)?,
                ))
            },
        ).optional().map_err(map_database_error)
    }

    fn create_session(&self, token_hash: &str, user_id: &str, expires_at: i64) -> StoreResult<()> {
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        connection.execute(
            "INSERT INTO sessions (token_hash, user_id, expires_at) VALUES (?1, ?2, ?3)",
            params![token_hash, user_id, expires_at],
        ).map_err(map_database_error)?;
        Ok(())
    }

    fn user_for_session(&self, token_hash: &str, now: i64) -> StoreResult<Option<User>> {
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        connection.query_row(
            "SELECT users.id, users.username, users.created_at
             FROM sessions JOIN users ON users.id = sessions.user_id
             WHERE sessions.token_hash = ?1 AND sessions.expires_at > ?2",
            params![token_hash, now],
            |row| Ok(User { id: row.get(0)?, username: row.get(1)?, created_at: row.get(2)? }),
        ).optional().map_err(map_database_error)
    }

    fn revoke_session(&self, token_hash: &str) -> StoreResult<()> {
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        connection.execute("DELETE FROM sessions WHERE token_hash = ?1", params![token_hash])
            .map_err(map_database_error)?;
        Ok(())
    }

    fn list_channels(&self, user_id: &str) -> StoreResult<Vec<Channel>> {
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        let mut statement = connection.prepare(
            "SELECT channels.id, channels.name, channels.owner_id, channels.created_at
             FROM channels JOIN channel_members ON channel_members.channel_id = channels.id
             WHERE channel_members.user_id = ?1
             ORDER BY channels.created_at ASC, channels.id ASC"
        ).map_err(map_database_error)?;
        let rows = statement.query_map(params![user_id], |row| Ok(Channel {
            id: row.get(0)?, name: row.get(1)?, owner_id: row.get(2)?, created_at: row.get(3)?,
        })).map_err(map_database_error)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(map_database_error)
    }

    fn list_channel_members(&self, channel_id: &str) -> StoreResult<Vec<User>> {
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        let mut statement = connection.prepare(
            "SELECT users.id, users.username, users.created_at
             FROM channel_members
             JOIN users ON users.id = channel_members.user_id
             WHERE channel_members.channel_id = ?1
             ORDER BY CASE channel_members.role WHEN 'owner' THEN 0 ELSE 1 END,
                      users.username COLLATE NOCASE"
        ).map_err(map_database_error)?;
        let rows = statement.query_map(params![channel_id], |row| Ok(User {
            id: row.get(0)?,
            username: row.get(1)?,
            created_at: row.get(2)?,
        })).map_err(map_database_error)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(map_database_error)
    }

    fn create_channel(&self, name: &str, owner_id: &str) -> StoreResult<Channel> {
        let id = Uuid::new_v4().to_string();
        let created_at = Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true);
        let mut connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        let tx = connection.transaction().map_err(map_database_error)?;
        tx.execute(
            "INSERT INTO channels (id, name, owner_id, created_at) VALUES (?1, ?2, ?3, ?4)",
            params![id, name, owner_id, created_at],
        ).map_err(map_database_error)?;
        tx.execute(
            "INSERT INTO channel_members (channel_id, user_id, role) VALUES (?1, ?2, 'owner')",
            params![id, owner_id],
        ).map_err(map_database_error)?;
        tx.commit().map_err(map_database_error)?;
        Ok(Channel { id, name: name.to_string(), owner_id: owner_id.to_string(), created_at })
    }

    fn add_channel_member(&self, owner_id: &str, channel_id: &str, username: &str) -> StoreResult<User> {
        let mut connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        let tx = connection.transaction().map_err(map_database_error)?;
        let channel_owner: Option<String> = tx.query_row(
            "SELECT owner_id FROM channels WHERE id = ?1",
            params![channel_id],
            |row| row.get(0),
        ).optional().map_err(map_database_error)?;
        let Some(channel_owner) = channel_owner else {
            return Err(StoreError::ChannelNotFound);
        };
        if channel_owner != owner_id {
            return Err(StoreError::NotChannelOwner);
        }

        let target = tx.query_row(
            "SELECT id, username, created_at FROM users WHERE username = ?1 COLLATE NOCASE",
            params![username],
            |row| Ok(User { id: row.get(0)?, username: row.get(1)?, created_at: row.get(2)? }),
        ).optional().map_err(map_database_error)?.ok_or(StoreError::UserNotFound)?;

        tx.execute(
            "INSERT OR IGNORE INTO channel_members (channel_id, user_id, role) VALUES (?1, ?2, 'member')",
            params![channel_id, target.id],
        ).map_err(map_database_error)?;
        tx.commit().map_err(map_database_error)?;
        Ok(target)
    }

    fn ensure_channel_member(&self, user_id: &str, channel_id: &str) -> StoreResult<()> {
        let connection = self.connection.lock().map_err(|_| StoreError::LockPoisoned)?;
        let exists: Option<i64> = connection.query_row(
            "SELECT 1 FROM channels WHERE id = ?1",
            params![channel_id],
            |row| row.get(0),
        ).optional().map_err(map_database_error)?;
        if exists.is_none() { return Err(StoreError::ChannelNotFound); }

        let member: Option<i64> = connection.query_row(
            "SELECT 1 FROM channel_members WHERE channel_id = ?1 AND user_id = ?2",
            params![channel_id, user_id],
            |row| row.get(0),
        ).optional().map_err(map_database_error)?;
        if member.is_none() { return Err(StoreError::NotChannelMember); }
        Ok(())
    }
}

#[derive(Clone)]
struct ApiState {
    repository: Arc<dyn PlatformRepository>,
    events: broadcast::Sender<Message>,
}

#[derive(Debug, Deserialize)]
struct SocketAuth {
    access_token: String,
}

#[derive(Debug, Deserialize)]
struct RegisterRequest {
    username: String,
    password: String,
}

#[derive(Debug, Deserialize)]
struct LoginRequest {
    username: String,
    password: String,
}

#[derive(Debug, Deserialize)]
struct CreateChannelRequest {
    name: String,
}

#[derive(Debug, Deserialize)]
struct AddMemberRequest {
    username: String,
}

#[derive(Debug, Deserialize)]
struct CreateMessageRequest {
    content: String,
}

#[derive(Debug, Deserialize)]
struct Pagination {
    limit: Option<usize>,
    offset: Option<usize>,
}

#[derive(Debug, Serialize)]
struct ErrorBody {
    error: String,
}

#[derive(Debug, Serialize)]
struct MemberResponse {
    user: User,
}

fn error(status: StatusCode, message: impl Into<String>) -> Response {
    (status, Json(ErrorBody { error: message.into() })).into_response()
}

fn store_error_response(store_error: StoreError) -> Response {
    match store_error {
        StoreError::EmptyField(field) => error(StatusCode::BAD_REQUEST, format!("'{field}' must not be empty")),
        StoreError::EmptyContent => error(StatusCode::BAD_REQUEST, "Message content is empty"),
        StoreError::ContentTooLong { max_chars } => error(StatusCode::PAYLOAD_TOO_LARGE, format!("Message exceeds the {max_chars}-character limit")),
        StoreError::InvalidPageSize { max } => error(StatusCode::BAD_REQUEST, format!("Page size must be between 1 and {max}")),
        StoreError::InvalidOffset => error(StatusCode::BAD_REQUEST, "Pagination offset is too large"),
        StoreError::DuplicateMessageId => error(StatusCode::CONFLICT, "Message identifier already exists"),
        StoreError::UsernameTaken => error(StatusCode::CONFLICT, "Username is already taken"),
        StoreError::UserNotFound => error(StatusCode::NOT_FOUND, "User was not found"),
        StoreError::ChannelNotFound => error(StatusCode::NOT_FOUND, "Channel was not found"),
        StoreError::NotChannelOwner => error(StatusCode::FORBIDDEN, "Only the channel owner can add members"),
        StoreError::NotChannelMember => error(StatusCode::FORBIDDEN, "You are not a member of this channel"),
        StoreError::LockPoisoned | StoreError::Database(_) => error(StatusCode::INTERNAL_SERVER_ERROR, "Storage is temporarily unavailable"),
    }
}

fn validate_username(username: &str) -> bool {
    let bytes = username.as_bytes();
    (3..=24).contains(&bytes.len())
        && bytes.iter().all(|byte| byte.is_ascii_alphanumeric() || *byte == b'_')
}

fn validate_password(password: &str) -> bool {
    let length = password.chars().count();
    (10..=128).contains(&length)
}

fn hash_password(password: &str) -> Result<String, Response> {
    let salt = SaltString::generate(&mut PasswordOsRng);
    Argon2::default()
        .hash_password(password.as_bytes(), &salt)
        .map(|hash| hash.to_string())
        .map_err(|_| error(StatusCode::INTERNAL_SERVER_ERROR, "Could not secure the password"))
}

fn verify_password(password: &str, encoded_hash: &str) -> bool {
    let Ok(parsed_hash) = PasswordHash::new(encoded_hash) else { return false; };
    Argon2::default().verify_password(password.as_bytes(), &parsed_hash).is_ok()
}

fn make_access_token() -> String {
    let mut bytes = [0_u8; 32];
    OsRng.fill_bytes(&mut bytes);
    URL_SAFE_NO_PAD.encode(bytes)
}

fn hash_access_token(token: &str) -> String {
    format!("{:x}", Sha256::digest(token.as_bytes()))
}

fn issue_session(repository: &dyn PlatformRepository, user: User) -> Result<AuthResponse, Response> {
    let access_token = make_access_token();
    let expires_at = Utc::now().timestamp() + SESSION_LIFETIME_SECONDS;
    let token_hash = hash_access_token(&access_token);
    repository.create_session(&token_hash, &user.id, expires_at)
        .map_err(store_error_response)?;
    Ok(AuthResponse {
        user,
        access_token,
        token_type: "Bearer".to_string(),
        expires_at,
    })
}

fn authenticate(headers: &HeaderMap, repository: &dyn PlatformRepository) -> Result<(User, String), Response> {
    let Some(header) = headers.get(AUTHORIZATION).and_then(|value| value.to_str().ok()) else {
        return Err(error(StatusCode::UNAUTHORIZED, "A valid bearer token is required"));
    };
    let Some(token) = header.strip_prefix("Bearer ").filter(|value| !value.is_empty()) else {
        return Err(error(StatusCode::UNAUTHORIZED, "A valid bearer token is required"));
    };
    let token_hash = hash_access_token(token);
    let user = repository.user_for_session(&token_hash, Utc::now().timestamp())
        .map_err(store_error_response)?
        .ok_or_else(|| error(StatusCode::UNAUTHORIZED, "Session is invalid or expired"))?;
    Ok((user, token_hash))
}

fn authenticate_channel_socket(token: &str, channel_id: &str, repository: &dyn PlatformRepository) -> Result<User, Response> {
    if token.is_empty() || token.len() > 256 {
        return Err(error(StatusCode::UNAUTHORIZED, "A valid access token is required"));
    }
    let token_hash = hash_access_token(token);
    let user = repository.user_for_session(&token_hash, Utc::now().timestamp())
        .map_err(store_error_response)?
        .ok_or_else(|| error(StatusCode::UNAUTHORIZED, "Session is invalid or expired"))?;
    repository.ensure_channel_member(&user.id, channel_id).map_err(store_error_response)?;
    Ok(user)
}

async fn health() -> Json<serde_json::Value> {
    Json(serde_json::json!({ "status": "ok", "service": "rustcord-server" }))
}

async fn register(State(state): State<ApiState>, Json(request): Json<RegisterRequest>) -> Response {
    if !validate_username(&request.username) {
        return error(StatusCode::BAD_REQUEST, "Username must be 3-24 characters using letters, numbers, or underscores");
    }
    if !validate_password(&request.password) {
        return error(StatusCode::BAD_REQUEST, "Password must be between 10 and 128 characters");
    }
    let password_hash = match hash_password(&request.password) {
        Ok(hash) => hash,
        Err(response) => return response,
    };
    match state.repository.register_user(&request.username, &password_hash) {
        Ok(user) => match issue_session(state.repository.as_ref(), user) {
            Ok(auth) => (StatusCode::CREATED, Json(auth)).into_response(),
            Err(response) => response,
        },
        Err(store_error) => store_error_response(store_error),
    }
}

async fn login(State(state): State<ApiState>, Json(request): Json<LoginRequest>) -> Response {
    if request.username.len() > 64 || request.password.len() > 256 {
        return error(StatusCode::UNAUTHORIZED, "Username or password is incorrect");
    }
    let credentials = match state.repository.password_hash(&request.username) {
        Ok(credentials) => credentials,
        Err(store_error) => return store_error_response(store_error),
    };
    let Some((user, encoded_hash)) = credentials else {
        return error(StatusCode::UNAUTHORIZED, "Username or password is incorrect");
    };
    if !verify_password(&request.password, &encoded_hash) {
        return error(StatusCode::UNAUTHORIZED, "Username or password is incorrect");
    }

    match issue_session(state.repository.as_ref(), user) {
        Ok(auth) => Json(auth).into_response(),
        Err(response) => response,
    }
}

async fn me(State(state): State<ApiState>, headers: HeaderMap) -> Response {
    match authenticate(&headers, state.repository.as_ref()) {
        Ok((user, _)) => Json(user).into_response(),
        Err(response) => response,
    }
}

async fn logout(State(state): State<ApiState>, headers: HeaderMap) -> Response {
    match authenticate(&headers, state.repository.as_ref()) {
        Ok((_user, token_hash)) => match state.repository.revoke_session(&token_hash) {
            Ok(()) => StatusCode::NO_CONTENT.into_response(),
            Err(store_error) => store_error_response(store_error),
        },
        Err(response) => response,
    }
}

async fn list_channels(State(state): State<ApiState>, headers: HeaderMap) -> Response {
    let (user, _) = match authenticate(&headers, state.repository.as_ref()) {
        Ok(auth) => auth,
        Err(response) => return response,
    };
    match state.repository.list_channels(&user.id) {
        Ok(channels) => Json(channels).into_response(),
        Err(store_error) => store_error_response(store_error),
    }
}

async fn create_channel(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Json(request): Json<CreateChannelRequest>,
) -> Response {
    let (user, _) = match authenticate(&headers, state.repository.as_ref()) {
        Ok(auth) => auth,
        Err(response) => return response,
    };
    let name = request.name.trim();
    if name.is_empty() || name.chars().count() > 64 {
        return error(StatusCode::BAD_REQUEST, "Channel name must be between 1 and 64 characters");
    }
    match state.repository.create_channel(name, &user.id) {
        Ok(channel) => (StatusCode::CREATED, Json(channel)).into_response(),
        Err(store_error) => store_error_response(store_error),
    }
}

async fn add_channel_member(
    State(state): State<ApiState>,
    Path(channel_id): Path<String>,
    headers: HeaderMap,
    Json(request): Json<AddMemberRequest>,
) -> Response {
    let (user, _) = match authenticate(&headers, state.repository.as_ref()) {
        Ok(auth) => auth,
        Err(response) => return response,
    };
    match state.repository.add_channel_member(&user.id, &channel_id, &request.username) {
        Ok(member) => (StatusCode::OK, Json(MemberResponse { user: member })).into_response(),
        Err(store_error) => store_error_response(store_error),
    }
}

async fn list_channel_members(
    State(state): State<ApiState>,
    Path(channel_id): Path<String>,
    headers: HeaderMap,
) -> Response {
    let (user, _) = match authenticate(&headers, state.repository.as_ref()) {
        Ok(auth) => auth,
        Err(response) => return response,
    };
    if let Err(store_error) = state.repository.ensure_channel_member(&user.id, &channel_id) {
        return store_error_response(store_error);
    }
    match state.repository.list_channel_members(&channel_id) {
        Ok(members) => Json(members).into_response(),
        Err(store_error) => store_error_response(store_error),
    }
}

async fn channel_socket(State(state): State<ApiState>, Path(channel_id): Path<String>, upgrade: WebSocketUpgrade) -> Response {
    upgrade.max_message_size(4 * 1024)
        .on_upgrade(move |socket| handle_channel_socket(socket, state, channel_id))
        .into_response()
}

async fn handle_channel_socket(mut socket: WebSocket, state: ApiState, channel_id: String) {
    // Browser WebSockets cannot set Authorization headers; authenticate in the first
    // frame rather than exposing access tokens in URL query strings.
    let auth_frame = tokio::time::timeout(Duration::from_secs(5), socket.recv()).await;
    let auth = match auth_frame {
        Ok(Some(Ok(WsMessage::Text(text)))) => serde_json::from_str::<SocketAuth>(&text).ok(),
        _ => None,
    };
    let Some(auth) = auth else {
        let _ = socket.send(WsMessage::Close(None)).await;
        return;
    };
    let user = match authenticate_channel_socket(&auth.access_token, &channel_id, state.repository.as_ref()) {
        Ok(user) => user,
        Err(_) => {
            let _ = socket.send(WsMessage::Close(None)).await;
            return;
        }
    };

    // Subscribe before readiness so new messages cannot be missed after the client's
    // initial history fetch and live connection handshake.
    let mut events = state.events.subscribe();
    let ready = serde_json::json!({ "type": "ready", "user_id": user.id });
    if socket.send(WsMessage::Text(ready.to_string().into())).await.is_err() { return; }

    let (mut sender, mut receiver) = socket.split();
    loop {
        tokio::select! {
            incoming = receiver.next() => match incoming {
                Some(Ok(WsMessage::Ping(payload))) => {
                    if sender.send(WsMessage::Pong(payload)).await.is_err() { break; }
                }
                Some(Ok(WsMessage::Close(_))) | None | Some(Err(_)) => break,
                _ => {}
            },
            event = events.recv() => match event {
                Ok(message) if message.channel_id == channel_id => {
                    let payload = serde_json::json!({ "type": "message", "message": message });
                    if sender.send(WsMessage::Text(payload.to_string().into())).await.is_err() { break; }
                }
                Ok(_) => {}
                Err(broadcast::error::RecvError::Lagged(_)) => {
                    let payload = serde_json::json!({ "type": "resync_required" });
                    if sender.send(WsMessage::Text(payload.to_string().into())).await.is_err() { break; }
                }
                Err(broadcast::error::RecvError::Closed) => break,
            }
        }
    }
}

async fn list_messages(
    State(state): State<ApiState>,
    Path(channel_id): Path<String>,
    Query(pagination): Query<Pagination>,
    headers: HeaderMap,
) -> Response {
    let (user, _) = match authenticate(&headers, state.repository.as_ref()) {
        Ok(auth) => auth,
        Err(response) => return response,
    };
    if let Err(store_error) = state.repository.ensure_channel_member(&user.id, &channel_id) {
        return store_error_response(store_error);
    }

    match state.repository.list_channel(
        &channel_id,
        pagination.offset.unwrap_or(0),
        pagination.limit.unwrap_or(DEFAULT_PAGE_SIZE),
    ) {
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
    let (user, _) = match authenticate(&headers, state.repository.as_ref()) {
        Ok(auth) => auth,
        Err(response) => return response,
    };
    if let Err(store_error) = state.repository.ensure_channel_member(&user.id, &channel_id) {
        return store_error_response(store_error);
    }

    let message = Message {
        id: Uuid::new_v4().to_string(),
        channel_id,
        author_id: user.id,
        content: request.content,
        created_at: Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true),
        edited_at: None,
    };

    match state.repository.append(message.clone()) {
        Ok(()) => {
            let _ = state.events.send(message.clone());
            (StatusCode::CREATED, Json(message)).into_response()
        }
        Err(store_error) => store_error_response(store_error),
    }
}

/// Build a router using a fresh in-memory SQLite database (intended for tests).
pub fn router() -> Router {
    let repository = Arc::new(SqliteMessageRepository::open(":memory:")
        .expect("in-memory SQLite database should initialize"));
    router_with_repository(repository)
}

/// Build the API router with a supplied repository.
pub fn router_with_repository(repository: Arc<dyn PlatformRepository>) -> Router {
    let (events, _) = broadcast::channel(256);
    let state = ApiState { repository, events };
    Router::new()
        .route("/health", get(health))
        .route("/v1/auth/register", post(register))
        .route("/v1/auth/login", post(login))
        .route("/v1/auth/me", get(me))
        .route("/v1/auth/logout", post(logout))
        .route("/v1/channels", get(list_channels).post(create_channel))
        .route("/v1/channels/{channel_id}/members", get(list_channel_members).post(add_channel_member))
        .route(
            "/v1/channels/{channel_id}/messages",
            get(list_messages).post(create_message),
        )
        .route("/v1/channels/{channel_id}/ws", get(channel_socket))
        .layer(CorsLayer::new().allow_origin(Any).allow_methods([axum::http::Method::GET, axum::http::Method::POST]).allow_headers([AUTHORIZATION, CONTENT_TYPE]))
        .with_state(state)
}

/// Run the HTTP server with a supplied repository.
pub async fn serve_with_repository(
    listener: tokio::net::TcpListener,
    repository: Arc<dyn PlatformRepository>,
) -> std::io::Result<()> {
    axum::serve(listener, router_with_repository(repository)).await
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

    fn temporary_database_path() -> PathBuf {
        let nonce = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        std::env::temp_dir().join(format!("rustcord-auth-test-{}-{nonce}.sqlite", std::process::id()))
    }

    async fn register_user(app: &Router, username: &str, password: &str) -> AuthResponse {
        let request = Request::builder()
            .method("POST")
            .uri("/v1/auth/register")
            .header("content-type", "application/json")
            .body(Body::from(serde_json::json!({
                "username": username,
                "password": password
            }).to_string()))
            .unwrap();
        let response = app.clone().oneshot(request).await.unwrap();
        assert_eq!(response.status(), StatusCode::CREATED);
        let body = to_bytes(response.into_body(), usize::MAX).await.unwrap();
        serde_json::from_slice(&body).unwrap()
    }

    fn authorized_request(method: &str, uri: &str, token: &str, body: Option<serde_json::Value>) -> Request<Body> {
        let mut builder = Request::builder()
            .method(method)
            .uri(uri)
            .header(AUTHORIZATION, format!("Bearer {token}"));
        if body.is_some() {
            builder = builder.header("content-type", "application/json");
        }
        builder.body(body.map(|value| Body::from(value.to_string())).unwrap_or_else(Body::empty)).unwrap()
    }

    #[tokio::test]
    async fn health_is_public_and_private_routes_require_a_session() {
        let app = router();
        let health_response = app.clone().oneshot(
            Request::builder().uri("/health").body(Body::empty()).unwrap()
        ).await.unwrap();
        assert_eq!(health_response.status(), StatusCode::OK);

        let protected = app.oneshot(
            Request::builder().uri("/v1/auth/me").body(Body::empty()).unwrap()
        ).await.unwrap();
        assert_eq!(protected.status(), StatusCode::UNAUTHORIZED);
    }

    #[tokio::test]
    async fn registration_login_and_logout_manage_sessions() {
        let app = router();
        let auth = register_user(&app, "alice", "correct horse battery").await;
        assert_eq!(auth.user.username, "alice");

        let login = Request::builder()
            .method("POST")
            .uri("/v1/auth/login")
            .header("content-type", "application/json")
            .body(Body::from(serde_json::json!({
                "username": "ALICE",
                "password": "correct horse battery"
            }).to_string()))
            .unwrap();
        let login_response = app.clone().oneshot(login).await.unwrap();
        assert_eq!(login_response.status(), StatusCode::OK);
        let login_body = to_bytes(login_response.into_body(), usize::MAX).await.unwrap();
        let login_auth: AuthResponse = serde_json::from_slice(&login_body).unwrap();

        let me_response = app.clone().oneshot(
            authorized_request("GET", "/v1/auth/me", &login_auth.access_token, None)
        ).await.unwrap();
        assert_eq!(me_response.status(), StatusCode::OK);

        let logout_response = app.clone().oneshot(
            authorized_request("POST", "/v1/auth/logout", &login_auth.access_token, None)
        ).await.unwrap();
        assert_eq!(logout_response.status(), StatusCode::NO_CONTENT);

        let expired_response = app.oneshot(
            authorized_request("GET", "/v1/auth/me", &login_auth.access_token, None)
        ).await.unwrap();
        assert_eq!(expired_response.status(), StatusCode::UNAUTHORIZED);
    }

    #[tokio::test]
    async fn channel_membership_is_required_and_owner_can_add_members() {
        let app = router();
        let alice = register_user(&app, "alice", "alice password secure").await;
        let bob = register_user(&app, "bob", "bob password secure").await;

        let create_channel = authorized_request(
            "POST", "/v1/channels", &alice.access_token,
            Some(serde_json::json!({ "name": "general" })),
        );
        let channel_response = app.clone().oneshot(create_channel).await.unwrap();
        assert_eq!(channel_response.status(), StatusCode::CREATED);
        let channel_body = to_bytes(channel_response.into_body(), usize::MAX).await.unwrap();
        let channel: Channel = serde_json::from_slice(&channel_body).unwrap();

        let listed = app.clone().oneshot(
            authorized_request("GET", "/v1/channels", &alice.access_token, None)
        ).await.unwrap();
        assert_eq!(listed.status(), StatusCode::OK);
        let listed_body = to_bytes(listed.into_body(), usize::MAX).await.unwrap();
        let channels: Vec<Channel> = serde_json::from_slice(&listed_body).unwrap();
        assert_eq!(channels.len(), 1);
        assert_eq!(channels[0].id, channel.id);

        let denied = app.clone().oneshot(
            authorized_request("GET", &format!("/v1/channels/{}/messages", channel.id), &bob.access_token, None)
        ).await.unwrap();
        assert_eq!(denied.status(), StatusCode::FORBIDDEN);

        let denied_member_list = app.clone().oneshot(
            authorized_request(
                "GET",
                &format!("/v1/channels/{}/members", channel.id),
                &bob.access_token,
                None,
            )
        ).await.unwrap();
        assert_eq!(denied_member_list.status(), StatusCode::FORBIDDEN);

        let add_member = authorized_request(
            "POST",
            &format!("/v1/channels/{}/members", channel.id),
            &alice.access_token,
            Some(serde_json::json!({ "username": "bob" })),
        );
        let added = app.clone().oneshot(add_member).await.unwrap();
        assert_eq!(added.status(), StatusCode::OK);

        let listed_members = app.clone().oneshot(
            authorized_request(
                "GET",
                &format!("/v1/channels/{}/members", channel.id),
                &alice.access_token,
                None,
            )
        ).await.unwrap();
        assert_eq!(listed_members.status(), StatusCode::OK);
        let members_body = to_bytes(listed_members.into_body(), usize::MAX).await.unwrap();
        let members: Vec<User> = serde_json::from_slice(&members_body).unwrap();
        assert_eq!(
            members.iter().map(|member| member.username.as_str()).collect::<Vec<_>>(),
            vec!["alice", "bob"]
        );

        let allowed = app.oneshot(
            authorized_request("GET", &format!("/v1/channels/{}/messages", channel.id), &bob.access_token, None)
        ).await.unwrap();
        assert_eq!(allowed.status(), StatusCode::OK);
    }

    #[test]
    fn websocket_handshake_requires_a_valid_channel_member_session() {
        let repository = SqliteMessageRepository::open(":memory:").unwrap();
        let alice = repository.register_user("alice", "unused-hash").unwrap();
        let bob = repository.register_user("bob", "unused-hash").unwrap();
        let channel = repository.create_channel("general", &alice.id).unwrap();
        let alice_auth = issue_session(&repository, alice.clone()).unwrap();
        let bob_auth = issue_session(&repository, bob).unwrap();

        let connected = authenticate_channel_socket(&alice_auth.access_token, &channel.id, &repository).unwrap();
        assert_eq!(connected.id, alice.id);
        let invalid = authenticate_channel_socket("not-a-session", &channel.id, &repository).unwrap_err();
        assert_eq!(invalid.status(), StatusCode::UNAUTHORIZED);
        let not_a_member = authenticate_channel_socket(&bob_auth.access_token, &channel.id, &repository).unwrap_err();
        assert_eq!(not_a_member.status(), StatusCode::FORBIDDEN);
    }

    #[tokio::test]
    async fn sender_identity_comes_from_session_not_request_body() {
        let app = router();
        let alice = register_user(&app, "alice", "alice secure password").await;

        let channel_response = app.clone().oneshot(authorized_request(
            "POST", "/v1/channels", &alice.access_token,
            Some(serde_json::json!({ "name": "general" })),
        )).await.unwrap();
        let channel_body = to_bytes(channel_response.into_body(), usize::MAX).await.unwrap();
        let channel: Channel = serde_json::from_slice(&channel_body).unwrap();

        let response = app.clone().oneshot(authorized_request(
            "POST",
            &format!("/v1/channels/{}/messages", channel.id),
            &alice.access_token,
            Some(serde_json::json!({
                "content": "Hello from the authenticated user",
                "author_id": "pretend-admin"
            })),
        )).await.unwrap();
        assert_eq!(response.status(), StatusCode::CREATED);
        let body = to_bytes(response.into_body(), usize::MAX).await.unwrap();
        let message: Message = serde_json::from_slice(&body).unwrap();
        assert_eq!(message.author_id, alice.user.id);
        assert_eq!(message.content, "Hello from the authenticated user");
    }

    #[test]
    fn sqlite_persists_accounts_sessions_channels_and_messages() {
        let path = temporary_database_path();
        let (user, channel, token_hash) = {
            let store = SqliteMessageRepository::open(&path).unwrap();
            let user = store.register_user("persistent", "argon-hash-placeholder").unwrap();
            let channel = store.create_channel("general", &user.id).unwrap();
            store.create_session("sha256-token-digest", &user.id, i64::MAX).unwrap();
            store.append(Message {
                id: "saved-message".into(),
                channel_id: channel.id.clone(),
                author_id: user.id.clone(),
                content: "This survives restart".into(),
                created_at: "2026-01-01T00:00:00Z".into(),
                edited_at: None,
            }).unwrap();
            (user, channel, "sha256-token-digest".to_string())
        };

        {
            let store = SqliteMessageRepository::open(&path).unwrap();
            assert_eq!(store.user_for_session(&token_hash, 0).unwrap().unwrap().id, user.id);
            store.ensure_channel_member(&user.id, &channel.id).unwrap();
            let page = store.list_channel(&channel.id, 0, 10).unwrap();
            assert_eq!(page.items[0].content, "This survives restart");
        }

        let _ = fs::remove_file(&path);
        let _ = fs::remove_file(path.with_extension("sqlite-shm"));
        let _ = fs::remove_file(path.with_extension("sqlite-wal"));
    }

    #[tokio::test]
    async fn duplicate_usernames_and_weak_passwords_are_rejected() {
        let app = router();
        let first = register_user(&app, "same_name", "first secure password").await;
        assert_eq!(first.user.username, "same_name");

        let duplicate = app.clone().oneshot(Request::builder()
            .method("POST")
            .uri("/v1/auth/register")
            .header("content-type", "application/json")
            .body(Body::from(serde_json::json!({
                "username": "SAME_NAME",
                "password": "another secure password"
            }).to_string())).unwrap()
        ).await.unwrap();
        assert_eq!(duplicate.status(), StatusCode::CONFLICT);

        let weak = app.oneshot(Request::builder()
            .method("POST")
            .uri("/v1/auth/register")
            .header("content-type", "application/json")
            .body(Body::from(serde_json::json!({
                "username": "weak_user",
                "password": "123"
            }).to_string())).unwrap()
        ).await.unwrap();
        assert_eq!(weak.status(), StatusCode::BAD_REQUEST);
    }
}
