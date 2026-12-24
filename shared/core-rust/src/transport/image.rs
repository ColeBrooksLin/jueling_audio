use crate::protocol::{cmd_isml, TCP_CONTROL_PORT};
use std::path::PathBuf;
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio::sync::Semaphore;

/// Fetches CMD_ISML thumbnails and CMD_IMAG/CMD_BACK covers over short-lived TCP 32505 connections.
pub struct ImageFetcher {
    cache_dir: PathBuf,
    semaphore: Arc<Semaphore>,
}

impl ImageFetcher {
    pub fn new(cache_dir: PathBuf) -> Self {
        Self {
            cache_dir,
            semaphore: Arc::new(Semaphore::new(3)),
        }
    }

    pub async fn fetch_thumbnail(&self, ip: &str, disk: i32, idx: i32) -> Option<String> {
        let _ = tokio::fs::create_dir_all(&self.cache_dir).await;
        let path = self.cache_dir.join(format!("thumb_{disk}_{idx}.img"));
        if tokio::fs::try_exists(&path).await.unwrap_or(false) {
            return Some(path.to_string_lossy().to_string());
        }

        let _permit = self.semaphore.acquire().await.ok()?;
        let addr = format!("{ip}:{TCP_CONTROL_PORT}");
        let mut stream = tokio::time::timeout(Duration::from_secs(2), TcpStream::connect(&addr))
            .await
            .ok()?
            .ok()?;

        let cmd = format!("{}\n", cmd_isml(disk, idx));
        stream.write_all(cmd.as_bytes()).await.ok()?;
        stream.flush().await.ok()?;

        let mut data = Vec::with_capacity(16 * 1024);
        let _ = tokio::time::timeout(Duration::from_secs(2), stream.read_to_end(&mut data)).await;
        if data.is_empty() {
            return None;
        }
        tokio::fs::write(&path, &data).await.ok()?;
        Some(path.to_string_lossy().to_string())
    }

    pub async fn fetch_command_image(&self, ip: &str, cmd: &str, tag: &str) -> Option<String> {
        let _ = tokio::fs::create_dir_all(&self.cache_dir).await;
        let path = self.cache_dir.join(format!("cover_{tag}.img"));

        let _permit = self.semaphore.acquire().await.ok()?;
        let addr = format!("{ip}:{TCP_CONTROL_PORT}");
        let mut stream = tokio::time::timeout(Duration::from_secs(2), TcpStream::connect(&addr))
            .await
            .ok()?
            .ok()?;

        let wire = format!("{cmd}\n");
        stream.write_all(wire.as_bytes()).await.ok()?;
        stream.flush().await.ok()?;

        let mut data = Vec::with_capacity(64 * 1024);
        let _ = tokio::time::timeout(Duration::from_secs(2), stream.read_to_end(&mut data)).await;
        if data.is_empty() {
            return None;
        }
        tokio::fs::write(&path, &data).await.ok()?;
        Some(path.to_string_lossy().to_string())
    }
}
