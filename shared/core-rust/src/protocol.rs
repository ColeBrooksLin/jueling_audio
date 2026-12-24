use crate::model::DsdOutputMode;
use encoding_rs::GBK;

pub const UDP_DISCOVERY_PORT: u16 = 19505;
pub const TCP_CONTROL_PORT: u16 = 32505;

/// Decode bytes preferring UTF-8 (tolerating 1-2 trailing UDP checksum bytes) and falling back to GBK.
pub fn decode_text_lossy(bytes: &[u8]) -> String {
    match std::str::from_utf8(bytes) {
        Ok(s) => s.trim_end_matches(['\r', '\n', '\0']).to_string(),
        Err(e) if e.valid_up_to() >= bytes.len().saturating_sub(2) => {
            std::str::from_utf8(&bytes[..e.valid_up_to()])
                .unwrap_or("")
                .trim_end_matches(['\r', '\n', '\0'])
                .to_string()
        }
        Err(_) => {
            let (cow, _, _) = GBK.decode(bytes);
            cow.trim_end_matches(['\r', '\n', '\0']).to_string()
        }
    }
}

pub fn format_disk3(disk: i32) -> String {
    format!("{:03}", disk.clamp(0, 999))
}

// --- Outbound CMD_* builders ---

pub fn cmd_chck(seq: u32) -> String {
    format!("CMD_CHCK{seq}")
}

pub fn cmd_play() -> &'static str {
    "CMD_PLAY"
}

pub fn cmd_next() -> &'static str {
    "CMD_NEXT"
}

pub fn cmd_prev() -> &'static str {
    "CMD_PREV"
}

pub fn cmd_mode() -> &'static str {
    "CMD_MODE"
}

pub fn cmd_mute() -> &'static str {
    "CMD_MUTE"
}

pub fn cmd_svol(vol: u8) -> String {
    format!("CMD_SVOL{}", vol.min(100))
}

pub fn cmd_seek(pos_sec: u32) -> String {
    format!("CMD_SEEK{pos_sec}")
}

pub fn cmd_ldir(disk: i32, idx: i32) -> String {
    format!("CMD_LDIR{}{}", format_disk3(disk), idx)
}

pub fn cmd_pdir(disk: i32, idx: i32) -> String {
    format!("CMD_PDIR{}{}", format_disk3(disk), idx)
}

pub fn cmd_pone(disk: i32, idx: i32) -> String {
    format!("CMD_PONE{}{}", format_disk3(disk), idx)
}

pub fn cmd_srch(keyword: &str) -> String {
    format!("CMD_SRCH{}", keyword.trim())
}

pub fn cmd_isml(disk: i32, idx: i32) -> String {
    format!("CMD_ISML{} {}", format_disk3(disk), idx)
}

pub fn cmd_imag(disk: i32, idx: i32) -> String {
    format!("CMD_IMAG{}{}", format_disk3(disk), idx)
}

pub fn cmd_back(disk: i32, idx: i32) -> String {
    format!("CMD_BACK{}{}", format_disk3(disk), idx)
}

pub fn cmd_scan(disk: i32, item_type: char) -> String {
    format!("CMD_SCAN{}{}", format_disk3(disk), item_type)
}

pub fn cmd_dele(disk: i32) -> String {
    format!("CMD_DELE{}", format_disk3(disk))
}

pub fn cmd_dlna(item_type: char) -> String {
    format!("CMD_DLNA{item_type}")
}

pub fn cmd_rsdl() -> &'static str {
    "CMD_RSDL"
}

pub fn cmd_dopf(mode: DsdOutputMode) -> &'static str {
    match mode {
        DsdOutputMode::Native => "CMD_DOPF0 ",
        DsdOutputMode::DoP => "CMD_DOPF1 ",
        DsdOutputMode::Pcm => "CMD_DOPF2 ",
    }
}

pub fn cmd_dacp(index: u8) -> String {
    format!("CMD_DACP{} ", index.min(5))
}

pub fn cmd_dacd(index: u8) -> String {
    format!("CMD_DACD{} ", index.min(1))
}

pub fn cmd_dlrf() -> &'static str {
    "CMD_DLRF"
}

pub fn cmd_gapl() -> &'static str {
    "CMD_GAPL"
}

pub fn cmd_doff() -> &'static str {
    "CMD_DOFF"
}

pub fn cmd_sdby() -> &'static str {
    "CMD_SDBY"
}

pub fn cmd_clrd() -> &'static str {
    "CMD_CLRD"
}

pub fn cmd_nasv(ip: &str, user: &str, pass: &str) -> String {
    let u = if user.trim().is_empty() { "jialong" } else { user.trim() };
    let p = if pass.trim().is_empty() { "1234" } else { pass.trim() };
    format!("CMD_NASV{}^^{}^^{}", ip.trim(), u, p)
}

pub fn cmd_nass(ip: &str, user: &str, pass: &str, share: &str) -> String {
    let u = if user.trim().is_empty() { "jialong" } else { user.trim() };
    let p = if pass.trim().is_empty() { "1234" } else { pass.trim() };
    format!("CMD_NASS{}^^{}^^{}^^{}", ip.trim(), u, p, share.trim())
}

// --- Inbound :*: frame parsers ---

#[derive(Debug, PartialEq, Eq)]
pub struct LdirFrame {
    pub disk: i32,
    pub dir_idx: i32,
    pub path: String,
}

#[derive(Debug, PartialEq, Eq)]
pub struct ListFrame {
    pub disk: i32,
    pub item_type: char,
    pub idx: i32,
    pub name: String,
}

#[derive(Debug, PartialEq, Eq)]
pub struct NmsgFrame {
    pub mute: char,
    pub pause: char,
    pub mode: char,
    pub dop_mode: char,
    pub dsd_lr: char,
    pub gapless: char,
}

#[derive(Debug, PartialEq, Eq)]
pub struct InfoFrame {
    pub model: String,
    pub idx: i32,
    pub disk: i32,
    pub cur_time_sec: u32,
    pub duration_sec: u32,
    pub sample_rate_hz: u32,
    pub mute: char,
    pub pause: char,
    pub mode: char,
    pub bps: u32,
    pub vol: u8,
    pub dop_mode: char,
    pub dsd_lr: char,
    pub gapless: char,
    pub dsd_filter: char,
    pub pcm_filter: char,
    pub parents: i32,
    pub bk_light: i32,
    pub core_version: String,
    pub audio_version: String,
    pub music_name: String,
    pub dir_name: String,
    pub fmt_name: String,
}

#[derive(Debug, PartialEq, Eq)]
pub enum InboundFrame {
    Check,
    Cleared,
    ResyncDlna,
    NoFile,
    NasSaved,
    NasVolume(String),
    SearchHeader(String),
    FavHeader(String),
    Ldir(LdirFrame),
    List(ListFrame),
    Nmsg(NmsgFrame),
    Info(InfoFrame),
    BmpReady,
    JpgReady,
    ImageDone,
    Noti,
    Unknown(String),
}

fn substr_chars(s: &str, start: usize, end: usize) -> Option<String> {
    let chars: Vec<char> = s.chars().collect();
    if end > chars.len() || start > end {
        return None;
    }
    Some(chars[start..end].iter().collect())
}

fn substr_from(s: &str, start: usize) -> String {
    s.chars().skip(start).collect()
}

pub fn parse_inbound_line(raw: &str) -> Option<InboundFrame> {
    let line = if raw.starts_with("IP") {
        let idx = raw.find(':')?;
        &raw[idx..]
    } else {
        raw
    };
    if line.chars().count() < 6 {
        return None;
    }
    let prefix = substr_chars(line, 0, 6)?;
    let frame = match prefix.as_str() {
        ":CHCK:" => InboundFrame::Check,
        ":CLRD:" => InboundFrame::Cleared,
        ":RSDL:" => InboundFrame::ResyncDlna,
        ":NOFL:" => InboundFrame::NoFile,
        ":NASS:" => InboundFrame::NasSaved,
        ":BMPF:" => InboundFrame::BmpReady,
        ":JPGF:" => InboundFrame::JpgReady,
        ":IMAG:" => InboundFrame::ImageDone,
        ":NOTI:" => InboundFrame::Noti,
        ":NASV:" => InboundFrame::NasVolume(substr_from(line, 6)),
        ":SRCH:" => InboundFrame::SearchHeader(substr_from(line, 6)),
        ":FAVI:" => InboundFrame::FavHeader(substr_from(line, 6)),
        ":LDIR:" => {
            let disk = substr_chars(line, 6, 9)?.trim().parse::<i32>().ok()?;
            let dir_idx = substr_chars(line, 9, 15)?.trim().parse::<i32>().ok()?;
            let mut rest = substr_from(line, 15);
            // Skip repeating 6-char parent index chunks (e.g. "000004000000" or "-00001") before path text
            while rest.chars().count() >= 6 {
                let chunk: String = rest.chars().take(6).collect();
                if chunk.trim().parse::<i32>().is_ok() && !chunk.chars().any(|c| c.is_alphabetic()) {
                    let after: String = rest.chars().skip(6).collect();
                    if after.trim().is_empty() {
                        rest = after;
                        break;
                    }
                    rest = after;
                } else {
                    break;
                }
            }
            let path = if rest.trim().is_empty() || rest.trim() == "/" {
                "根目录".to_string()
            } else {
                rest.trim().to_string()
            };
            InboundFrame::Ldir(LdirFrame { disk, dir_idx, path })
        }
        ":LIST:" => {
            let disk = substr_chars(line, 6, 9)?.trim().parse::<i32>().ok()?;
            let item_type = line.chars().nth(9)?;
            let idx = substr_chars(line, 10, 16)?.trim().parse::<i32>().ok()?;
            let name = substr_from(line, 16).replace("^^", "\n");
            InboundFrame::List(ListFrame { disk, item_type, idx, name })
        }
        ":nmsg:" => {
            let chars: Vec<char> = line.chars().collect();
            if chars.len() < 12 {
                return None;
            }
            InboundFrame::Nmsg(NmsgFrame {
                mute: chars[6],
                pause: chars[7],
                mode: chars[8],
                dop_mode: chars[9],
                dsd_lr: chars[10],
                gapless: chars[11],
            })
        }
        ":info:" => {
            let chars: Vec<char> = line.chars().collect();
            if chars.len() < 72 {
                return None;
            }
            let model: String = chars[6..10].iter().collect();
            let idx = chars[10..16].iter().collect::<String>().trim().parse::<i32>().ok()?;
            let disk = chars[16..19].iter().collect::<String>().trim().parse::<i32>().ok()?;
            let cur_time_sec = chars[19..24].iter().collect::<String>().trim().parse::<u32>().ok()?;
            let duration_sec = chars[24..29].iter().collect::<String>().trim().parse::<u32>().ok()?;
            let sample_rate_hz = chars[29..37].iter().collect::<String>().trim().parse::<u32>().ok()?;
            let bps = chars[40..42].iter().collect::<String>().trim().parse::<u32>().ok()?;
            let vol = chars[42..45].iter().collect::<String>().trim().parse::<u8>().ok()?;
            let mut parents = chars[50..56].iter().collect::<String>().trim().parse::<i32>().ok()?;
            if disk == 998 || disk == 999 {
                parents = -1;
            }
            let bk_light = chars[56..59].iter().collect::<String>().trim().parse::<i32>().unwrap_or(0);
            let core_version = chars[59..67].iter().collect::<String>().trim().to_string();
            let audio_version = chars[67..72].iter().collect::<String>().trim().to_string();

            let tail: String = chars[72..].iter().collect();
            let mut parts = tail.splitn(3, "^^");
            let music_name = parts.next().unwrap_or("").trim().to_string();
            let dir_name = parts.next().unwrap_or("").trim().to_string();
            let fmt_name = parts
                .next()
                .unwrap_or("")
                .trim_matches(|c: char| c.is_whitespace() || c.is_control() || c == '/' || c == '\u{FFFD}')
                .to_string();

            InboundFrame::Info(InfoFrame {
                model: model.trim().to_string(),
                idx,
                disk,
                cur_time_sec,
                duration_sec,
                sample_rate_hz,
                mute: chars[37],
                pause: chars[38],
                mode: chars[39],
                bps,
                vol: vol.min(100),
                dop_mode: chars[45],
                dsd_lr: chars[46],
                gapless: chars[47],
                dsd_filter: chars[48],
                pcm_filter: chars[49],
                parents,
                bk_light,
                core_version,
                audio_version,
                music_name,
                dir_name,
                fmt_name,
            })
        }
        _ => InboundFrame::Unknown(line.to_string()),
    };
    Some(frame)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_cmd_formatting() {
        assert_eq!(cmd_ldir(1, 25), "CMD_LDIR00125");
        assert_eq!(cmd_isml(3, 12), "CMD_ISML003 12");
        assert_eq!(cmd_dopf(DsdOutputMode::DoP), "CMD_DOPF1 ");
        assert_eq!(cmd_nasv("192.168.1.10", "", ""), "CMD_NASV192.168.1.10^^jialong^^1234");
    }

    #[test]
    fn test_parse_list_and_ldir() {
        let ldir = parse_inbound_line(":LDIR:001000012/USB1/Eagles").unwrap();
        assert_eq!(
            ldir,
            InboundFrame::Ldir(LdirFrame {
                disk: 1,
                dir_idx: 12,
                path: "/USB1/Eagles".to_string()
            })
        );

        let list = parse_inbound_line(":LIST:002D000045Hotel California^^Live").unwrap();
        assert_eq!(
            list,
            InboundFrame::List(ListFrame {
                disk: 2,
                item_type: 'D',
                idx: 45,
                name: "Hotel California\nLive".to_string()
            })
        );
    }

    #[test]
    fn test_parse_info_frame() {
        let raw = ":info:JL010000120010012000432028224000032406801100000001001V2.14.08A1.05Hotel California^^Eagles^^DSF";
        let frame = parse_inbound_line(raw).unwrap();
        match frame {
            InboundFrame::Info(info) => {
                assert_eq!(info.model, "JL01");
                assert_eq!(info.idx, 12);
                assert_eq!(info.disk, 1);
                assert_eq!(info.cur_time_sec, 120);
                assert_eq!(info.duration_sec, 432);
                assert_eq!(info.sample_rate_hz, 2822400);
                assert_eq!(info.vol, 68);
                assert_eq!(info.bps, 24);
                assert_eq!(info.music_name, "Hotel California");
                assert_eq!(info.dir_name, "Eagles");
                assert_eq!(info.fmt_name, "DSF");
            }
            other => panic!("unexpected: {other:?}"),
        }
    }

    #[test]
    fn test_parse_real_hardware_frames() {
        let real_info = ":info:J15A0002140260012200290000441000011610010104000005044CORE.0071.0.0群星 - 风吹麦浪.flac^^0Hifi群星^^FLAC ";
        match parse_inbound_line(real_info).unwrap() {
            InboundFrame::Info(info) => {
                assert_eq!(info.model, "J15A");
                assert_eq!(info.idx, 214);
                assert_eq!(info.disk, 26);
                assert_eq!(info.cur_time_sec, 122);
                assert_eq!(info.duration_sec, 290);
                assert_eq!(info.sample_rate_hz, 44100);
                assert_eq!(info.bps, 16);
                assert_eq!(info.vol, 100);
                assert_eq!(info.core_version, "CORE.007");
                assert_eq!(info.audio_version, "1.0.0");
                assert_eq!(info.music_name, "群星 - 风吹麦浪.flac");
                assert_eq!(info.dir_name, "0Hifi群星");
                assert_eq!(info.fmt_name, "FLAC");
            }
            other => panic!("unexpected: {other:?}"),
        }

        let real_ldir = ":LDIR:-01-00001磁盘列表";
        assert_eq!(
            parse_inbound_line(real_ldir).unwrap(),
            InboundFrame::Ldir(LdirFrame {
                disk: -1,
                dir_idx: -1,
                path: "磁盘列表".to_string()
            })
        );
    }

    #[test]
    fn test_gbk_fallback() {
        let (gbk_bytes, _, _) = GBK.encode("爵聆数播");
        assert_eq!(decode_text_lossy(&gbk_bytes), "爵聆数播");
    }
}
