# Общие функции DeM0nstration (подключается через `source`).
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SERVICE_NAME="dem0nstration.service"
LEGACY_SERVICE="archremote.service"
PORT=8765
USER_SYSTEMD_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user"
UDEV_DST="/etc/udev/rules.d/99-uinput-dem0nstration.rules"
MODLOAD_DST="/etc/modules-load.d/dem0nstration-uinput.conf"
VENV_PY="$PROJECT_DIR/.venv/bin/python"

info() { printf "\033[1;34m[DeM0nstration]\033[0m %s\n" "$*"; }
ok()   { printf "\033[1;32m[OK]\033[0m %s\n" "$*"; }
warn() { printf "\033[1;33m[ВНИМАНИЕ]\033[0m %s\n" "$*"; }
err()  { printf "\033[1;31m[ОШИБКА]\033[0m %s\n" "$*" >&2; exit 1; }
have() { command -v "$1" >/dev/null 2>&1; }

# ---------- Дистрибутив ----------
# DISTRO_FAMILY: arch | debian | fedora | suse | unknown
detect_distro() {
  local id="" like=""
  if [[ -r /etc/os-release ]]; then
    # shellcheck disable=SC1091
    id="$(. /etc/os-release; echo "${ID:-}")"
    like="$(. /etc/os-release; echo "${ID_LIKE:-}")"
  fi
  case " $id $like " in
    *" arch "*|*" manjaro "*|*" endeavouros "*) DISTRO_FAMILY=arch ;;
    *" debian "*|*" ubuntu "*)                  DISTRO_FAMILY=debian ;;
    *" fedora "*|*" rhel "*)                    DISTRO_FAMILY=fedora ;;
    *" suse "*|*" opensuse "*)                  DISTRO_FAMILY=suse ;;
    *)                                          DISTRO_FAMILY=unknown ;;
  esac
  DISTRO_ID="${id:-unknown}"
}

is_wayland() { [[ -n "${WAYLAND_DISPLAY:-}" || "${XDG_SESSION_TYPE:-}" == "wayland" ]]; }

# Пакеты по семействам. Полностью проверено только на Arch; остальные —
# заготовка (имена пакетов могут потребовать уточнения).
distro_packages() {
  local wl=0; is_wayland && wl=1
  case "$DISTRO_FAMILY" in
    arch)
      PKGS=(python python-virtualenv gcc linux-api-headers openssl playerctl libnotify ethtool libpulse gtk3 iproute2 acl curl ffmpeg)
      ((wl)) && PKGS+=(grim wtype wl-clipboard) || PKGS+=(maim xdotool xclip) ;;
    debian)
      PKGS=(python3 python3-venv python3-dev gcc linux-libc-dev openssl playerctl libnotify-bin ethtool pulseaudio-utils libgtk-3-bin iproute2 acl curl ffmpeg)
      ((wl)) && PKGS+=(grim wtype wl-clipboard) || PKGS+=(maim xdotool xclip) ;;
    fedora)
      PKGS=(python3 python3-devel gcc kernel-headers openssl playerctl libnotify ethtool pulseaudio-utils gtk3 iproute acl curl ffmpeg-free)
      ((wl)) && PKGS+=(grim wtype wl-clipboard) || PKGS+=(maim xdotool xclip) ;;
    suse)
      PKGS=(python3 python3-devel gcc linux-glibc-devel openssl playerctl libnotify-tools ethtool pulseaudio-utils gtk3-tools iproute2 acl curl ffmpeg)
      ((wl)) && PKGS+=(grim wtype wl-clipboard) || PKGS+=(maim xdotool xclip) ;;
    *) PKGS=() ;;
  esac
}

install_system_packages() {
  detect_distro; distro_packages
  case "$DISTRO_FAMILY" in
    arch)   sudo pacman -S --needed --noconfirm "${PKGS[@]}" ;;
    debian) sudo apt-get update -qq && sudo apt-get install -y "${PKGS[@]}" ;;
    fedora) sudo dnf install -y "${PKGS[@]}" ;;
    suse)   sudo zypper --non-interactive install "${PKGS[@]}" ;;
    *) warn "Дистрибутив '$DISTRO_ID' не распознан. Установите вручную: python3+venv, openssl, grim/wtype/wl-clipboard (Wayland) или maim/xdotool/xclip (X11), ffmpeg, playerctl, ethtool." ;;
  esac
  if [[ "$DISTRO_FAMILY" != arch && "$DISTRO_FAMILY" != unknown ]]; then
    warn "Поддержка $DISTRO_FAMILY экспериментальная — основной протестированный дистрибутив: Arch Linux."
  fi
}

# ---------- Сеть ----------
# Заполняет: NET_IFACE LAN_IP MAC_ADDR BCAST_IP (физический интерфейс, не VPN)
detect_network() {
  NET_IFACE=""; LAN_IP=""; MAC_ADDR=""; BCAST_IP="255.255.255.255"
  local dev cand
  for dev in /sys/class/net/*/device; do
    [[ -e "$dev" ]] || continue
    cand="$(basename "$(dirname "$dev")")"
    if ip -4 addr show "$cand" 2>/dev/null | grep -q "inet "; then
      NET_IFACE="$cand"
      [[ -d "/sys/class/net/$cand/wireless" ]] || break
    fi
  done
  [[ -n "$NET_IFACE" ]] || NET_IFACE="$(ip -4 route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="dev") print $(i+1)}' | head -n1 || true)"
  [[ -n "$NET_IFACE" ]] || return 0
  LAN_IP="$(ip -4 -o addr show "$NET_IFACE" | awk '{split($4,a,"/"); print a[1]}' | head -n1)"
  MAC_ADDR="$(tr '[:lower:]' '[:upper:]' < "/sys/class/net/$NET_IFACE/address" 2>/dev/null || true)"
  BCAST_IP="$(ip -4 addr show "$NET_IFACE" | awk '/brd/{for(i=1;i<=NF;i++) if($i=="brd") print $(i+1)}' | head -n1)"
  BCAST_IP="${BCAST_IP:-255.255.255.255}"
}

# WAN-адрес (Tailscale Funnel). WAN_FORCE=1 — Funnel только что включён установщиком.
wan_url() {
  have tailscale || return 0
  if [[ "${WAN_FORCE:-0}" != 1 ]]; then
    local fs; fs="$(tailscale funnel status 2>/dev/null || sudo -n tailscale funnel status 2>/dev/null || true)"
    [[ "$fs" == *"Funnel on"* ]] || return 0
  fi
  local host
  host="$(tailscale status --json 2>/dev/null | python3 -c "import sys,json; print(json.load(sys.stdin).get('Self',{}).get('DNSName','').rstrip('.'))" 2>/dev/null || true)"
  [[ -n "$host" ]] && echo "https://$host"
}

print_connection_info() {
  detect_network
  local wan; wan="$(wan_url)"
  local host; host="$(hostname)"
  local uri="dem0://connect?name=${host}&lan=https://${LAN_IP:-127.0.0.1}:${PORT}&wan=${wan}&mac=${MAC_ADDR}&bcast=${BCAST_IP}&wol_port=9"
  echo "================================================================"
  echo "  Имя ПК:          $host"
  echo "  Локальная (LAN): https://${LAN_IP:-127.0.0.1}:${PORT}"
  [[ -n "$wan" ]] && echo "  Внешняя (WAN):   $wan"
  [[ -n "$MAC_ADDR" ]] && echo "  MAC (для WOL):   $MAC_ADDR   broadcast: $BCAST_IP"
  echo ""
  echo "  Строка быстрого импорта для приложения:"
  echo "  $uri"
  echo "================================================================"
  have qrencode && qrencode -t ANSIUTF8 "$uri" || true
}

# ---------- Служба ----------
service_install() {
  mkdir -p "$USER_SYSTEMD_DIR"
  # миграция со старого имени службы
  if [[ -f "$USER_SYSTEMD_DIR/$LEGACY_SERVICE" ]]; then
    systemctl --user disable --now "$LEGACY_SERVICE" >/dev/null 2>&1 || true
    rm -f "$USER_SYSTEMD_DIR/$LEGACY_SERVICE"
  fi
  sed "s|@PROJECT_DIR@|$PROJECT_DIR|g" "$PROJECT_DIR/packaging/$SERVICE_NAME" > "$USER_SYSTEMD_DIR/$SERVICE_NAME"
  systemctl --user daemon-reload
}

ensure_config() {
  [[ -f "$PROJECT_DIR/config.yaml" ]] && return 0
  cp "$PROJECT_DIR/config.example.yaml" "$PROJECT_DIR/config.yaml"
  chmod 600 "$PROJECT_DIR/config.yaml"
}

ensure_venv() {
  [[ -d "$PROJECT_DIR/.venv" ]] || python3 -m venv "$PROJECT_DIR/.venv"
  "$VENV_PY" -m pip install --quiet --upgrade pip
  "$VENV_PY" -m pip install --quiet -r "$PROJECT_DIR/requirements.txt"
}
