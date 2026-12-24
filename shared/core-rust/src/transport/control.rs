use crate::protocol::{cmd_chck, decode_text_lossy, TCP_CONTROL_PORT};
use std::path::PathBuf;
use std::time::Duration;
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::net::TcpStream;
use tokio::sync::mpsc;

#[derive(Debug, Clone)]
pub enum ControlEvent {
    Connected(String),
    Disconnected(String),
    Line(String),
    CoverSaved { path: String, is_bmp: bool },
}

/// Manages TCP 32505 persistent connection, heartbeat CMD_CHCK, and :BMPF:/:JPGF: hex image blocks.
pub fn spawn_control_loop(
    mut ip_rx: mpsc::Receiver<String>,
    mut cmd_rx: mpsc::Receiver<String>,
    event_tx: mpsc::Sender<ControlEvent>,
    cover_dir: PathBuf,
) -> tokio::task::JoinHandle<()> {
    tokio::spawn(async move {
        let mut current_ip = String::new();
        let mut chck_seq: u32 = 0;

        loop {
            while let Ok(new_ip) = ip_rx.try_recv() {
                current_ip = new_ip;
            }
            if current_ip.is_empty() {
                match ip_rx.recv().await {
                    Some(ip) => current_ip = ip,
                    None => break,
                }
            }

            let addr = format!("{current_ip}:{TCP_CONTROL_PORT}");
            let stream = match tokio::time::timeout(Duration::from_secs(3), TcpStream::connect(&addr)).await {
                Ok(Ok(s)) => s,
                _ => {
                    let _ = event_tx.send(ControlEvent::Disconnected(current_ip.clone())).await;
                    tokio::time::sleep(Duration::from_millis(1500)).await;
                    continue;
                }
            };

            let _ = event_tx.send(ControlEvent::Connected(current_ip.clone())).await;
            let (reader, mut writer) = stream.into_split();
            let mut buf_reader = BufReader::new(reader);
            let mut line_buf = Vec::with_capacity(512);
            let mut heartbeat = tokio::time::interval(Duration::from_secs(2));
            let mut missed_beats: u8 = 0;

            let mut img_mode: Option<(bool, usize, Vec<u8>)> = None; // (is_bmp, remaining_lines, bytes)

            loop {
                tokio::select! {
                    Some(new_ip) = ip_rx.recv() => {
                        if new_ip != current_ip {
                            current_ip = new_ip;
                            break;
                        }
                    }
                    Some(cmd) = cmd_rx.recv() => {
                        let wire = format!("{cmd}\n");
                        if writer.write_all(wire.as_bytes()).await.is_err() {
                            break;
                        }
                        let _ = writer.flush().await;
                    }
                    _ = heartbeat.tick() => {
                        if missed_beats >= 3 {
                            break;
                        }
                        chck_seq = chck_seq.wrapping_add(1);
                        let wire = format!("{}\n", cmd_chck(chck_seq));
                        if writer.write_all(wire.as_bytes()).await.is_err() {
                            break;
                        }
                        let _ = writer.flush().await;
                        missed_beats += 1;
                    }
                    read_res = buf_reader.read_until(b'\n', &mut line_buf) => {
                        match read_res {
                            Ok(0) | Err(_) => break,
                            Ok(_) => {
                                let line = decode_text_lossy(&line_buf);
                                line_buf.clear();
                                if line.is_empty() {
                                    continue;
                                }

                                if let Some((is_bmp, mut rem, mut bytes)) = img_mode.take() {
                                    let is_ctrl = line.len() >= 6 && line.starts_with(':');
                                    if !is_ctrl && rem > 0 {
                                        decode_hex_line(&line, &mut bytes);
                                        rem -= 1;
                                        if rem > 0 {
                                            img_mode = Some((is_bmp, rem, bytes));
                                            continue;
                                        }
                                    }
                                    if let Ok(path) = save_cover_bytes(&cover_dir, is_bmp, &bytes).await {
                                        let _ = event_tx.send(ControlEvent::CoverSaved { path, is_bmp }).await;
                                    }
                                    if !is_ctrl {
                                        continue;
                                    }
                                }

                                if line.starts_with(":BMPF:") || line.starts_with(":JPGF:") {
                                    let is_bmp = line.starts_with(":BMPF:");
                                    let count = line.chars().skip(6).collect::<String>().trim().parse::<usize>().unwrap_or(0);
                                    if count > 0 {
                                        img_mode = Some((is_bmp, count, Vec::with_capacity(count * 32)));
                                        continue;
                                    }
                                }
                                if line.starts_with(":CHCK:") {
                                    missed_beats = 0;
                                }
                                let _ = event_tx.send(ControlEvent::Line(line)).await;
                            }
                        }
                    }
                }
            }
            let _ = event_tx.send(ControlEvent::Disconnected(current_ip.clone())).await;
            tokio::time::sleep(Duration::from_millis(800)).await;
        }
    })
}

fn decode_hex_line(line: &str, out: &mut Vec<u8>) {
    let bytes = line.as_bytes();
    let mut i = 0;
    while i + 1 < bytes.len() {
        if let Ok(s) = std::str::from_utf8(&bytes[i..i + 2]) {
            if let Ok(v) = u8::from_str_radix(s, 16) {
                out.push(v);
            }
        }
        i += 2;
    }
}

async fn save_cover_bytes(dir: &PathBuf, is_bmp: bool, bytes: &[u8]) -> std::io::Result<String> {
    tokio::fs::create_dir_all(dir).await?;
    let name = if is_bmp { "hw_cover.bmp" } else { "hw_cover.jpg" };
    let path = dir.join(name);
    tokio::fs::write(&path, bytes).await?;
    Ok(path.to_string_lossy().to_string())
}
