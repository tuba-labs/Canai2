const warning = typeof document === "undefined" ? null : document.getElementById("board-warning");
let reconnect;
let paused = false;
let recovering = false;
let failures = 0;
let retry;
let probing = false;
let lastProbe = -Infinity;

function restarting() {
  return document.getElementById("restart-notice")?.dataset.phase === "RESTARTING";
}

export function onBoardRefresh(refresh) {
  reconnect = refresh;
}

export function recoveryPending() {
  return recovering || retry !== undefined;
}

export function refreshBoard(url, signal) {
  const timeout = AbortSignal.timeout(300000);
  return fetch(url, {
    cache: "no-store", redirect: "error", headers: { "X-Canai-Board": "reconnect" },
    signal: signal ? AbortSignal.any([signal, timeout]) : timeout
  });
}

export function showPaused() {
  paused = true;
  const poll = document.getElementById("board-poll-warning");
  if (poll) poll.hidden = true;
}

export function displayPaused(response) {
  if (response.headers.get("X-Canai-Board-Paused") !== "1") return false;
  showPaused();
  return true;
}

function resumed() {
  clearTimeout(retry);
  retry = undefined;
  failures = 0;
  paused = false;
  if (warning) warning.hidden = true;
  window.dispatchEvent(new Event("canai-board-resumed"));
}

export function displayCurrent() {
  if (paused && !recovering) resumed();
}

export async function displayRead(url, timeout) {
  const response = await fetch(url, {
    cache: "no-store", redirect: "error", signal: AbortSignal.timeout(timeout),
    headers: { "X-Canai-Board": "poll" }
  });
  if (!response.ok || response.redirected) throw new Error("Display unavailable");
  if (displayPaused(response)) return null;
  displayCurrent();
  return response;
}

async function refreshEditor() {
  // Keep the editor intact. Its individual displays subscribe again after this read.
  const response = await refreshBoard(warning.dataset.url);
  if (!response.ok || response.status === 204) throw new Error();
  const page = new DOMParser().parseFromString(await response.text(), "text/html");
  if (!page.querySelector("main[data-board-id] .lanes")) throw new Error();
}

export async function resumeBoard() {
  if (recoveryPending()) return;
  recovering = true;
  paused = true;
  try {
    if (restarting()) throw new Error();
    await (reconnect || refreshEditor)();
    if (restarting()) throw new Error();
    resumed();
  } catch {
    if (!restarting() && ++failures >= 3) {
      const loading = document.getElementById("ticket-load-error");
      if (loading) loading.textContent = "This board is temporarily unavailable.";
      else if (warning) warning.hidden = false;
    }
    retry = setTimeout(retryRead, Math.min(30000, 1000 * 2 ** Math.max(0, failures - 1)));
  } finally {
    recovering = false;
  }
}

function retryRead() {
  retry = undefined;
  resumeBoard();
}

async function interact(event) {
  if (!event.isTrusted || document.hidden) return;
  if (event.target !== document.body && !event.target.closest?.("main, dialog")) return;
  if (paused) return resumeBoard();
  // The server may have reached a deadline before the next display message.
  if (!reconnect || probing || restarting() || performance.now() - lastProbe < 5000) return;
  probing = true;
  lastProbe = performance.now();
  try {
    const response = await fetch(warning.dataset.url, {
      headers: { "X-Canai-Board": "activity" }, cache: "no-store", redirect: "error",
      signal: AbortSignal.timeout(4500)
    });
    if (displayPaused(response)) resumeBoard();
  } catch {
    // Normal display reads continue during a connection outage.
  } finally {
    probing = false;
  }
}

if (warning) {
  for (const type of ["pointerdown", "keydown", "click", "wheel", "input"]) {
    document.addEventListener(type, interact, { capture: true, passive: true });
  }
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden && (reconnect || paused)) resumeBoard();
  });
  window.addEventListener("pageshow", event => {
    if (event.persisted && (reconnect || paused)) resumeBoard();
  });
}
