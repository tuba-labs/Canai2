import { position, readings, series } from "./metrics-data.js";

export const sampleTime = new Intl.DateTimeFormat("en-GB", { timeStyle: "medium" });
const scale = new Intl.NumberFormat("en-US", { notation: "compact" });
const keys = ["cpuPercent", "memoryPercent", "tokens"];

function draw(chart, range, key, ceiling) {
  const { trace, area } = series(range, key, ceiling);
  chart.querySelector(".trace").setAttribute("d", trace);
  chart.querySelector(".area").setAttribute("d", area);
  chart.querySelector(".ceiling").textContent = key !== "tokens" ? "100%" :
    trace ? scale.format(ceiling) : "";
  chart.querySelector(".no-data").textContent = trace ? "" :
    key === "tokens" ? "No token reports in this window" : "Measurement unavailable";
}

function marker(chart, range, sample, key, ceiling) {
  const cursor = chart.querySelector(".cursor");
  cursor.hidden = !sample;
  if (!sample) return;
  cursor.style.left = 100 * position(range, sample.timestamp) + "%";
  const known = Number.isFinite(sample[key]);
  cursor.toggleAttribute("data-point", known);
  if (known) cursor.style.setProperty("--point", 100 - 100 * sample[key] / ceiling + "%");
}

function nearest(samples, timestamp) {
  let low = 0;
  let high = samples.length - 1;
  while (low < high) {
    const mid = Math.floor((low + high) / 2);
    if (samples[mid].timestamp < timestamp) low = mid + 1;
    else high = mid;
  }
  return low && timestamp - samples[low - 1].timestamp < samples[low].timestamp - timestamp
    ? low - 1 : low;
}

export function setupCharts(root) {
  const inspection = document.getElementById("inspection");
  const charts = [...root.querySelectorAll(".metrics-chart")];
  const ticks = [...root.querySelectorAll(".metrics-ticks span")];
  let range;
  let ceilings;
  let selected;
  let index;

  function inspect(timestamp) {
    const samples = range.samples;
    index = timestamp == null ? samples.length - 1 : nearest(samples, timestamp);
    const sample = samples[index];
    selected = timestamp == null ? null : sample?.timestamp;
    const values = readings(sample);
    const tokens = sample?.tokens == null ? "—" : `${values.tokens} · ${values.uncached} uncached`
      + ` · ${values.cached} cached · ${values.output} output`;
    const labels = [values.cpu, values.memory, tokens];
    inspection.textContent = sample ? `${sampleTime.format(sample.timestamp)} · ${values.running} `
      + (sample.running === 1 ? "agent" : "agents")
      + ` · ${values.leases} leases · ${values.waiting} waiting` : "";
    charts.forEach((chart, i) => {
      chart.querySelector(".reading").textContent = labels[i];
      marker(chart, range, sample, keys[i], ceilings[i]);
    });
    root.setAttribute("aria-valuenow", Math.max(0, index));
    root.setAttribute("aria-valuetext", sample ? `${inspection.textContent}, CPU ${values.cpu}, `
      + `memory ${values.memory}, tokens per minute ${tokens}` : "No samples");
  }

  function point(event) {
    if (!range?.samples.length) return;
    const plot = root.querySelector(".metrics-plot").getBoundingClientRect();
    const fraction = (event.clientX - plot.left) / plot.width;
    inspect(range.start + fraction * (range.now - range.start));
  }

  root.addEventListener("pointermove", point);
  root.addEventListener("pointerdown", point);
  root.addEventListener("pointerleave", event => {
    if (range && event.pointerType === "mouse") inspect(null);
  });
  root.addEventListener("keydown", event => {
    if (!range?.samples.length) return;
    const next = {
      ArrowLeft: index - 1, ArrowDown: index - 1, ArrowRight: index + 1, ArrowUp: index + 1,
      PageUp: index + 12, PageDown: index - 12, Home: 0, End: range.samples.length
    }[event.key];
    if (next === undefined) return;
    event.preventDefault();
    inspect(range.samples[Math.max(0, next)]?.timestamp);
  });

  return next => {
    if (range && range.now - range.start !== next.now - next.start) selected = null;
    range = next;
    ceilings = [100, 100, Math.max(1, range.peak.tokens?.tokens ?? 0)];
    root.setAttribute("aria-valuemax", Math.max(0, range.samples.length - 1));
    charts.forEach((chart, i) => draw(chart, range, keys[i], ceilings[i]));
    ticks.forEach((tick, i) => {
      const fraction = i / (ticks.length - 1);
      tick.style.left = 100 * fraction + "%";
      tick.textContent = sampleTime.format(range.start + fraction * (range.now - range.start));
    });
    inspect(selected);
  };
}
