use jueling_core::model::AppSnapshot;
use jueling_core::{CoreCallback, JuelingCore};
use std::time::Duration;

struct PrintCallback;

impl CoreCallback for PrintCallback {
    fn on_snapshot(&self, snapshot: AppSnapshot) {
        println!(
            "[SNAPSHOT] conn={:?}, devices={}, track='{}', pos={}/{}s, vol={}%",
            snapshot.connection,
            snapshot.devices.len(),
            snapshot.player.track_title,
            snapshot.player.position_sec,
            snapshot.player.duration_sec,
            snapshot.player.volume
        );
    }

    fn on_toast(&self, message: String) {
        println!("[TOAST] {message}");
    }

    fn on_nas_shares_found(&self, ip: String, shares: Vec<String>) {
        println!("[NAS {ip}] shares={shares:?}");
    }
}

fn main() {
    let tmp = std::env::temp_dir().join("jueling_smoke");
    let core = JuelingCore::new(
        tmp.join("data").to_string_lossy().to_string(),
        tmp.join("cache").to_string_lossy().to_string(),
        Box::new(PrintCallback),
    )
    .expect("init core");

    println!("Listening for UDP 19505 device broadcasts for 8s...");
    if let Some(ip) = std::env::args().nth(1) {
        println!("Manual connect to {ip}:32505");
        core.connect_device(ip);
        std::thread::sleep(Duration::from_millis(800));
        core.refresh_sources();
    }
    std::thread::sleep(Duration::from_secs(8));
}
