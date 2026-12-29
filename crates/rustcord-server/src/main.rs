use std::{
    env,
    error::Error,
    io::{Error as IoError, ErrorKind},
    sync::Arc,
};

#[tokio::main]
async fn main() -> Result<(), Box<dyn Error>> {
    let database_path =
        env::var("RUSTCORD_DATABASE_PATH").unwrap_or_else(|_| "rustcord.db".to_string());
    let repository = Arc::new(rustcord_server::SqliteMessageRepository::open(&database_path)?);

    let bind = env::var("RUSTCORD_BIND").unwrap_or_else(|_| "127.0.0.1:8080".to_string());
    let listener = tokio::net::TcpListener::bind(&bind)
        .await
        .map_err(|error| IoError::new(ErrorKind::AddrNotAvailable, format!("could not bind {bind}: {error}")))?;

    println!("Rustcord API listening on http://{bind}");
    println!("Health endpoint: http://{bind}/health");
    println!("SQLite database: {database_path}");
    println!("Create an account with POST /v1/auth/register");
    rustcord_server::serve_with_repository(listener, repository).await?;
    Ok(())
}
