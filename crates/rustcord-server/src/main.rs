use std::{env, net::SocketAddr, sync::Arc};

use rustcord_server::{serve_with_repository, SqliteMessageRepository};

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let database_path = env::var("RUSTCORD_DATABASE")
        .unwrap_or_else(|_| "rustcord.sqlite3".to_string());
    let address: SocketAddr = env::var("RUSTCORD_BIND")
        .unwrap_or_else(|_| "127.0.0.1:8787".to_string())
        .parse()?;

    let repository = Arc::new(SqliteMessageRepository::open(&database_path)?);
    let listener = tokio::net::TcpListener::bind(address).await?;
    println!("Rustcord API listening on http://{address}");
    println!("SQLite database: {database_path}");
    serve_with_repository(listener, repository).await?;
    Ok(())
}
