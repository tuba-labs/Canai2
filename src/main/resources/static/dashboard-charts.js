const byId = id => document.getElementById(id);
const number = n => n.toLocaleString("en-US");
const hour = 3600000;
const stamp = t => new Date(t).toISOString().slice(0, 16).replace("T", " ");
const days = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

function cell(parent, text = "") {
  const node = document.createElement("span");
  node.textContent = text;
  parent.append(node);
  return node;
}

function measure(node, label, tokens, max) {
  node.title = label + " UTC · " + (tokens == null ? "No measurements" : number(tokens) + " tokens");
  node.setAttribute("aria-label", node.title);
  node.setAttribute("role", "img");
  if (tokens != null) {
    node.style.setProperty("--intensity", (12 + 88 * Math.sqrt(tokens / Math.max(1, max))) + "%");
    node.style.setProperty("--amount", Math.max(2, tokens / Math.max(1, max) * 100) + "%");
  }
}

export function charts({trend, from, to, totals}) {
  const step = to - from > 4 * 24 * hour ? 24 * hour : hour;
  const origin = Math.floor(from / step) * step;
  const bars = Array(Math.ceil((to - origin) / step)).fill(null);
  const heat = Array(168).fill(null);
  for (const [time, tokens] of Object.entries(trend)) {
    const date = new Date(+time);
    const index = (date.getUTCDay() + 6) % 7 * 24 + date.getUTCHours();
    heat[index] += tokens;
    bars[Math.floor((+time - origin) / step)] += tokens;
  }
  const peak = Math.max(...bars);
  byId("scale").textContent = totals.samples
      ? (step === hour ? "Hourly" : "Daily") + " · Peak " + number(peak) + " tokens"
      : "No token measurements";
  byId("first").textContent = stamp(from);
  byId("last").textContent = stamp(to) + " UTC";
  const plot = byId("trend");
  plot.replaceChildren();
  bars.forEach((amount, i) => measure(cell(plot), stamp(Math.max(from, origin + i * step)), amount, peak));
  const grid = byId("heatmap");
  grid.replaceChildren();
  cell(grid);
  for (let i = 0; i < 24; i++) cell(grid, String(i).padStart(2, "0"));
  const maximum = Math.max(...heat);
  days.forEach((day, d) => {
    cell(grid, day);
    for (let i = 0; i < 24; i++) {
      measure(cell(grid), day + " " + i + ":00", heat[d * 24 + i], maximum);
    }
  });
  byId("legend").textContent = "Stronger color means more tokens. Blank hours have no measurements. "
      + (totals.completionOnly ? number(totals.completionOnly) + " attempts reported tokens only at completion. " : "")
      + "Prompts, runtime and tools count at completion. * Partial · — Unavailable";
}

export function ranking(list, counts) {
  list.replaceChildren();
  const rows = Object.entries(counts).sort(([a, x], [b, y]) => y - x || a.localeCompare(b));
  if (!rows.length) {
    list.textContent = list.id === "skills" ? "Unavailable without explicit activations." : "No calls observed.";
  }
  for (const [name, count] of rows) {
    const item = document.createElement("li");
    cell(item, name);
    cell(item, number(count));
    item.style.setProperty("--share", (100 * count / rows[0][1]) + "%");
    list.append(item);
  }
}
