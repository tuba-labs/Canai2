const byId = id => document.getElementById(id);
const number = new Intl.NumberFormat("en-US", {maximumFractionDigits: 1});
const format = value => value > 0 && value < .05 ? "<0.1" : number.format(value);
const stamp = time => new Date(time).toISOString().slice(0, 16).replace("T", " ");

function append(parent, tag, text = "", style = "") {
  const node = document.createElement(tag);
  node.textContent = text;
  node.className = style;
  parent.append(node);
  return node;
}

function usage(readings, {amount, percent, unit}, key) {
  if (!readings[percent].count) return "Unavailable";
  return format(readings[amount][key]) + " " + unit + " · " + format(readings[percent][key]) + "%";
}

function coverage(count, expected) {
  if (!count) return "Unavailable";
  return count < expected ? "Partial · " + number.format(count) + " samples" : "Complete";
}

function activity(readings) {
  const cpu = readings.cpuPercent.count;
  const result = {"CPU ≥90%": cpu ? format(100 * readings.saturated / cpu) + "% of CPU samples" : "Unavailable"};
  for (const [name, key] of [["Running agents", "running"], ["Occupied leases", "occupied"],
    ["Waiting agents", "waiting"]]) {
    const value = readings[key];
    result[name] = value.count ? format(value.average) + " avg · " + format(value.peak) + " peak"
        + (value.count < readings.running.count ? " (partial)" : "") : "Unavailable";
  }
  return result;
}

function chart(parent, {from, to, resources}, metric) {
  const {points, barMs, totals} = resources;
  const panel = append(parent, "div");
  const heading = append(panel, "div", "", "resource-heading");
  append(heading, "h3", metric.name);
  for (const [key, label] of [["average", "Average"], ["peak", "Observed peak"]]) {
    const item = append(heading, "span", label + " ", key);
    append(item, "strong", usage(totals, metric, key));
  }
  const plot = append(panel, "div", "", "resource-plot");
  for (const {start, readings} of points) {
    const value = readings[metric.percent];
    if (!value.count) continue;
    const left = Math.max(from, start);
    const right = Math.min(to, start + barMs);
    const bar = append(plot, "span");
    bar.style.left = 100 * (left - from) / (to - from) + "%";
    bar.style.width = 100 * (right - left) / (to - from) + "%";
    bar.style.setProperty("--peak", value.peak + "%");
    bar.style.setProperty("--average", value.average + "%");
    bar.title = [stamp(left) + " – " + stamp(right) + " UTC",
      "Average " + usage(readings, metric, "average"),
      "Observed peak " + usage(readings, metric, "peak"),
      number.format(value.count) + " samples",
      ...Object.entries(activity(readings)).map(([name, text]) => name + " " + text)].join("\n");
    bar.setAttribute("role", "img");
    bar.setAttribute("aria-label", bar.title);
  }
  const axis = append(panel, "div", "", "axis");
  append(axis, "span", stamp(from));
  append(axis, "span", stamp(to) + " UTC");
}

export function resources(snapshot) {
  const {from, to, resources: report} = snapshot;
  const {resolutionMs, barMs, totals, unavailable} = report;
  const plots = byId("resource-plots");
  const benchmarks = byId("resource-activity");
  plots.replaceChildren();
  benchmarks.replaceChildren();
  const notes = [resolutionMs === 60000 ? "Minute summaries" : "Hourly summaries"];
  if (unavailable) notes.push("History storage unavailable");
  if (totals) {
    const minutes = barMs / 60000;
    notes.push((minutes < 60 ? minutes + " min" : minutes / 60 + " h") + " per bar · 0–100% scale");
    chart(plots, snapshot, {name: "CPU", amount: "cores", percent: "cpuPercent", unit: "cores"});
    chart(plots, snapshot, {name: "Memory", amount: "gb", percent: "ramPercent", unit: "GB"});
    for (const [name, text] of Object.entries(activity(totals))) {
      const item = append(benchmarks, "span", name + " ");
      append(item, "strong", text);
    }
    const expected = Math.max(1, Math.floor((to - from) / 5000));
    notes.push("CPU " + coverage(totals.cpuPercent.count, expected),
        "Memory " + coverage(totals.ramPercent.count, expected));
    if (totals.running.count < expected) notes.push("Partial agent history");
    notes.push("Blank intervals have no readings");
  } else {
    notes.push("No measurements in this period");
  }
  notes.push("Summaries crossing a period boundary are excluded.");
  byId("resource-coverage").textContent = notes.join(" · ");
  byId("resources").hidden = false;
}
