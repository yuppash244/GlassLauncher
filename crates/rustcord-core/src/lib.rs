//! Shared, platform-independent Rustcord domain logic.
pub mod models;
pub mod theme;
pub use models::{Channel, ChannelKind, Community, Message, PresenceStatus, User};
pub use theme::{Appearance, GlassSettings, ThemeConfig, Wallpaper};
