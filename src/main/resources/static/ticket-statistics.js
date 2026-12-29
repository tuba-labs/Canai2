import {statisticsReport} from "./statistics-report.js";

const section = document.getElementById("ticket-statistics");
const expanded = new Map();

function display() {
  const filter = section.querySelector("[name=stat-filter]:checked").value;
  section.querySelector("#stat-copy-status").textContent = "";
  section.querySelector("#stat-report").hidden = true;
  const visible = [true];
  let empty = true;
  for (const row of section.querySelectorAll("[data-views]")) {
    const matches = row.dataset.views.split(" ").includes(filter);
    row.hidden = !matches;
    if (row.dataset.depth === undefined) continue;
    const depth = Number(row.dataset.depth);
    row.hidden ||= !visible[depth];
    if (!row.hidden) empty = false;
    for (const button of row.querySelectorAll("button")) {
      const key = row.dataset.key + button.className;
      const open = expanded.get(key) ?? button.getAttribute("aria-expanded") === "true";
      button.setAttribute("aria-expanded", String(open));
      if (button.classList.contains("stat-info")) row.nextElementSibling.hidden = row.hidden || !open;
      else if (matches) visible[depth + 1] = !row.hidden && open;
    }
  }
  section.querySelector(".stat-empty").hidden = !empty;
}

async function copyReport() {
  const report = statisticsReport(section);
  const status = section.querySelector("#stat-copy-status");
  const fallback = section.querySelector("#stat-report");
  try {
    await navigator.clipboard.writeText(report);
    fallback.hidden = true;
    status.textContent = "Report copied.";
  } catch {
    fallback.value = report;
    fallback.hidden = false;
    fallback.focus();
    fallback.select();
    status.textContent = "Clipboard unavailable. Copy the selected report manually.";
  }
}

if (section) {
  display();
  section.addEventListener("change", display);
  section.addEventListener("click", event => {
    const button = event.target.closest("button");
    if (!button) return;
    if (button.id === "stat-copy") return copyReport();
    const key = button.closest("tr").dataset.key + button.className;
    expanded.set(key, button.getAttribute("aria-expanded") !== "true");
    display();
  });
}
