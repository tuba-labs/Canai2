import { frozen } from "./restart.js";
import { mergeHistory, summary, timeWindow } from "./metrics-data.js";
import { sampleTime, setupCharts } from "./metrics-charts.js";

const endpoint = document.querySelector("main.metrics").dataset.url;
const selector = document.getElementById("metrics-window");
const warning = document.getElementById("metrics-warning");
const renderCharts = setupCharts(document.getElementById("metrics-charts"));
const rows = document.querySelectorAll("[data-metric]");
let history = [];
let now;
let pending = false;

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
    render();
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
