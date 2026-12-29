use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct User { pub id: String, pub username: String, pub display_name: Option<String>, pub avatar_url: Option<String>, pub status: PresenceStatus }
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all="snake_case")]
pub enum PresenceStatus { #[default] Offline, Online, Idle, DoNotDisturb }
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Community { pub id: String, pub name: String, pub icon_url: Option<String> }
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Channel { pub id: String, pub community_id: Option<String>, pub name: String, pub kind: ChannelKind }
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all="snake_case")]
pub enum ChannelKind { Text, Voice, DirectMessage }
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Message { pub id: String, pub channel_id: String, pub author_id: String, pub content: String, pub created_at: String, pub edited_at: Option<String> }
