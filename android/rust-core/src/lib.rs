pub mod engine;
pub mod jni_bridge;
pub mod protocol;
pub mod wol;

#[cfg(test)]
mod tests {
    use super::engine::{StreamTelemetry, TouchpadEngine};
    use super::protocol::*;

    #[test]
    fn touchpad_accumulates_subpixel_deltas() {
        let mut tp = TouchpadEngine::new(1.0);
        // Very small movements accumulate until they cross 1 pixel
        let (x1, y1) = tp.process_delta(0.4, 0.0);
        assert_eq!((x1, y1), (0, 0));
        let (x2, y2) = tp.process_delta(0.7, 0.0);
        assert!(x2 >= 1 && y2 == 0);
    }

    #[test]
    fn protocol_escapes_special_chars() {
        let txt = encode_text("Привет \"Arch\"\n");
        assert_eq!(txt, r#"{"type":"text","text":"Привет \"Arch\"\n"}"#);

        let key = encode_key("c", &["Ctrl", "Shift"]);
        assert_eq!(key, r#"{"type":"key","key":"c","modifiers":["Ctrl","Shift"]}"#);
    }

    #[test]
    fn url_normalization_works() {
        assert_eq!(normalize_server_url("arch.ts.net/"), "https://arch.ts.net");
        assert_eq!(to_ws_url("arch.ts.net", "/ws/screen"), "wss://arch.ts.net/ws/screen");
        assert_eq!(to_ws_url("http://192.168.1.5:8765", "/ws/input"), "ws://192.168.1.5:8765/ws/input");
    }

    #[test]
    fn telemetry_tracks_fps_and_kbps() {
        let mut tel = StreamTelemetry::new();
        assert_eq!(tel.record_frame(1000, 10 * 1024), (1, 10));
        assert_eq!(tel.record_frame(1500, 20 * 1024), (2, 30));
        // Frame at 1000ms falls outside 1s window at 2200ms
        assert_eq!(tel.record_frame(2200, 15 * 1024), (2, 35));
    }

    #[test]
    fn wol_magic_packet_is_valid() {
        let pkt = super::wol::build_magic_packet("AA:BB:CC:DD:EE:FF").unwrap();
        assert_eq!(pkt.len(), 102);
        assert_eq!(&pkt[0..6], &[0xFF; 6]);
        assert_eq!(&pkt[6..12], &[0xAA, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF]);
        assert_eq!(&pkt[96..102], &[0xAA, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF]);
        assert!(super::wol::build_magic_packet("invalid").is_err());
    }
}
