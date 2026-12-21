// One connection for this browser origin. A tab owns a port, never the stream.
const topics = new Map();
let source;
let timer;

function deliver(topic, type, data) {
  topic.interrupted = type === "offline";
  if (type === "conversation") topic.snapshot = data;
  if (topic.snapshot && (type === "progress" || type === "preview")) {
    topic.snapshot[type] = data;
  }
  for (const port of topic.ports) port.postMessage({ type, data });
}

function schedule(delay = 60) {
  clearTimeout(timer);
  if (topics.size) {
    timer = setTimeout(connect, delay);
  } else {
    source?.close();
    source = null;
  }
}

function connect() {
  source?.close();
  const url = new URL("./investigation-events", self.location.href);
  for (const key of topics.keys()) url.searchParams.append("watch", key);
  const stream = source = new EventSource(url);
  for (const type of ["conversation", "progress", "preview", "unavailable"]) {
    stream.addEventListener(type, event => {
      if (source !== stream) return;
      const { key, data } = JSON.parse(event.data);
      const topic = topics.get(key);
      if (topic) deliver(topic, type, data);
    });
  }
  stream.onerror = () => {
    if (source !== stream) return;
    stream.close();
    source = null;
    for (const topic of topics.values()) deliver(topic, "offline");
    schedule(2000);
  };
}

self.onconnect = ({ ports: [port] }) => {
  let key;
  function leave() {
    const topic = topics.get(key);
    if (topic?.ports.delete(port) && !topic.ports.size) {
      topics.delete(key);
      schedule();
    }
    port.close();
  }
  port.addEventListener("close", leave);
  port.onmessage = ({ data }) => {
    if (data === null) return leave();
    if (key) {
      if (!source) schedule();
      return;
    }
    key = data.key ?? data;
    let topic = topics.get(key);
    if (!topic) {
      // Keep the subscription URL within HTTP request header limits.
      if (topics.size >= 64) {
        port.postMessage({ type: "unavailable" });
        return;
      }
      topic = { ports: new Set() };
      topics.set(key, topic);
      schedule();
    }
    topic.ports.add(port);
    if (data.fresh) {
      // A recovery read can be ahead of both the cache and in-flight stream messages.
      topic.snapshot = null;
      source?.close();
      source = null;
      schedule();
      return;
    }
    // Late joiners get the latest complete transcript, progress and preview together.
    if (topic.snapshot) port.postMessage({ type: "conversation", data: topic.snapshot });
    if (topic.interrupted) port.postMessage({ type: "offline" });
  };
};
