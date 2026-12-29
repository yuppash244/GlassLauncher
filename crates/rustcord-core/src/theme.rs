use serde::{Deserialize, Serialize};
use thiserror::Error;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "lowercase")]
pub enum Appearance { #[default] Dark, Light, Amoled }

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(tag = "kind", content = "value", rename_all = "snake_case")]
pub enum Wallpaper { #[default] Gradient, None, Asset(String) }

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct GlassSettings { pub intensity: u8, pub blur_radius: u8 }
impl Default for GlassSettings { fn default() -> Self { Self { intensity: 70, blur_radius: 18 } } }

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ThemeConfig { pub name: String, pub appearance: Appearance, pub accent: String, pub wallpaper: Wallpaper, pub glass: GlassSettings }
impl Default for ThemeConfig { fn default() -> Self { Self { name: "Midnight Violet".into(), appearance: Appearance::Dark, accent: "#9333EA".into(), wallpaper: Wallpaper::Gradient, glass: GlassSettings::default() } } }

#[derive(Debug, Error, PartialEq, Eq)]
pub enum ThemeError {
 #[error("theme name must not be empty")] EmptyName,
 #[error("accent must be a six-digit hex colour such as #9333EA")] InvalidAccent,
 #[error("glass intensity must be between 0 and 100")] InvalidGlassIntensity,
 #[error("glass blur radius must be between 0 and 40")] InvalidBlurRadius,
}
impl ThemeConfig {
 pub fn validate(&self) -> Result<(), ThemeError> {
  if self.name.trim().is_empty() { return Err(ThemeError::EmptyName); }
  let b = self.accent.as_bytes();
  if b.len()!=7 || b[0]!=b'#' || !b[1..].iter().all(u8::is_ascii_hexdigit) { return Err(ThemeError::InvalidAccent); }
  if self.glass.intensity>100 { return Err(ThemeError::InvalidGlassIntensity); }
  if self.glass.blur_radius>40 { return Err(ThemeError::InvalidBlurRadius); }
  Ok(())
 }
 pub fn to_json(&self) -> Result<String, serde_json::Error> { serde_json::to_string_pretty(self) }
 pub fn from_json(s: &str) -> Result<Self, serde_json::Error> { serde_json::from_str(s) }
}
#[cfg(test)] mod tests {
 use super::*;
 #[test] fn default_theme_is_valid() { assert!(ThemeConfig::default().validate().is_ok()); }
 #[test] fn rejects_bad_accent() { let mut t=ThemeConfig::default(); t.accent="purple".into(); assert_eq!(t.validate(),Err(ThemeError::InvalidAccent)); }
 #[test] fn json_round_trip() { let t=ThemeConfig::default(); assert_eq!(t,ThemeConfig::from_json(&t.to_json().unwrap()).unwrap()); }
}
