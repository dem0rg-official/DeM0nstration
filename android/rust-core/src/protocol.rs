//! Fast, allocation-minimal JSON protocol encoders for ArchRemote WebSockets.

fn escape_json_str(input: &str, out: &mut String) {
    for ch in input.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => {
                use std::fmt::Write;
                let _ = write!(out, "\\u{:04x}", c as u32);
            }
            c => out.push(c),
        }
    }
}

pub fn encode_move(dx: i32, dy: i32) -> String {
    format!(r#"{{"type":"move","dx":{dx},"dy":{dy}}}"#)
}

pub fn encode_mouse(button: &str, action: &str) -> String {
    let mut out = String::with_capacity(48);
    out.push_str(r#"{"type":"mouse","button":""#);
    escape_json_str(button, &mut out);
    out.push_str(r#"","action":""#);
    escape_json_str(action, &mut out);
    out.push_str(r#""}"#);
    out
}

pub fn encode_scroll(dy: i32, dx: i32) -> String {
    format!(r#"{{"type":"scroll","dy":{dy},"dx":{dx}}}"#)
}

pub fn encode_key(key: &str, modifiers: &[&str]) -> String {
    let mut out = String::with_capacity(64);
    out.push_str(r#"{"type":"key","key":""#);
    escape_json_str(key, &mut out);
    out.push_str(r#"","modifiers":["#);
    for (i, m) in modifiers.iter().enumerate() {
        if i > 0 {
            out.push(',');
        }
        out.push('"');
        escape_json_str(m, &mut out);
        out.push('"');
    }
    out.push_str("]}");
    out
}

pub fn encode_key_action(key: &str, action: &str) -> String {
    let mut out = String::with_capacity(56);
    out.push_str(r#"{"type":"key_action","key":""#);
    escape_json_str(key, &mut out);
    out.push_str(r#"","action":""#);
    escape_json_str(action, &mut out);
    out.push_str(r#""}"#);
    out
}

pub fn encode_text(text: &str) -> String {
    let mut out = String::with_capacity(text.len() + 24);
    out.push_str(r#"{"type":"text","text":""#);
    escape_json_str(text, &mut out);
    out.push_str(r#""}"#);
    out
}

pub fn encode_screen_mode(mode: &str) -> String {
    let mut out = String::with_capacity(32);
    out.push_str(r#"{"type":"mode","mode":""#);
    escape_json_str(mode, &mut out);
    out.push_str(r#""}"#);
    out
}

pub fn normalize_server_url(raw: &str) -> String {
    let trimmed = raw.trim().trim_end_matches('/');
    if trimmed.is_empty() {
        return String::new();
    }
    if trimmed.starts_with("https://") || trimmed.starts_with("http://") {
        trimmed.to_string()
    } else {
        format!("https://{trimmed}")
    }
}

pub fn to_ws_url(base_http_url: &str, path: &str) -> String {
    let norm = normalize_server_url(base_http_url);
    if let Some(rest) = norm.strip_prefix("https://") {
        format!("wss://{rest}{path}")
    } else if let Some(rest) = norm.strip_prefix("http://") {
        format!("ws://{rest}{path}")
    } else {
        format!("wss://{norm}{path}")
    }
}
