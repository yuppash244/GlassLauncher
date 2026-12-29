use std::{
    env,
    error::Error,
    io::{Error as IoError, ErrorKind},
    sync::Arc,
};

#[tokio::main]
async fn main() -> Result<(), Box<dyn Error>> {
    let token = env::var("RUSTCORD_API_TOKEN")
        .map_err(|_| IoError::new(ErrorKind::NotFound, "RUSTCORD_API_TOKEN must be set"))?;
    if token.trim().is_empty() {
        return Err(IoError::new(ErrorKind::InvalidInput, "RUSTCORD_API_TOKEN must not be empty").into());
    }

    let database_path =
        env::var("RUSTCORD_DATABASE_PATH").unwrap_or_else(|_| "rustcord.db".to_string());
    let repository = Arc::new(rustcord_server::SqliteMessageRepository::open(&database_path)?);

    let bind = env::var("RUSTCORD_BIND").unwrap_or_else(|_| "127.0.0.1:8080".to_string());
    let listener = tokio::net::TcpListener::bind(&bind).await?;

    println!("Rustcord API listening on http://{bind}");
    println!("Health endpoint: http://{bind}/health");
    println!("SQLite database: {database_path}");
    rustcord_server::serve_with_repository(listener, token, repository).await?;
    Ok(())
}
