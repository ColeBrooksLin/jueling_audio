/// LRC lyric line with timestamp in milliseconds.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct LyricLine {
    pub time_ms: u32,
    pub text: String,
}

/// Parse standard `[mm:ss.xx]text` LRC content into sorted lines.
pub fn parse_lrc(lrc: &str) -> Vec<LyricLine> {
    let mut lines = Vec::new();
    for raw_line in lrc.lines() {
        let line = raw_line.trim();
        if !line.starts_with('[') {
            continue;
        }
        if let Some(close) = line.find(']') {
            let tag = &line[1..close];
            let text = line[close + 1..].trim();
            if let Some(ms) = parse_lrc_time(tag) {
                if !text.is_empty() {
                    lines.push(LyricLine {
                        time_ms: ms,
                        text: text.to_string(),
                    });
                }
            }
        }
    }
    lines.sort_by_key(|l| l.time_ms);
    lines
}

fn parse_lrc_time(tag: &str) -> Option<u32> {
    let (min_s, sec_s) = tag.split_once(':')?;
    let mins: u32 = min_s.trim().parse().ok()?;
    let (secs, frac_ms) = if let Some((s, f)) = sec_s.split_once('.') {
        let s_val: u32 = s.trim().parse().ok()?;
        let f_trim = f.trim();
        let ms = match f_trim.len() {
            1 => f_trim.parse::<u32>().ok()? * 100,
            2 => f_trim.parse::<u32>().ok()? * 10,
            _ => f_trim[..3].parse::<u32>().ok()?,
        };
        (s_val, ms)
    } else {
        (sec_s.trim().parse().ok()?, 0)
    };
    Some(mins * 60_000 + secs * 1_000 + frac_ms)
}
