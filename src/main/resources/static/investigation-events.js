// The fallback also avoids holding one HTTP/1.1 connection per tab.
function pollSnapshot(board, chat, receive) {
  const url = new URL("./r/" + board + "/investigations/" + chat + "/snapshot", import.meta.url);
  let timer;
  let controller;
  let stopped = false;
  async function poll() {
    let delay = 5000;
    controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 15000);
    let response;
    let data;
    try {
      response = await fetch(url, {
        cache: "no-store", redirect: "error", signal: controller.signal
      });
      if (!response.ok) throw new Error("Investigation unavailable");
      data = await response.json();
      if (!data?.preview) throw new Error("Incomplete investigation snapshot");
      if (data.preview.attempt) delay = 1000;
    } catch {
      if (!stopped) receive("offline", response?.status);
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

export function watchInvestigation(board, chat, receive) {
  const key = board + "/" + chat;
  let worker;
  let stopPolling;
  let suspended = false;
  let interrupted = false;

  function update(type, data) {
    if (type === "offline" && !interrupted) {
      console.warn("Investigation live updates interrupted", worker ? "stream" : "poll",
        Number.isInteger(data) ? data : "");
      interrupted = true;
    }
    if (type === "conversation") interrupted = false;
    receive(type, data);
  }

  function disconnect() {
    if (worker) {
      worker.port.postMessage(null);
      worker.port.close();
      worker = null;
    }
    stopPolling?.();
    stopPolling = null;
  }

  function fallback() {
    disconnect();
    stopPolling = pollSnapshot(board, chat, update);
  }

  function connect() {
    if (suspended) return;
    if (worker) {
      worker.port.postMessage(key);
      return;
    }
    disconnect();
    try {
      const channel = new SharedWorker(new URL("./investigation-worker.js", import.meta.url));
      worker = channel;
      channel.port.onmessage = ({ data }) => {
        if (worker !== channel) return;
        if (data.type === "unavailable") fallback();
        else update(data.type, data.data);
      };
      channel.onerror = channel.port.onmessageerror = () => {
        if (worker !== channel) return;
        update("offline");
        fallback();
      };
      channel.port.addEventListener("close", channel.onerror);
      channel.port.postMessage(key);
    } catch {
      fallback();
    }
  }

  function hide() {
    suspended = true;
    disconnect();
  }

  function restore(event) {
    if (!event.persisted) return;
    suspended = false;
    connect();
  }

  function close() {
    hide();
    window.removeEventListener("canai-connected", connect);
    window.removeEventListener("pagehide", hide);
    window.removeEventListener("pageshow", restore);
  }

  connect();
  window.addEventListener("canai-connected", connect);
  window.addEventListener("pagehide", hide);
  window.addEventListener("pageshow", restore);
  return { close };
}
