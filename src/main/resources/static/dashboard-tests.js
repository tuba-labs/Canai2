import { disableFor } from "./button-state.js";
const byId = id => document.getElementById(id);
const table = byId("test-table");
const headers = table.querySelectorAll("button");
const pageSize = 10;
const numeric = new Intl.NumberFormat("en-US", {maximumFractionDigits: 3});
let rows = [], column = "averageMs", ascending = false, start = 0;

const help = byId("test-help");
const showTip = () => help.classList.remove("dismissed");
help.addEventListener("focus", showTip);
help.addEventListener("mouseenter", showTip);
document.addEventListener("keydown", event => {
  if (event.key === "Escape") help.classList.add("dismissed");
});

function duration(ms) {
  if (ms > 0 && ms < 0.001) return "<0.001 ms";
  return ms < 1000 ? numeric.format(ms) + " ms" : numeric.format(ms / 1000) + " s";
}

function page(offset) {
  start = offset;
  const body = table.tBodies[0];
  body.replaceChildren();
  for (const test of rows.slice(start, start + pageSize)) {
    const row = body.insertRow();
    for (const value of [test.name, numeric.format(test.runs), duration(test.averageMs),
        duration(test.maximumMs), duration(test.totalMs)]) {
      row.insertCell().textContent = value;
    }
  }
  byId("test-pages").hidden = rows.length <= pageSize;
  disableFor(byId("test-previous"), start === 0 && "Already on the first page.");
  disableFor(byId("test-next"), start + pageSize >= rows.length && "Already on the last page.");
  byId("test-range").textContent = (start + 1) + "–" + Math.min(start + pageSize, rows.length)
      + " of " + numeric.format(rows.length);
  byId("test-scroll").scrollTop = 0;
}

function sort() {
  for (const button of headers) {
    const active = button.dataset.key === column;
    const th = button.parentElement;
    th.removeAttribute("aria-sort");
    if (active) th.setAttribute("aria-sort", ascending ? "ascending" : "descending");
  }
  rows.sort((a, b) => (ascending ? 1 : -1) * (column === "name"
      ? a.name.localeCompare(b.name) : a[column] - b[column]) || a.name.localeCompare(b.name));
  page(0);
}

for (const button of headers) {
  button.onclick = () => {
    const key = button.dataset.key;
    ascending = column === key ? !ascending : key === "name";
    column = key;
    sort();
  };
}
byId("test-previous").onclick = () => page(start - pageSize);
byId("test-next").onclick = () => page(start + pageSize);

export function slowestTests({slowestTests = [], partialTestTimings}) {
  rows = [...slowestTests];
  table.hidden = !rows.length;
  byId("test-coverage").textContent = !rows.length
      ? "Individual test timings unavailable for this selection."
      : (partialTestTimings ? "Partial timings · " : "") + "Measured runs only, including timed failures";
  sort();
}
