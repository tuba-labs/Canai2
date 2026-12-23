import { frozen } from "./restart.js";
import { formatUptime, mergeHistory, summary, timeWindow } from "./metrics-data.js";
import { sampleTime, setupCharts } from "./metrics-charts.js";

const endpoint = document.querySelector("main.metrics").dataset.url;
const selector = document.getElementById("metrics-window");
const warning = document.getElementById("metrics-warning");
const renderCharts = setupCharts(document.getElementById("metrics-charts"));
const rows = document.querySelectorAll("[data-metric]");
const clients = document.getElementById("client-activity");
const activityTime = new Intl.DateTimeFormat("en-GB", { dateStyle: "medium", timeStyle: "medium" });
let history = [];
let now;
let pending = false;

function renderClients(activity) {
  clients.replaceChildren(...activity.map(({ ip, firstActive, lastActive }) => {
    const row = document.createElement("tr");
    const address = document.createElement("th");
    address.scope = "row";
    address.textContent = ip;
    row.append(address);
    row.insertCell().textContent = activityTime.format(firstActive);
    row.insertCell().textContent = activityTime.format(lastActive);
    return row;
  }));
}

function render() {
  if (now == null) return;
  const range = timeWindow(history, now, Number(selector.value));
  const { current, peak } = summary(range);
  document.getElementById("sample-time").textContent = range.current
    ? "Sampled " + sampleTime.format(range.current.timestamp) : "Waiting for samples…";
  document.getElementById("cpu-total").textContent = current.processors;
  document.getElementById("memory-total").textContent = current.totalGb;
  for (const row of rows) {
    row.cells[1].textContent = current[row.dataset.metric];
    row.cells[2].textContent = peak[row.dataset.metric];
  }
  renderCharts(range);
}

async function refresh() {
  if (pending || frozen() || document.hidden) return;
  pending = true;
  try {
    const url = new URL(endpoint, document.baseURI);
    if (history.length) url.searchParams.set("after", history.at(-1).timestamp);
    const response = await fetch(url, {
      cache: "no-store", redirect: "error", signal: AbortSignal.timeout(4500)
    });
    if (!response.ok) throw new Error("Metrics unavailable");
    const snapshot = await response.json();
    history = mergeHistory(history, snapshot);
    now = snapshot.now;
    document.getElementById("app-uptime").textContent = formatUptime(snapshot.uptimeSeconds);
    render();
    renderClients(snapshot.clients);
    warning.hidden = true;
  } catch {
    warning.hidden = false;
  } finally {
    pending = false;
  }
}

selector.addEventListener("change", render);
document.addEventListener("visibilitychange", refresh);
window.addEventListener("canai-connected", refresh);
window.setInterval(refresh, 5000);
refresh();
