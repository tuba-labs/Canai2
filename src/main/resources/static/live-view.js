import { displayCurrent, showPaused } from "./board-updates.js";
import { displayWorker } from "./display-worker.js";

const silenceLimit = 25000;

// Retire old ports and in-flight HTTP responses before accepting a new snapshot.
export function watchView(key, receive) {
  let worker;
  let healthy = false;
  let generation = 0;
  let paused = false;
  let hidden = false;
  let deadline;
  let expires;
  let retry;

  function retire() {
    clearTimeout(deadline);
    clearTimeout(retry);
    healthy = false;
    generation++;
    worker?.port.postMessage(null);
    worker?.port.close();
    worker = null;
  }

  function connect() {
    retire();
    if (paused || hidden || typeof SharedWorker !== "function") return;
    try {
      const channel = displayWorker();
      worker = channel;
      const fail = () => {
        if (worker !== channel) return;
        retire();
        retry = setTimeout(connect, 5000);
      };
      function heard() {
        clearTimeout(deadline);
        expires = Date.now() + silenceLimit;
        deadline = setTimeout(fail, silenceLimit);
      }
      heard();
      channel.onerror = channel.port.onmessageerror = fail;
      channel.port.addEventListener("close", fail);
      channel.port.onmessage = ({ data: { type, data } }) => {
        if (worker !== channel) return;
        heard();
        if (type === "heartbeat") {
          if (healthy && key.startsWith("board:")) displayCurrent();
          return;
        }
        if (type === "paused") {
          retire();
          showPaused();
          return;
        }
        if (type === "unavailable") return retire();
        if (type === "offline") {
          healthy = false;
          generation++;
          return;
        }
        if (type === "init") {
          generation++;
          healthy = true;
        }
        if (!healthy) return;
        const token = generation;
        const current = () => generation === token;
        try {
          Promise.resolve(receive(data, type === "init", current))
            .catch(() => { if (current()) fail(); });
        } catch {
          fail();
        }
      };
      channel.port.postMessage({ key, fresh: true });
    } catch {
      retire();
    }
  }

  if (typeof window !== "undefined" && typeof SharedWorker === "function") {
    if (key !== "nav:all") window.addEventListener("canai-board-resumed", connect);
    window.addEventListener("canai-restarting", () => { paused = true; retire(); });
    window.addEventListener("canai-connected", () => { paused = false; connect(); });
    window.addEventListener("pagehide", () => { hidden = true; retire(); });
    window.addEventListener("pageshow", event => {
      if (event.persisted && hidden) { hidden = false; connect(); }
    });
    connect();
  }
  return {
    checkConnection() {
      // A suspended tab can become visible before its overdue timeout runs.
      if (worker && Date.now() >= expires) connect();
      return !!worker;
    },
    polling: () => !healthy && !paused && !hidden,
    fallback() {
      const token = generation;
      return () => generation === token && !healthy && !paused && !hidden;
    },
    retire, reconnect: connect
  };
}
