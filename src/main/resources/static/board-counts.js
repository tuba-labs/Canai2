import { watchView } from "./live-view.js";

const tabs = document.querySelectorAll("[data-counts]");
for (const tab of tabs) {
  const link = tab.closest("a");
  const guide = link.previousElementSibling;
  function show() {
    const rect = link.getBoundingClientRect();
    guide.dataset.visible = "";
    guide.style.left = Math.max(4, Math.min(rect.left, innerWidth - guide.offsetWidth - 8)) + "px";
    guide.style.top = rect.bottom + "px";
  }
  function hide() { delete guide.dataset.visible; }
  link.addEventListener("focus", show);
  link.addEventListener("blur", hide);
  link.addEventListener("mouseenter", show);
  link.addEventListener("mouseleave", hide);
  link.addEventListener("keydown", event => { if (event.key === "Escape") hide(); });
}

function display(values) {
  for (const tab of tabs) {
    const counts = values[tab.dataset.counts];
    if (!counts) continue;
    const { ready, unready, running, input, outside, included } = counts;
    tab.textContent = `(${ready}/${unready} - ${running}/${input} - ${outside}/${included})`;
  }
}

if (tabs.length) {
  const live = watchView("nav:all", display);
  let pending = false;
  async function refresh() {
    if (!live.polling() || pending) return;
    const current = live.fallback();
    pending = true;
    try {
      const response = await fetch(new URL("./board-counts", import.meta.url),
        { cache: "no-store", signal: AbortSignal.timeout(8000) });
      if (!response.ok) return;
      const values = await response.json();
      if (current()) display(values);
    } catch {
      // Keep the last confirmed counts.
    } finally {
      pending = false;
    }
  }
  if (typeof SharedWorker !== "function") refresh();
  setInterval(refresh, 5000);
}
