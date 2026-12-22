#!/usr/bin/env bash
set -euo pipefail

# CPU usage (200ms sample from /proc/stat)
read -r _ u1 n1 s1 i1 w1 q1 sq1 _ < /proc/stat
t1=$((u1 + n1 + s1 + i1 + w1 + q1 + sq1))
id1=$((i1 + w1))
sleep 0.2
read -r _ u2 n2 s2 i2 w2 q2 sq2 _ < /proc/stat
t2=$((u2 + n2 + s2 + i2 + w2 + q2 + sq2))
id2=$((i2 + w2))
dt=$((t2 - t1))
did=$((id2 - id1))
CPU_PCT=$(( dt > 0 ? (100 * (dt - did)) / dt : 0 ))

# Temperatures from hwmon
CPU_TEMP="—"
GPU_TEMP="—"
NVME_TEMP=""
for h in /sys/class/hwmon/hwmon*; do
  [[ -r "$h/name" && -r "$h/temp1_input" ]] || continue
  name="$(cat "$h/name")"
  raw="$(cat "$h/temp1_input")"
  deg="$((raw / 1000))°C"
  case "$name" in
    coretemp|k10temp|zenpower|cpu_thermal|acpitz) [[ "$CPU_TEMP" == "—" ]] && CPU_TEMP="$deg" ;;
    amdgpu|nouveau|radeon) GPU_TEMP="$deg" ;;
    nvme) NVME_TEMP="$deg" ;;
  esac
done

# GPU usage & VRAM (AMD sysfs or NVIDIA nvidia-smi)
GPU_LINE="GPU:  не обнаружена"
for card in /sys/class/drm/card*/device; do
  if [[ -r "$card/gpu_busy_percent" ]]; then
    g_pct="$(cat "$card/gpu_busy_percent")"
    vram_str=""
    if [[ -r "$card/mem_info_vram_used" && -r "$card/mem_info_vram_total" ]]; then
      vu="$(cat "$card/mem_info_vram_used")"
      vt="$(cat "$card/mem_info_vram_total")"
      vram_str="$(awk -v u="$vu" -v t="$vt" 'BEGIN { printf " | VRAM: %.1f / %.1f GiB", u/1073741824, t/1073741824 }')"
    fi
    GPU_LINE="GPU:  ${g_pct}% | Темп: ${GPU_TEMP}${vram_str}"
    break
  fi
done
if [[ "$GPU_LINE" == "GPU:  не обнаружена" ]] && command -v nvidia-smi >/dev/null 2>&1; then
  nv="$(nvidia-smi --query-gpu=utilization.gpu,temperature.gpu,memory.used,memory.total --format=csv,noheader,nounits | head -n1 || true)"
  if [[ -n "$nv" ]]; then
    IFS=',' read -r g_pct g_t mu mt <<< "$nv"
    GPU_LINE="GPU:  ${g_pct// /}% | Темп: ${g_t// /}°C | VRAM: ${mu// /} / ${mt// /} MiB"
  fi
fi

RAM_LINE="$(free -m | awk '/Mem:/ { printf "RAM:  %.1f / %.1f GiB (%d%%)", $3/1024, $2/1024, ($3*100)/$2 }')"
DISK_LINE="$(df -h / | awk 'NR==2 { printf "Disk: %s / %s (%s)", $3, $2, $5 }')"

echo "Uptime: $(uptime -p)"
echo "CPU:  ${CPU_PCT}% | Темп: ${CPU_TEMP} | Load: $(awk '{print $1}' /proc/loadavg)"
echo "$GPU_LINE"
echo "$RAM_LINE"
if [[ -n "$NVME_TEMP" ]]; then
  echo "${DISK_LINE} | NVMe: ${NVME_TEMP}"
else
  echo "$DISK_LINE"
fi
