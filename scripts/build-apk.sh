#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_DIR="$PROJECT_DIR/android"
RUST_DIR="$ANDROID_DIR/rust-core"
JNILIBS_DIR="$ANDROID_DIR/app/src/main/jniLibs"

info() { printf "\033[1;34m[DeM0nstration APK]\033[0m %s\n" "$*"; }
ok()   { printf "\033[1;32m[OK]\033[0m %s\n" "$*"; }
warn() { printf "\033[1;33m[ВНИМАНИЕ]\033[0m %s\n" "$*"; }
err()  { printf "\033[1;31m[ОШИБКА]\033[0m %s\n" "$*" >&2; exit 1; }

# --- Автопоиск ANDROID_HOME ---
if [[ -z "${ANDROID_HOME:-}" ]]; then
  for candidate in "$HOME/Android/Sdk" "/opt/android-sdk"; do
    if [[ -d "$candidate" ]]; then
      export ANDROID_HOME="$candidate"
      break
    fi
  done
fi

# --- Автопоиск ANDROID_NDK_HOME ---
if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  if [[ -d "/opt/android-ndk" ]]; then
    export ANDROID_NDK_HOME="/opt/android-ndk"
  elif [[ -n "${ANDROID_HOME:-}" && -d "$ANDROID_HOME/ndk" ]]; then
    latest_ndk="$(ls -1 "$ANDROID_HOME/ndk" 2>/dev/null | sort -V | tail -n1 || true)"
    if [[ -n "$latest_ndk" ]]; then
      export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$latest_ndk"
    fi
  elif [[ -n "${ANDROID_HOME:-}" && -d "$ANDROID_HOME/ndk-bundle" ]]; then
    export ANDROID_NDK_HOME="$ANDROID_HOME/ndk-bundle"
  fi
fi

# --- Автоустановка зависимостей сборки по флагу --setup ---
if [[ "${1:-}" == "--setup" ]]; then
  info "Установка инструментов сборки Android APK + Rust NDK для Arch Linux..."
  sudo pacman -S --needed gradle
  if command -v yay >/dev/null 2>&1; then
    yay -S --needed android-sdk android-sdk-cmdline-tools-latest android-sdk-build-tools android-sdk-platform-tools android-ndk
  elif command -v paru >/dev/null 2>&1; then
    paru -S --needed android-sdk android-sdk-cmdline-tools-latest android-sdk-build-tools android-sdk-platform-tools android-ndk
  else
    err "Не найден yay или paru. Установите android-sdk и android-ndk из AUR вручную."
  fi
  if command -v rustup >/dev/null 2>&1; then
    rustup target add aarch64-linux-android armv7-linux-androideabi
  fi
  ok "Зависимости установлены! Запустите скрипт снова без флагов: $0"
  exit 0
fi

# 1. Сборка нативного Rust-ядра (если есть и cargo-ndk, и ANDROID_NDK_HOME)
if command -v cargo-ndk >/dev/null 2>&1 && [[ -n "${ANDROID_NDK_HOME:-}" ]]; then
  info "Сборка Rust-ядра (libarchremote_core.so) с NDK: $ANDROID_NDK_HOME"
  if command -v rustup >/dev/null 2>&1; then
    rustup target add aarch64-linux-android armv7-linux-androideabi >/dev/null 2>&1 || true
  fi
  mkdir -p "$JNILIBS_DIR"
  (cd "$RUST_DIR" && cargo ndk -t arm64-v8a -t armeabi-v7a -o "$JNILIBS_DIR" build --release --features android)
  ok "Rust-ядро скомпилировано в $JNILIBS_DIR"
else
  warn "Android NDK не найден (ANDROID_NDK_HOME не задан) — Rust .so пропущен (будет использован встроенный Kotlin-фоллбек)."
  warn "Чтобы установить SDK + NDK + Gradle автоматически, выполните: $0 --setup"
fi

# 2. Проверка Android SDK и Gradle
if [[ -z "${ANDROID_HOME:-}" ]]; then
  err "Android SDK не найден. Выполните '$0 --setup' (автоустановка через pacman/yay) или откройте папку $ANDROID_DIR в Android Studio."
fi

cd "$ANDROID_DIR"
if [[ -x "./gradlew" ]]; then
  ./gradlew assembleRelease
elif command -v gradle >/dev/null 2>&1; then
  gradle assembleRelease
else
  err "Gradle не найден. Выполните '$0 --setup' или 'sudo pacman -S gradle'."
fi

APK_PATH="$ANDROID_DIR/app/build/outputs/apk/release/app-release.apk"
APP_VERSION="$(grep -oP 'versionName\s*=\s*"\K[^"]+' "$ANDROID_DIR/app/build.gradle.kts" | head -n1)"
FINAL_APK="$PROJECT_DIR/DeM0nstration-v${APP_VERSION}.apk"
rm -f "$PROJECT_DIR"/DeM0nstration*.apk
cp "$APK_PATH" "$FINAL_APK"
ok "APK собран: $FINAL_APK"
