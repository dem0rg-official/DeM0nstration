(() => {
  "use strict";

  const state = {
    activeTab: "screen",
    streamMode: "lan",
    streamPaused: false,
    screenWs: null,
    inputWs: null,
    termWs: null,
    logsWs: null,
    logsPaused: false,
    term: null,
    fitAddon: null,
    activeMods: new Set(),
    sensitivity: 1.5,
    pendingSudoAction: null,
    lastFrameUrl: null,
    frameCount: 0,
    bytesAccum: 0,
  };

  const $ = (id) => document.getElementById(id);

  function wsUrl(path) {
    const proto = location.protocol === "https:" ? "wss:" : "ws:";
    return `${proto}//${location.host}${path}`;
  }

  // --- Service Worker ---
  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("/sw.js").catch(() => {});
  }

  // --- Auth & Bootstrap ---
  async function checkAuth() {
    try {
      const res = await fetch("/api/auth/status");
      const info = await res.json();
      $("login-host").textContent = `${info.hostname} (${info.session_type})`;
      $("host-title").textContent = info.hostname || "DeM0nstration";
      $("backend-meta").textContent = `${info.session_type} • screen:${info.screen_backend} • input:${info.input_backend}`;

      if (info.authenticated) {
        showApp();
      } else {
        showLogin(!info.password_configured ? "Пароль сервера не настроен. Выполните ./dem0 password" : "");
      }
    } catch {
      showLogin("Не удалось подключиться к серверу.");
    }
  }

  function showLogin(errMsg = "") {
    $("app-shell").classList.add("hidden");
    $("login-view").classList.remove("hidden");
    if (errMsg) {
      $("login-error").textContent = errMsg;
      $("login-error").classList.remove("hidden");
    } else {
      $("login-error").classList.add("hidden");
    }
    $("login-password").focus();
  }

  function showApp() {
    $("login-view").classList.add("hidden");
    $("app-shell").classList.remove("hidden");
    const params = new URLSearchParams(location.search);
    if (params.get("embed") === "terminal") {
      document.querySelector(".topbar")?.classList.add("hidden");
      document.querySelector(".bottom-nav")?.classList.add("hidden");
      switchTab("terminal");
      return;
    }
    connectInputWs();
    connectScreenWs();
    loadActions();
  }

  $("login-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const password = $("login-password").value;
    $("login-error").classList.add("hidden");
    try {
      const res = await fetch("/api/auth/login", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ password }),
      });
      if (!res.ok) {
        const data = await res.json().catch(() => ({}));
        $("login-error").textContent = data.detail || "Ошибка входа";
        $("login-error").classList.remove("hidden");
        return;
      }
      $("login-password").value = "";
      showApp();
    } catch {
      $("login-error").textContent = "Ошибка сети";
      $("login-error").classList.remove("hidden");
    }
  });

  $("logout-btn").addEventListener("click", async () => {
    await fetch("/api/auth/logout", { method: "POST" });
    closeAllSockets();
    showLogin();
  });

  function closeAllSockets() {
    [state.screenWs, state.inputWs, state.termWs, state.logsWs].forEach((ws) => {
      if (ws && ws.readyState < 2) ws.close();
    });
    state.screenWs = state.inputWs = state.termWs = state.logsWs = null;
  }

  // --- Tabs ---
  document.querySelectorAll(".nav-btn").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  function switchTab(tab) {
    state.activeTab = tab;
    document.querySelectorAll(".nav-btn").forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));
    document.querySelectorAll(".tab-pane").forEach((p) => p.classList.toggle("active", p.id === `tab-${tab}`));

    // Pause screen stream when leaving screen tab to save battery & traffic
    if (state.screenWs && state.screenWs.readyState === WebSocket.OPEN) {
      state.screenWs.send(JSON.stringify({ type: "pause", paused: tab !== "screen" || state.streamPaused }));
    }

    if (tab === "terminal") {
      initTerminal();
      setTimeout(() => {
        if (state.fitAddon) state.fitAddon.fit();
        sendTermResize();
      }, 60);
    } else if (tab === "logs" && !state.logsWs) {
      connectLogsWs();
    } else if (tab === "actions") {
      loadActions();
    }
  }

  // --- Screen Stream ---
  function connectScreenWs() {
    if (state.screenWs && state.screenWs.readyState < 2) state.screenWs.close();
    const ws = new WebSocket(wsUrl(`/ws/screen?mode=${state.streamMode}`));
    ws.binaryType = "blob";
    state.screenWs = ws;

    ws.onopen = () => {
      $("screen-status").classList.add("hidden");
      ws.send(JSON.stringify({ type: "pause", paused: state.activeTab !== "screen" || state.streamPaused }));
    };

    ws.onmessage = (ev) => {
      if (typeof ev.data === "string") {
        const msg = JSON.parse(ev.data);
        if (msg.type === "error") {
          $("screen-status").textContent = msg.message;
          $("screen-status").classList.remove("hidden");
        }
        return;
      }
      state.frameCount++;
      state.bytesAccum += ev.data.size;
      const nextUrl = URL.createObjectURL(ev.data);
      const img = $("screen-img");
      img.onload = () => {
        if (state.lastFrameUrl) URL.revokeObjectURL(state.lastFrameUrl);
        state.lastFrameUrl = nextUrl;
      };
      img.src = nextUrl;
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({ type: "ack" }));
      }
    };

    ws.onclose = (ev) => {
      if (ev.code === 4401) {
        showLogin("Сессия истекла");
        return;
      }
      $("screen-status").textContent = "Переподключение...";
      $("screen-status").classList.remove("hidden");
      setTimeout(() => {
        if (!$("app-shell").classList.contains("hidden")) connectScreenWs();
      }, 2000);
    };
  }

  setInterval(() => {
    const kbps = Math.round(state.bytesAccum / 1024);
    $("stream-stats").textContent = `${state.frameCount} FPS • ${kbps} KB/s`;
    state.frameCount = 0;
    state.bytesAccum = 0;
  }, 1000);

  document.querySelectorAll(".seg-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.streamMode = btn.dataset.mode;
      document.querySelectorAll(".seg-btn").forEach((b) => b.classList.toggle("active", b === btn));
      if (state.screenWs && state.screenWs.readyState === WebSocket.OPEN) {
        state.screenWs.send(JSON.stringify({ type: "mode", mode: state.streamMode }));
      }
    });
  });

  $("stream-pause-btn").addEventListener("click", () => {
    state.streamPaused = !state.streamPaused;
    $("stream-pause-btn").textContent = state.streamPaused ? "Продолжить" : "Пауза";
    if (state.screenWs && state.screenWs.readyState === WebSocket.OPEN) {
      state.screenWs.send(JSON.stringify({ type: "pause", paused: state.streamPaused }));
    }
  });

  $("stream-fs-btn").addEventListener("click", () => {
    const stage = $("screen-stage");
    if (!document.fullscreenElement) {
      stage.requestFullscreen?.().catch(() => {});
    } else {
      document.exitFullscreen?.();
    }
  });

  // --- Input (Touchpad & Virtual Keyboard) ---
  function connectInputWs() {
    if (state.inputWs && state.inputWs.readyState < 2) return;
    const ws = new WebSocket(wsUrl("/ws/input"));
    state.inputWs = ws;
    ws.onclose = (ev) => {
      if (ev.code === 4401) return;
      state.inputWs = null;
      setTimeout(() => {
        if (!$("app-shell").classList.contains("hidden")) connectInputWs();
      }, 2000);
    };
  }

  function sendInput(payload) {
    if (state.inputWs && state.inputWs.readyState === WebSocket.OPEN) {
      state.inputWs.send(JSON.stringify(payload));
    }
  }

  $("sensitivity-slider").addEventListener("input", (e) => {
    state.sensitivity = parseFloat(e.target.value);
    $("sensitivity-val").textContent = `${state.sensitivity.toFixed(1)}x`;
  });

  function bindTouchpad(el) {
    let lastX = 0;
    let lastY = 0;
    let startX = 0;
    let startY = 0;
    let startTime = 0;
    let maxTouches = 0;
    let moved = false;
    let longPressTimer = null;
    let longPressFired = false;
    let scrollAcc = 0;

    el.addEventListener("touchstart", (e) => {
      e.preventDefault();
      clearTimeout(longPressTimer);
      longPressFired = false;
      maxTouches = Math.max(maxTouches, e.touches.length);

      if (e.touches.length === 1) {
        const t = e.touches[0];
        lastX = startX = t.clientX;
        lastY = startY = t.clientY;
        startTime = Date.now();
        moved = false;
        longPressTimer = setTimeout(() => {
          if (!moved && maxTouches === 1) {
            longPressFired = true;
            sendInput({ type: "mouse", button: "right", action: "click" });
            navigator.vibrate?.(35);
          }
        }, 500);
      } else if (e.touches.length === 2) {
        lastY = (e.touches[0].clientY + e.touches[1].clientY) / 2;
        startTime = Date.now();
        moved = false;
      }
    }, { passive: false });

    el.addEventListener("touchmove", (e) => {
      e.preventDefault();
      if (e.touches.length === 1 && maxTouches === 1) {
        const t = e.touches[0];
        const dx = (t.clientX - lastX) * state.sensitivity;
        const dy = (t.clientY - lastY) * state.sensitivity;
        lastX = t.clientX;
        lastY = t.clientY;
        if (Math.hypot(t.clientX - startX, t.clientY - startY) > 6) {
          moved = true;
          clearTimeout(longPressTimer);
        }
        const idx = Math.round(dx);
        const idy = Math.round(dy);
        if (idx || idy) sendInput({ type: "move", dx: idx, dy: idy });
      } else if (e.touches.length === 2) {
        clearTimeout(longPressTimer);
        const avgY = (e.touches[0].clientY + e.touches[1].clientY) / 2;
        const dy = avgY - lastY;
        lastY = avgY;
        if (Math.abs(dy) > 2) moved = true;
        scrollAcc += dy;
        if (Math.abs(scrollAcc) >= 18) {
          const step = scrollAcc > 0 ? 1 : -1;
          scrollAcc = 0;
          sendInput({ type: "scroll", dy: step });
        }
      }
    }, { passive: false });

    el.addEventListener("touchend", (e) => {
      e.preventDefault();
      clearTimeout(longPressTimer);
      if (e.touches.length === 0) {
        const dt = Date.now() - startTime;
        if (!moved && !longPressFired && dt < 280) {
          if (maxTouches === 1) {
            sendInput({ type: "mouse", button: "left", action: "click" });
          } else if (maxTouches === 2) {
            sendInput({ type: "mouse", button: "right", action: "click" });
          }
        }
        maxTouches = 0;
        scrollAcc = 0;
      }
    }, { passive: false });
  }

  bindTouchpad($("main-touchpad"));
  bindTouchpad($("mini-touchpad"));

  document.querySelectorAll("[data-mouse]").forEach((btn) => {
    btn.addEventListener("click", () => {
      sendInput({ type: "mouse", button: btn.dataset.mouse, action: "click" });
    });
  });

  document.querySelectorAll(".key.mod").forEach((btn) => {
    btn.addEventListener("click", () => {
      const mod = btn.dataset.mod;
      if (state.activeMods.has(mod)) {
        state.activeMods.delete(mod);
        btn.classList.remove("active");
      } else {
        state.activeMods.add(mod);
        btn.classList.add("active");
      }
    });
  });

  document.querySelectorAll(".key[data-key]").forEach((btn) => {
    btn.addEventListener("click", () => {
      sendInput({
        type: "key",
        key: btn.dataset.key,
        modifiers: Array.from(state.activeMods),
      });
      // Release sticky modifiers after combo
      if (state.activeMods.size > 0) {
        state.activeMods.clear();
        document.querySelectorAll(".key.mod").forEach((m) => m.classList.remove("active"));
      }
    });
  });

  function sendTypedText() {
    const input = $("text-input");
    const text = input.value;
    if (!text) return;
    if (state.activeMods.size > 0 && text.length === 1) {
      sendInput({ type: "key", key: text, modifiers: Array.from(state.activeMods) });
      state.activeMods.clear();
      document.querySelectorAll(".key.mod").forEach((m) => m.classList.remove("active"));
    } else {
      sendInput({ type: "text", text });
    }
    input.value = "";
  }

  $("text-send-btn").addEventListener("click", sendTypedText);
  $("text-input").addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      e.preventDefault();
      sendTypedText();
    }
  });

  // --- Terminal (xterm.js + PTY) ---
  function initTerminal() {
    if (!state.term && window.Terminal) {
      state.term = new window.Terminal({
        cursorBlink: true,
        fontSize: 13,
        fontFamily: '"JetBrains Mono", "Fira Code", monospace',
        theme: {
          background: "#090c10",
          foreground: "#e6edf3",
          cursor: "#1793d1",
          selectionBackground: "rgba(23, 147, 209, 0.35)",
        },
      });
      if (window.FitAddon?.FitAddon) {
        state.fitAddon = new window.FitAddon.FitAddon();
        state.term.loadAddon(state.fitAddon);
      }
      state.term.open($("terminal-container"));
      state.fitAddon?.fit();
      state.term.onData((data) => {
        if (state.termWs && state.termWs.readyState === WebSocket.OPEN) {
          state.termWs.send(JSON.stringify({ type: "input", data }));
        }
      });
      window.addEventListener("resize", () => {
        if (state.activeTab === "terminal" && state.fitAddon) {
          state.fitAddon.fit();
          sendTermResize();
        }
      });
    }
    if (!state.termWs || state.termWs.readyState >= 2) {
      connectTerminalWs();
    }
  }

  function connectTerminalWs() {
    if (!state.term) return;
    if (state.termWs && state.termWs.readyState < 2) state.termWs.close();
    const cols = state.term.cols || 80;
    const rows = state.term.rows || 24;
    const ws = new WebSocket(wsUrl(`/ws/terminal?cols=${cols}&rows=${rows}`));
    state.termWs = ws;

    ws.onmessage = (ev) => state.term.write(ev.data);
    ws.onclose = () => {
      state.term.write("\r\n\x1b[33m[Сессия терминала завершена. Нажмите ↻ для переподключения]\x1b[0m\r\n");
    };
  }

  function sendTermResize() {
    if (state.term && state.termWs && state.termWs.readyState === WebSocket.OPEN) {
      state.termWs.send(JSON.stringify({ type: "resize", cols: state.term.cols, rows: state.term.rows }));
    }
  }

  document.querySelectorAll("[data-term]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const seq = btn.dataset.term
        .replace(/\\x1b/g, "\x1b")
        .replace(/\\x03/g, "\x03")
        .replace(/\\x04/g, "\x04")
        .replace(/\\x1a/g, "\x1a")
        .replace(/\\x0c/g, "\x0c")
        .replace(/\\t/g, "\t");
      if (state.termWs && state.termWs.readyState === WebSocket.OPEN) {
        state.termWs.send(JSON.stringify({ type: "input", data: seq }));
      }
      state.term?.focus();
    });
  });

  $("term-reconnect-btn").addEventListener("click", () => {
    state.term?.reset();
    connectTerminalWs();
  });

  // --- Logs (journalctl -f) ---
  function connectLogsWs() {
    if (state.logsWs && state.logsWs.readyState < 2) state.logsWs.close();
    const params = new URLSearchParams({
      scope: $("logs-scope").value,
      priority: $("logs-priority").value,
      unit: $("logs-unit").value.trim(),
    });
    const out = $("logs-output");
    out.textContent = "Подключение к journalctl...\n";

    const ws = new WebSocket(wsUrl(`/ws/logs?${params.toString()}`));
    state.logsWs = ws;
    let firstLine = true;

    ws.onmessage = (ev) => {
      if (state.logsPaused) return;
      if (firstLine) {
        out.textContent = "";
        firstLine = false;
      }
      out.textContent += ev.data + "\n";
      if (out.textContent.length > 120000) {
        out.textContent = out.textContent.slice(-90000);
      }
      out.scrollTop = out.scrollHeight;
    };
    ws.onclose = () => {
      out.textContent += "\n[Поток логов остановлен]\n";
    };
  }

  $("logs-apply-btn").addEventListener("click", connectLogsWs);
  $("logs-pause-btn").addEventListener("click", () => {
    state.logsPaused = !state.logsPaused;
    $("logs-pause-btn").textContent = state.logsPaused ? "Продолжить" : "Пауза";
  });
  $("logs-clear-btn").addEventListener("click", () => {
    $("logs-output").textContent = "";
  });

  // --- Quick Actions & Sudo Modal ---
  async function loadActions() {
    try {
      const res = await fetch("/api/actions");
      if (!res.ok) return;
      const data = await res.json();
      const grid = $("actions-grid");
      grid.innerHTML = "";
      (data.actions || []).forEach((act) => {
        const card = document.createElement("button");
        card.className = "action-card";
        card.innerHTML = `
          ${act.requires_sudo ? '<span class="action-sudo">SUDO</span>' : ""}
          <span class="action-icon">${act.icon || "⚡"}</span>
          <span class="action-name">${act.name}</span>
        `;
        card.addEventListener("click", () => triggerAction(act));
        grid.appendChild(card);
      });
    } catch {}
  }

  async function triggerAction(act, sudoPassword = null) {
    if (act.confirm && sudoPassword === null) {
      if (!confirm(`Выполнить «${act.name}»?`)) return;
    }

    $("action-output").textContent = `Выполнение «${act.name}»...`;
    try {
      const res = await fetch(`/api/actions/${encodeURIComponent(act.id)}/run`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sudo_password: sudoPassword }),
      });
      const data = await res.json();
      if (data.needs_sudo_password) {
        openSudoModal(act);
        return;
      }
      const prefix = data.ok ? "[OK]" : `[ERR ${data.returncode}]`;
      $("action-output").textContent = `${prefix} ${act.name}\n${data.output || ""}`;
    } catch {
      $("action-output").textContent = "Ошибка соединения (возможно, ПК выключается или перезагружается).";
    }
  }

  function openSudoModal(act) {
    state.pendingSudoAction = act;
    $("sudo-action-desc").textContent = `Введите пароль sudo для команды «${act.name}». Пароль не сохраняется.`;
    $("sudo-password-input").value = "";
    $("sudo-modal").classList.remove("hidden");
    $("sudo-password-input").focus();
  }

  function closeSudoModal() {
    $("sudo-password-input").value = "";
    $("sudo-modal").classList.add("hidden");
    state.pendingSudoAction = null;
  }

  $("sudo-cancel-btn").addEventListener("click", closeSudoModal);
  $("sudo-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const act = state.pendingSudoAction;
    const pwd = $("sudo-password-input").value;
    closeSudoModal();
    if (act) await triggerAction(act, pwd);
  });

  $("actions-reload-btn").addEventListener("click", loadActions);

  checkAuth();
})();
