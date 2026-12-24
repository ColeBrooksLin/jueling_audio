use crate::protocol::{decode_text_lossy, UDP_DISCOVERY_PORT};
use std::net::SocketAddr;
use tokio::net::UdpSocket;
use tokio::sync::mpsc;

#[derive(Debug, Clone)]
pub struct DiscoveryEvent {
    pub ip: String,
    pub payload: String,
}

/// Spawn UDP 19505 listener task for Jueling hardware broadcasts.
pub fn spawn_discovery(tx: mpsc::Sender<DiscoveryEvent>) -> tokio::task::JoinHandle<()> {
    tokio::spawn(async move {
        let addr = SocketAddr::from(([0, 0, 0, 0], UDP_DISCOVERY_PORT));
        let Ok(sock) = UdpSocket::bind(addr).await else {
            return;
        };
        let mut buf = [0u8; 1024];
        loop {
            match sock.recv_from(&mut buf).await {
                Ok((len, peer)) => {
                    let ip = peer.ip().to_string();
                    // UDP 19505 packets end with a 1-byte checksum; strip it before UTF-8/GBK decoding.
                    let slice = if len > 1 { &buf[..len - 1] } else { &buf[..len] };
                    let payload = decode_text_lossy(slice);
                    if tx.send(DiscoveryEvent { ip, payload }).await.is_err() {
                        break;
                    }
                }
                Err(_) => tokio::time::sleep(std::time::Duration::from_millis(500)).await,
            }
        }
    })
}
