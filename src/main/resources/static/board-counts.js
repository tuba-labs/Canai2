import { watchView } from "./live-view.js";

function tooltip(link, guide) {
  function place() {
    const rect = link.getBoundingClientRect();
    const left = Math.min(rect.left, document.documentElement.clientWidth - guide.offsetWidth - 6);
    const top = rect.bottom + guide.offsetHeight <= innerHeight - 6
      ? rect.bottom : rect.top - guide.offsetHeight;
    guide.style.left = Math.max(6, left) + "px";
    guide.style.top = Math.max(6, top) + "px";
  }
  function show() {
    guide.dataset.visible = "";
    place();
    window.addEventListener("resize", place);
    window.addEventListener("scroll", place, true);
  }
  function hide() {
    delete guide.dataset.visible;
    window.removeEventListener("resize", place);
    window.removeEventListener("scroll", place, true);
  }
  link.addEventListener("focus", show);
  link.addEventListener("blur", hide);
  link.addEventListener("mouseenter", show);
  link.addEventListener("mouseleave", hide);
  link.addEventListener("keydown", event => { if (event.key === "Escape") hide(); });
  return () => { if (guide.hasAttribute("data-visible")) place(); };
}

function boardTab(marker) {
  const id = marker.dataset.counts;
  const link = marker.closest("a");
  const guide = link.previousElementSibling;
  const place = tooltip(link, guide);
  const key = "canai.board.seen." + id;
  let latest;
  let seen = {};
  let pageOnly = false;

  function update(remember = true) {
    if (!latest) return;
    try {
      if (!pageOnly) seen = JSON.parse(localStorage.getItem(key)) ?? {};
    } catch {
      // Start with the first snapshot if storage is unavailable or unreadable.
    }
    const visiting = !document.hidden
      && document.querySelector("main[data-board-id]")?.dataset.boardId === id
      && !document.getElementById("ticket-load-error");
    // The first snapshot establishes a baseline. Missing investigation data is not a change.
    const tickets = latest.tickets ?? seen.tickets;
    const investigations = latest.investigations ?? seen.investigations;
    const ticketChange = tickets !== seen.tickets;
    const chatChange = investigations !== seen.investigations;
    const changed = !visiting && ((ticketChange && !!seen.tickets)
      || (chatChange && !!seen.investigations));
    if (remember && !changed && (ticketChange || chatChange)) {
      seen = { tickets, investigations };
      try {
        if (!pageOnly) localStorage.setItem(key, JSON.stringify(seen));
      } catch {
        pageOnly = true;
      }
    }
    marker.hidden = guide.querySelector("strong").hidden = !changed;
    place();
  }
  window.addEventListener("storage", event => {
    if (event.key === key || event.key === null) update(false);
  });
  document.addEventListener("visibilitychange", () => update());
  return values => {
    if (!values[id]) return;
    latest = values[id];
    for (const cell of guide.querySelectorAll("[data-count]")) {
      cell.textContent = latest[cell.dataset.count];
    }
    update();
  };
}

const tabs = Array.from(document.querySelectorAll("[data-counts]"), boardTab);
function display(values) {
  for (const tab of tabs) tab(values);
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
