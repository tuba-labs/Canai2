import { dimensions } from "./dashboard-filters.js";

function field(value) {
  if (typeof value === "number") return String(value);
  // Keep user-defined names literal when opened in spreadsheet applications.
  const text = String(value ?? "");
  const prefix = /^\s*[=+\-@]/.test(text) ? "'" : "";
  return '"' + prefix + text.replaceAll('"', '""') + '"';
}

export function exportCsv(snapshot, selection, readings) {
  const iso = time => new Date(time).toISOString();
  const metrics = Object.keys(readings(snapshot.totals));
  const durations = ["Agent runtime", "Worker queue / ticket", "Merge queue", "Resource wait"];
  const columns = metrics.map(key => durations.includes(key) ? key + " (ms)" : key);
  const rows = [];
  const write = cells => rows.push(cells.map(field).join(",") + "\r\n");
  write(["From UTC", "Until UTC", "Snapshot UTC", "History", ...dimensions.map(d => d + " filter"),
    "Section", "Name", ...columns, "Partial metrics", "Tool failures"]);
  const context = [iso(snapshot.from), iso(snapshot.to), iso(snapshot.at),
    document.getElementById("coverage").textContent, ...dimensions.map(d => selection.get(d))];

  function row(section, name, data, failures) {
    const partial = metrics.filter(key => data[key]?.note);
    const values = metrics.map(key => data[key]?.value >= 0 ? data[key].value : null);
    write([...context, section, name, ...values, partial.join(", "), failures]);
  }

  row("Overall", "", readings(snapshot.totals), snapshot.toolFailures);
  for (const [group, entries] of Object.entries(snapshot.groups)) {
    for (const [name, totals] of Object.entries(entries)) row(group, name, readings(totals));
  }
  for (const [time, value] of Object.entries(snapshot.trend)) {
    row("Hour UTC", iso(Math.max(+time, snapshot.from)), {Tokens: {value}});
  }
  for (const [section, counts, metric] of [
    ["All observed tools", snapshot.tools, "Tool calls"],
    ["Canai MCP", snapshot.internal, "Tool calls"],
    ["Skill activations", snapshot.skills, "Skill activations"]
  ]) {
    for (const [name, value] of Object.entries(counts)) row(section, name, {[metric]: {value}});
  }

  const link = document.createElement("a");
  link.href = URL.createObjectURL(new Blob(["\uFEFF", ...rows], {type: "text/csv;charset=utf-8"}));
  link.download = "dashboard-" + iso(snapshot.at).replaceAll(":", "-") + ".csv";
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}
