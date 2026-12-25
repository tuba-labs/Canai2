// One connection per server-issued display scope. Each display port has its own delta base.
const topics = new Map();
let nextPort = 0;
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
  url.searchParams.set("live", "1");
  url.searchParams.set("scope", self.name);
  for (const [key, topic] of topics) {
    topic.revision = 0;
    url.searchParams.append("watch", key);
  }
  const stream = source = new EventSource(url);
  for (const type of ["init", "update", "conversation", "transcript", "progress", "preview", "paused", "unavailable"]) {
    stream.addEventListener(type, event => {
      if (source !== stream) return;
      const { key, data, revision } = JSON.parse(event.data);
      const topic = topics.get(key);
      if (!topic) return;
      if (type === "init" && key.includes("/")) return deliver(topic, "conversation", data);
      if (type === "transcript") {
        const { base, prefix, tail } = data;
        if (topic.snapshot?.revision !== base || prefix > topic.snapshot.history.length) {
          return stream.onerror();
        }
        const history = topic.snapshot.history.slice(0, prefix).concat(tail.history);
        return deliver(topic, "conversation", { ...tail, history });
      }
      if (type === "init" || type === "update") {
        if (revision <= topic.revision) return;
        if (revision !== topic.revision + 1 || (type === "init") !== !topic.revision) {
          return stream.onerror();
        }
        topic.revision = revision;
      }
      deliver(topic, type, data);
    });
  }
  stream.addEventListener("heartbeat", event => {
    if (source !== stream) return;
    const topic = topics.get(event.data);
    if (topic?.revision) deliver(topic, "heartbeat");
  });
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
    const requested = data.key ?? data;
    key = requested.includes("/") ? requested : ++nextPort + "!" + requested;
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
    if (data.fresh || !key.includes("/")) {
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
