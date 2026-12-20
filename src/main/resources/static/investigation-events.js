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
    try {
      const response = await fetch(url, {
        cache: "no-store", redirect: "error", signal: controller.signal
      });
      if (!response.ok) throw new Error("Investigation unavailable");
      const data = await response.json();
      if (stopped) return;
      receive("conversation", data);
      if (data.preview.attempt) delay = 1000;
    } catch {
      if (!stopped) receive("offline");
    } finally {
      clearTimeout(timeout);
    }
    if (!stopped) timer = setTimeout(poll, delay);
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

  function close() {
    if (worker) {
      worker.port.postMessage(null);
      worker.port.close();
      worker = null;
    }
    stopPolling?.();
    stopPolling = null;
  }

  function fallback() {
    close();
    stopPolling = pollSnapshot(board, chat, receive);
  }

  function connect() {
    if (worker) {
      worker.port.postMessage(key);
      return;
    }
    close();
    try {
      const channel = new SharedWorker(new URL("./investigation-worker.js", import.meta.url));
      worker = channel;
      channel.port.onmessage = ({ data }) => {
        if (worker !== channel) return;
        if (data.type === "unavailable") fallback();
        else receive(data.type, data.data);
      };
      channel.onerror = channel.port.onmessageerror = () => {
        if (worker === channel) fallback();
      };
      channel.port.addEventListener("close", channel.onerror);
      channel.port.postMessage(key);
    } catch {
      fallback();
    }
  }

  connect();
  window.addEventListener("canai-connected", connect);
  window.addEventListener("pagehide", close);
  window.addEventListener("pageshow", event => {
    if (event.persisted) connect();
  });
  return { close };
}
