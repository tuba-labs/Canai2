import { bindPeriod, rejectedPeriod, selectionParams } from "./dashboard-period.js";
import { resources } from "./dashboard-resources.js";
import { coverage, intervals, readings, stamp } from "./metrics-data.js";
import { beginRequest } from "./request-progress.js";

const byId = id => document.getElementById(id);
const endpoint = document.querySelector("main.metrics").dataset.url;
let request;

function tokens(snapshot) {
  const {from, to, tokens: report} = snapshot;
  const totals = byId("totals");
  totals.replaceChildren();
  for (const [name, value] of Object.entries(readings(report.totals))) {
    const item = document.createElement("div");
    const label = document.createElement("dt");
    const amount = document.createElement("dd");
    label.textContent = name;
    amount.textContent = value;
    if (value === "Unavailable") amount.className = "unknown";
    item.append(label, amount);
    totals.append(item);
  }
  byId("coverage").textContent = coverage(report, from);
  byId("intervals").hidden = !report.totals.samples;
  byId("scale").textContent = "";
  if (!report.totals.samples) return;
  const bars = intervals(snapshot);
  const peak = Math.max(...bars.map(bar => bar.total));
  const unit = report.intervalMs === 3600000 ? "Hourly" : "Daily";
  byId("scale").textContent = unit + " totals · Peak " + peak.toLocaleString("en-US") + " tokens";
  byId("first").textContent = stamp(from);
  byId("last").textContent = stamp(to) + " UTC";
  byId("trend").replaceChildren(...bars.map(({label, total}) => {
    const bar = document.createElement("span");
    bar.title = label;
    bar.setAttribute("role", "img");
    bar.setAttribute("aria-label", label);
    if (total != null) {
      bar.style.setProperty("--amount", Math.max(2, total / Math.max(1, peak) * 100) + "%");
    }
    return bar;
  }));
}

async function refresh() {
  request?.abort();
  const controller = new AbortController();
  request = controller;
  const params = selectionParams();
  const status = byId("status");
  const history = byId("history");
  const time = byId("snapshot");
  history.hidden = true;
  time.textContent = "";
  status.textContent = "";
  if (!params) return;
  status.textContent = "Loading metrics…";
  const finish = beginRequest();
  try {
    const response = await fetch(endpoint + "?" + params, {signal: controller.signal, cache: "no-store"});
    if (controller.signal.aborted) return;
    if (response.status === 400) return rejectedPeriod(params);
    if (!response.ok) throw Error();
    const snapshot = await response.json();
    if (controller.signal.aborted) return;
    resources(snapshot);
    tokens(snapshot);
    time.textContent = "Snapshot " + stamp(snapshot.at) + " UTC";
    history.hidden = false;
    status.textContent = "";
  } catch {
    if (controller.signal.aborted) return;
    status.textContent = "Metrics unavailable. Press Refresh to retry.";
  } finally {
    finish();
  }
}

bindPeriod(refresh);
