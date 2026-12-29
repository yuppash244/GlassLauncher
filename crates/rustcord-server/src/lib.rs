//! Backend-side message repository contracts and an in-memory implementation.
//!
//! This crate is transport- and database-agnostic. The in-memory store is useful
//! for tests and local development; it is not a production persistence layer.

use rustcord_core::Message;
use std::collections::HashMap;
use std::sync::RwLock;

const MAX_MESSAGE_CHARS: usize = 4_000;
const MAX_PAGE_SIZE: usize = 100;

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

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MessagePage {
    pub items: Vec<Message>,
    /// Offset to pass to the next request, or None when the page is complete.
    pub next_offset: Option<usize>,
}

/// Persistence boundary. A database-backed implementation can replace the
/// in-memory store without changing callers.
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
        if message.content.chars().count() > MAX_MESSAGE_CHARS {
            return Err(StoreError::ContentTooLong {
                max_chars: MAX_MESSAGE_CHARS,
            });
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

#[cfg(test)]
mod tests {
    use super::*;

    fn message(id: &str, created_at: &str, content: &str) -> Message {
        Message {
            id: id.into(),
            channel_id: "general".into(),
            author_id: "user-1".into(),
            content: content.into(),
            created_at: created_at.into(),
            edited_at: None,
        }
    }

    #[test]
    fn appends_and_returns_messages_in_stable_order() {
        let store = InMemoryMessageRepository::new();
        store.append(message("m2", "2026-01-02T00:00:00Z", "second")).unwrap();
        store.append(message("m1", "2026-01-01T00:00:00Z", "first")).unwrap();

        let page = store.list_channel("general", 0, 10).unwrap();
        assert_eq!(page.items.iter().map(|m| m.id.as_str()).collect::<Vec<_>>(), vec!["m1", "m2"]);
        assert_eq!(page.next_offset, None);
    }

    #[test]
    fn paginates_without_skipping_messages() {
        let store = InMemoryMessageRepository::new();
        for n in 1..=3 {
            store.append(message(&format!("m{n}"), &format!("2026-01-0{n}"), "hello")).unwrap();
        }

        let first = store.list_channel("general", 0, 2).unwrap();
        assert_eq!(first.items.len(), 2);
        assert_eq!(first.next_offset, Some(2));

        let second = store.list_channel("general", 2, 2).unwrap();
        assert_eq!(second.items[0].id, "m3");
        assert_eq!(second.next_offset, None);
    }

    #[test]
    fn rejects_blank_and_oversized_messages() {
        let store = InMemoryMessageRepository::new();
        assert_eq!(store.append(message("m1", "now", "  ")), Err(StoreError::EmptyContent));
        assert_eq!(
            store.append(message("m2", "now", &"x".repeat(MAX_MESSAGE_CHARS + 1))),
            Err(StoreError::ContentTooLong { max_chars: MAX_MESSAGE_CHARS })
        );
    }

    #[test]
    fn rejects_duplicate_ids_across_channels() {
        let store = InMemoryMessageRepository::new();
        store.append(message("same", "now", "hello")).unwrap();
        let mut duplicate = message("same", "later", "again");
        duplicate.channel_id = "other".into();
        assert_eq!(store.append(duplicate), Err(StoreError::DuplicateMessageId));
    }

    #[test]
    fn rejects_invalid_page_sizes() {
        let store = InMemoryMessageRepository::new();
        assert_eq!(
            store.list_channel("general", 0, MAX_PAGE_SIZE + 1),
            Err(StoreError::InvalidPageSize { max: MAX_PAGE_SIZE })
        );
    }
}
