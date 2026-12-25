import { beginRequest } from "./request-progress.js";

const notice = typeof document === "undefined" ? null : document.getElementById("board-paused");
const action = notice?.querySelector("button");
let reconnect;
let refreshing = false;
let failed = false;

export function onBoardRefresh(refresh) {
  reconnect = refresh;
}

export function refreshBoard(url, signal) {
  const timeout = AbortSignal.timeout(300000);
  return fetch(url, {
    cache: "no-store", redirect: "error", headers: { "X-Canai-Board": "reconnect" },
    signal: signal ? AbortSignal.any([signal, timeout]) : timeout
  });
}

export function showPaused() {
  if (!notice || refreshing || failed) return;
  notice.hidden = false;
  const warning = document.getElementById("board-poll-warning");
  if (warning) warning.hidden = true;
}

export function displayPaused(response) {
  if (response.headers.get("X-Canai-Board-Paused") === "1") {
    showPaused();
    return true;
  }
  return false;
}

export function displayCurrent() {
  if (notice && !refreshing && !failed && !notice.hidden) {
    notice.hidden = true;
    window.dispatchEvent(new Event("canai-board-resumed"));
  }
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

action?.addEventListener("click", async () => {
  if (refreshing) return;
  refreshing = true;
  const status = notice.querySelector("span");
  const done = beginRequest();
  action.disabled = true;
  status.textContent = "Refreshing board…";
  try {
    if (reconnect) {
      await reconnect();
    } else {
      // A ticket editor keeps its own DOM and refreshes only its live regions.
      const response = await refreshBoard(notice.dataset.url);
      if (!response.ok || response.status === 204) throw new Error();
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      if (!page.querySelector("main[data-board-id] .lanes")) throw new Error();
    }
    failed = false;
    notice.hidden = true;
    status.textContent = "Board updates paused after inactivity.";
    action.textContent = "Refresh board";
    window.dispatchEvent(new Event("canai-board-resumed"));
  } catch {
    failed = true;
    status.textContent = "Refresh failed. This view may be out of date.";
    action.textContent = "Retry refresh";
  } finally {
    done();
    refreshing = false;
    action.disabled = false;
    if (failed) action.focus({ preventScroll: true });
  }
});
