import {statisticsReport} from "./statistics-report.js";

let section = document.getElementById("ticket-statistics");
const expanded = new Map();
let sampled = performance.now();

function duration(ms) {
  if (!ms) return "0s";
  if (ms < 1000) return ms + "ms";
  if (ms < 10000 && ms % 1000) return (Math.round(ms / 100) / 10).toFixed(1) + "s";
  const seconds = Math.round(ms / 1000);
  const minutes = Math.floor(seconds / 60);
  return (minutes >= 60 ? Math.floor(minutes / 60) + "h " : "")
      + (minutes ? minutes % 60 + "m " : "") + seconds % 60 + "s";
}

function tick() {
  const delta = Math.floor(performance.now() - sampled);
  const total = Number(section.dataset.elapsed) + delta;
  for (const time of section.querySelectorAll("[data-elapsed-time]")) {
    time.textContent = duration(total);
  }
  const active = section.querySelector("[data-active]");
  if (active.dataset.ticking === "true") active.textContent = duration(Number(active.dataset.active) + delta);
  for (const row of section.querySelectorAll("[data-ms]")) {
    const running = row.dataset.running === "true";
    const ms = Number(row.dataset.ms) + (running ? delta : 0);
    if (running) row.querySelector(".stat-time").textContent = duration(ms);
    const percent = total ? ms * 100 / total : 0;
    const share = row.querySelector(".stat-share");
    if (share.textContent === "N/A") continue;
    share.textContent = percent > 0 && percent < 1 ? "<1%" : Math.round(percent) + "%";
    share.style.setProperty("--share", percent + "%");
  }
}

function display() {
  const time = section.querySelector("#stat-filter").value;
  const running = section.querySelector("#stat-running").checked;
  const filter = running ? (time === "implementation" ? "running-implementation" : "running") : time;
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

function initialize() {
  sampled = performance.now();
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

async function refresh() {
  if (section.dataset.live !== "true") return;
  try {
    if (document.hidden || section.closest("[hidden]") || !window.getSelection().isCollapsed) return;
    const response = await fetch(location.pathname, {cache: "no-store", signal: AbortSignal.timeout(8000)});
    if (!response.ok || response.redirected) return;
    const page = new DOMParser().parseFromString(await response.text(), "text/html");
    const updated = page.getElementById(section.id);
    if (!updated || !window.getSelection().isCollapsed) return;
    if (document.activeElement?.id === "stat-report") return;
    const filter = section.querySelector("#stat-filter");
    if (CSS.supports("selector(:open)") && filter.matches(":open")) return;
    updated.querySelector("#stat-filter").value = filter.value;
    updated.querySelector("#stat-running").checked = section.querySelector("#stat-running").checked;
    const focus = section.contains(document.activeElement) ? document.activeElement : null;
    const scroll = section.querySelector(".stat-scroll").scrollLeft;
    const attempts = section.querySelectorAll(".preparation");
    updated.querySelectorAll(".preparation").forEach((item, index) => {
      item.open = attempts[index]?.open ?? false;
    });
    section.replaceWith(updated);
    section = updated;
    initialize();
    section.querySelector(".stat-scroll").scrollLeft = scroll;
    if (focus?.id) {
      section.querySelector("#" + focus.id)?.focus({preventScroll: true});
    } else if (focus?.closest("tr")) {
      const key = focus.closest("tr").dataset.key;
      section.querySelector('[data-key="' + key + '"]:not([hidden]) .' + focus.className)?.focus({preventScroll: true});
    }
  } catch {
    // Keep the last snapshot during a network interruption.
  } finally {
    if (section.dataset.live === "true") setTimeout(refresh, 15000);
  }
}

if (section) {
  initialize();
  if (section.dataset.live === "true") {
    setInterval(() => {
      if (!document.hidden && section.dataset.live === "true") tick();
    }, 1000);
    setTimeout(refresh, 15000);
  }
}
