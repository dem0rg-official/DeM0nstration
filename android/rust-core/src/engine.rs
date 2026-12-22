//! Native Rust touchpad acceleration/subpixel coalescer and stream telemetry.

use std::collections::VecDeque;

/// Smooth KDE Connect / libinput-inspired pointer accumulator with sub-pixel precision.
pub struct TouchpadEngine {
    rem_x: f32,
    rem_y: f32,
    sensitivity: f32,
    accel_enabled: bool,
}

impl TouchpadEngine {
    pub fn new(sensitivity: f32) -> Self {
        Self {
            rem_x: 0.0,
            rem_y: 0.0,
            sensitivity: sensitivity.clamp(0.3, 4.0),
            accel_enabled: true,
        }
    }

    pub fn set_sensitivity(&mut self, sensitivity: f32) {
        self.sensitivity = sensitivity.clamp(0.3, 4.0);
    }

    pub fn reset(&mut self) {
        self.rem_x = 0.0;
        self.rem_y = 0.0;
    }

    /// Processes a raw touch delta (in screen pixels) and returns integer HID cursor movement.
    pub fn process_delta(&mut self, raw_dx: f32, raw_dy: f32) -> (i32, i32) {
        let speed = (raw_dx * raw_dx + raw_dy * raw_dy).sqrt();
        let accel = if self.accel_enabled {
            // Gentle curve: precise at low speed, fast flick across large monitors
            1.0 + (speed / 28.0).min(1.6)
        } else {
            1.0
        };

        let scaled_x = raw_dx * self.sensitivity * accel + self.rem_x;
        let scaled_y = raw_dy * self.sensitivity * accel + self.rem_y;

        let ix = scaled_x.trunc() as i32;
        let iy = scaled_y.trunc() as i32;

        self.rem_x = scaled_x - (ix as f32);
        self.rem_y = scaled_y - (iy as f32);

        (ix, iy)
    }
}

/// Sliding 1-second window for screen stream FPS and bandwidth (KB/s).
pub struct StreamTelemetry {
    samples: VecDeque<(u64, usize)>,
}

impl StreamTelemetry {
    pub fn new() -> Self {
        Self {
            samples: VecDeque::with_capacity(64),
        }
    }

    pub fn record_frame(&mut self, timestamp_ms: u64, byte_len: usize) -> (u32, u32) {
        self.samples.push_back((timestamp_ms, byte_len));
        let cutoff = timestamp_ms.saturating_sub(1000);
        while let Some(&(ts, _)) = self.samples.front() {
            if ts < cutoff {
                self.samples.pop_front();
            } else {
                break;
            }
        }
        let fps = self.samples.len() as u32;
        let total_bytes: usize = self.samples.iter().map(|&(_, b)| b).sum();
        let kbps = (total_bytes / 1024) as u32;
        (fps, kbps)
    }
}

impl Default for StreamTelemetry {
    fn default() -> Self {
        Self::new()
    }
}
