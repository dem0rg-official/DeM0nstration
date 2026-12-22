//! JNI bridge exposing RustCore to Android Kotlin/Jetpack Compose (`com.archremote.app.RustCore`).

#![cfg(feature = "android")]

use std::sync::Mutex;

use jni::objects::{JClass, JString};
use jni::sys::{jbyteArray, jfloat, jint, jlong, jstring};
use jni::JNIEnv;

use crate::engine::{StreamTelemetry, TouchpadEngine};
use crate::protocol;
use crate::wol;

struct NativeHandle {
    touchpad: Mutex<TouchpadEngine>,
    telemetry: Mutex<StreamTelemetry>,
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeCreate(
    _env: JNIEnv,
    _class: JClass,
    sensitivity: jfloat,
) -> jlong {
    let handle = Box::new(NativeHandle {
        touchpad: Mutex::new(TouchpadEngine::new(sensitivity)),
        telemetry: Mutex::new(StreamTelemetry::new()),
    });
    Box::into_raw(handle) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeDestroy(
    _env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) {
    if ptr != 0 {
        unsafe {
            let _ = Box::from_raw(ptr as *mut NativeHandle);
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeSetSensitivity(
    _env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    sensitivity: jfloat,
) {
    if ptr == 0 {
        return;
    }
    let handle = unsafe { &*(ptr as *const NativeHandle) };
    if let Ok(mut tp) = handle.touchpad.lock() {
        tp.set_sensitivity(sensitivity);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeProcessTouchDelta(
    env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    dx: jfloat,
    dy: jfloat,
) -> jstring {
    if ptr == 0 {
        return env.new_string("").map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut());
    }
    let handle = unsafe { &*(ptr as *const NativeHandle) };
    let (ix, iy) = handle
        .touchpad
        .lock()
        .map(|mut tp| tp.process_delta(dx, dy))
        .unwrap_or((0, 0));

    let payload = if ix == 0 && iy == 0 {
        String::new()
    } else {
        protocol::encode_move(ix, iy)
    };
    env.new_string(payload)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeEncodeMouse(
    mut env: JNIEnv,
    _class: JClass,
    button: JString,
    action: JString,
) -> jstring {
    let b: String = env.get_string(&button).map(Into::into).unwrap_or_default();
    let a: String = env.get_string(&action).map(Into::into).unwrap_or_default();
    let out = protocol::encode_mouse(&b, &a);
    env.new_string(out).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeEncodeScroll(
    env: JNIEnv,
    _class: JClass,
    dy: jint,
    dx: jint,
) -> jstring {
    let out = protocol::encode_scroll(dy, dx);
    env.new_string(out).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeEncodeKey(
    mut env: JNIEnv,
    _class: JClass,
    key: JString,
    mods_csv: JString,
) -> jstring {
    let k: String = env.get_string(&key).map(Into::into).unwrap_or_default();
    let m_raw: String = env.get_string(&mods_csv).map(Into::into).unwrap_or_default();
    let mods: Vec<&str> = m_raw.split(',').filter(|s| !s.is_empty()).collect();
    let out = protocol::encode_key(&k, &mods);
    env.new_string(out).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeEncodeKeyAction(
    mut env: JNIEnv,
    _class: JClass,
    key: JString,
    action: JString,
) -> jstring {
    let k: String = env.get_string(&key).map(Into::into).unwrap_or_default();
    let a: String = env.get_string(&action).map(Into::into).unwrap_or_default();
    let out = protocol::encode_key_action(&k, &a);
    env.new_string(out).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeEncodeText(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
) -> jstring {
    let t: String = env.get_string(&text).map(Into::into).unwrap_or_default();
    let out = protocol::encode_text(&t);
    env.new_string(out).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeRecordFrame(
    env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    timestamp_ms: jlong,
    byte_len: jint,
) -> jstring {
    if ptr == 0 {
        return env.new_string("0 FPS • 0 KB/s").map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut());
    }
    let handle = unsafe { &*(ptr as *const NativeHandle) };
    let (fps, kbps) = handle
        .telemetry
        .lock()
        .map(|mut t| t.record_frame(timestamp_ms.max(0) as u64, byte_len.max(0) as usize))
        .unwrap_or((0, 0));
    let label = format!("{fps} FPS • {kbps} KB/s");
    env.new_string(label).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_archremote_app_RustCore_nativeBuildWolPacket(
    mut env: JNIEnv,
    _class: JClass,
    mac: JString,
) -> jbyteArray {
    let mac_str: String = env.get_string(&mac).map(Into::into).unwrap_or_default();
    match wol::build_magic_packet(&mac_str) {
        Ok(pkt) => env
            .byte_array_from_slice(&pkt)
            .map(|a| a.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(_) => env
            .byte_array_from_slice(&[])
            .map(|a| a.into_raw())
            .unwrap_or(std::ptr::null_mut()),
    }
}
