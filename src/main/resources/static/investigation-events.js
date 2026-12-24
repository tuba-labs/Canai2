import { connectionDiagnostics } from "./connection-diagnostics.js";

// The fallback also avoids holding one HTTP/1.1 connection per tab.
function pollSnapshot(board, chat, receive, observeRestart) {
  const url = new URL("./r/" + board + "/investigations/" + chat + "/snapshot", import.meta.url);
  let timer;
  let controller;
  let stopped = false;
  async function poll() {
    const start = Date.now();
    let delay = 5000;
    controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 15000);
    let response;
    let data;
    try {
      response = await fetch(url, {
        cache: "no-store", redirect: "error", signal: controller.signal
      });
      if (stopped) return;
      if (!response.ok) {
        observeRestart?.(response);
        throw new Error("Investigation unavailable");
      }
      data = await response.json();
      if (!data?.preview || !data.progress || !data.revision || !Array.isArray(data.history)) {
        throw new Error("Incomplete investigation snapshot");
      }
      if (data.preview.attempt) delay = 1000;
    } catch {
      if (!stopped) receive("offline", response?.status, start);
      return;
    } finally {
      clearTimeout(timeout);
      if (!stopped) timer = setTimeout(poll, delay);
    }
    if (!stopped) receive("conversation", data);
  }
  poll();
  return () => {
    stopped = true;
    clearTimeout(timer);
    controller.abort();
  };
}

export function watchInvestigation(board, chat, receive, options = {}) {
  const key = board + "/" + chat;
  const diagnostics = connectionDiagnostics("Investigation live updates");
  let worker;
  let stopPolling;
  let confirmation;
  let suspended = false;
  let restarting = options.restarting?.() ?? false;
  let useWorker = typeof SharedWorker === "function";

  function update(type, data, start = Date.now()) {
    if (type === "offline") {
      diagnostics.failed(start, data, worker ? "interrupted stream" : "interrupted poll");
    }
    if (type === "conversation") {
      clearTimeout(confirmation);
      diagnostics.recovered();
    }
    receive(type, data);
  }

  function disconnect() {
    clearTimeout(confirmation);
    if (worker) {
      worker.port.postMessage(null);
      worker.port.close();
      worker = null;
    }
    stopPolling?.();
    stopPolling = null;
  }

  function fallback() {
    useWorker = false;
    disconnect();
    stopPolling = pollSnapshot(board, chat, update, options.observeRestart);
  }

  function connect(fresh = false) {
    if (suspended || restarting) return;
    if (!useWorker) return fallback();
    disconnect();
    try {
      // Older workers only understand a string subscription and can replay stale history.
      const channel = new SharedWorker(new URL("./investigation-worker.js?v=3", import.meta.url));
      worker = channel;
      channel.port.onmessage = ({ data }) => {
        if (worker !== channel) return;
        if (data.type === "unavailable") fallback();
        else {
          update(data.type, data.data);
          if (data.type === "offline") refresh();
        }
      };
      channel.onerror = channel.port.onmessageerror = () => {
        if (worker !== channel) return;
        update("offline");
        fallback();
      };
      channel.port.addEventListener("close", channel.onerror);
      channel.port.postMessage(fresh ? { key, fresh } : key);
    } catch {
      fallback();
    }
  }

  function afterWrite() {
    if (!worker) return refresh();
    // Give the existing feed time to deliver the acknowledged turn or receipt.
    confirmation = setTimeout(refresh, 2000);
  }

  // One source at a time. Retire queued port events and old polls before the GET.
  // Rejoin the shared stream without replaying a worker snapshot from before the GET.
  function refresh() {
    if (suspended || restarting) return;
    disconnect();
    stopPolling = pollSnapshot(board, chat, (type, data, start) => {
      update(type, data, start);
      if (type === "conversation" && useWorker) connect(true);
    }, options.observeRestart);
  }

  function pause() {
    restarting = true;
    disconnect();
  }

  function recover() {
    restarting = false;
    refresh();
  }

  function hide() {
    suspended = true;
    disconnect();
  }

  function restore(event) {
    if (!event.persisted) return;
    suspended = false;
    connect(true);
  }

  function close() {
    hide();
    window.removeEventListener("canai-connected", recover);
    window.removeEventListener("canai-restarting", pause);
    window.removeEventListener("online", refresh);
    window.removeEventListener("pagehide", hide);
    window.removeEventListener("pageshow", restore);
  }

  if (options.refresh) refresh();
  else connect();
  window.addEventListener("canai-connected", recover);
  window.addEventListener("canai-restarting", pause);
  window.addEventListener("online", refresh);
  window.addEventListener("pagehide", hide);
  window.addEventListener("pageshow", restore);
  return { close, refresh, afterWrite };
}
