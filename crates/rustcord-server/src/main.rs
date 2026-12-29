use std::{env, error::Error};

#[tokio::main]
async fn main() -> Result<(), Box<dyn Error>> {
    let token = env::var("RUSTCORD_API_TOKEN")
        .map_err(|_| "RUSTCORD_API_TOKEN must be set before starting Rustcord Server")?;
    if token.trim().is_empty() {
        return Err("RUSTCORD_API_TOKEN must not be empty".into());
    }

    let bind = env::var("RUSTCORD_BIND").unwrap_or_else(|_| "127.0.0.1:8080".to_string());
    let listener = tokio::net::TcpListener::bind(&bind).await?;

    println!("Rustcord API listening on http://{bind}");
    println!("Health endpoint: http://{bind}/health");
    rustcord_server::serve(listener, token).await?;
    Ok(())
}
