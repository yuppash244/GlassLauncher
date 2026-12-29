use serde::Serialize;

#[derive(Serialize)]
struct AppInfo {
    name: &'static str,
    version: &'static str,
    platform: &'static str,
}

#[tauri::command]
fn get_app_info() -> AppInfo {
    AppInfo {
        name: "Rustcord",
        version: env!("CARGO_PKG_VERSION"),
        platform: std::env::consts::OS,
    }
}

#[cfg(feature = "upstream-discord")]
pub mod upstream_discord {
    pub use discord::{Http, *};
}

#[cfg(feature = "upstream-plugins")]
pub mod upstream_plugins {
    pub use rencord::*;
}

#[cfg(feature = "upstream-voice")]
pub mod upstream_voice {
    pub use voice::*;
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .invoke_handler(tauri::generate_handler![get_app_info])
        .run(tauri::generate_context!())
        .expect("error while running Rustcord");
}
