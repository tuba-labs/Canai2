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

// Keep all IDs tied at the newest instant. An older event can resurface after an archive.
function observe(previous, { at, events, dependencies, key }) {
  const instance = document.getElementById("restart-notice")?.dataset.instance;
  const ids = Object.keys(events);
  const blocked = Object.keys(dependencies);
  if (!previous) return { at, ids, blocked, key, instance };
  // A slower tab may still deliver the snapshot before the event. Only a restart can
  // expose an earlier active ticket in place of an archived one. Deleting a draft can
  // leave the publication empty.
  if (at && at < previous.at && instance === previous.instance) return previous;
  const newer = at > previous.at;
  const added = ids.find(id => newer || at === previous.at && !previous.ids.includes(id));
  if (!added && previous.pendingId && at === previous.at && instance === previous.instance
      && !ids.includes(previous.pendingId)) return previous;
  const input = blocked.find(id => !previous.blocked.includes(id));
  return {
    at: newer ? at : previous.at,
    ids: newer ? ids : added ? [...new Set([...previous.ids, ...ids])] : previous.ids,
    blocked, key,
    instance: newer ? instance : previous.instance,
    pendingId: added ?? (input ? undefined : previous.pendingId),
    pending: added ? events[added] : input ? dependencies[input] : previous.pending
  };
}

function boardTab(marker) {
  const id = marker.dataset.counts;
  const link = marker.closest("a");
  const guide = link.previousElementSibling;
  const action = guide.querySelector("[data-latest-action]");
  const deployment = document.getElementById("actions-" + id)?.querySelector(".menu-deployment");
  const currentBoard = document.querySelector("main[data-board-id]")?.dataset.boardId === id;
  let deploying = false;

  function updateDeployment() {
    if (!deployment) return;
    // The local lane also knows about a pending POST, ahead of navigation snapshots.
    const bar = currentBoard && document.getElementById("deployment-progress");
    deployment.hidden = bar ? bar.hidden : !deploying;
  }

  if (currentBoard) {
    document.addEventListener("canai-deployment", updateDeployment);
    document.addEventListener("canai-board-rendered", updateDeployment);
    updateDeployment();
  }
  const place = tooltip(link, guide);
  const key = "canai.board.seen." + id;
  let state;
  let pageOnly = false;

  function read() {
    if (pageOnly) return state;
    try {
      const saved = JSON.parse(localStorage.getItem(key));
      if (typeof saved?.at === "string" && Array.isArray(saved.ids)
          && Array.isArray(saved.blocked)) return saved;
    } catch {
      // Establish a baseline from the first valid snapshot.
    }
  }

  function update(snapshot) {
    const previous = read();
    state = snapshot ? observe(previous, snapshot) : previous;
    if (!state) return;
    const board = document.querySelector("main[data-board-id]");
    if (state.pending && !document.hidden && board?.dataset.boardId === id
        && !board.hasAttribute("data-resume") && !board.querySelector("#ticket-load-error")
        && board.querySelector(".lanes")
        && board.querySelector("#board-overview")?.dataset.boardEvents === state.key) {
      delete state.pending;
      delete state.pendingId;
    }
    if (!pageOnly) {
      try {
        const value = JSON.stringify(state);
        if (localStorage.getItem(key) !== value) localStorage.setItem(key, value);
      } catch {
        pageOnly = true;
      }
    }
    marker.hidden = guide.querySelector("strong").hidden = action.hidden = !state.pending;
    action.textContent = state.pending ? "Latest event: " + state.pending : "";
    place();
  }
  window.addEventListener("storage", event => {
    if (event.key === key || event.key === null) update();
  });
  document.addEventListener("visibilitychange", () => update());
  document.addEventListener("canai-board-rendered", () => update());
  update();
  return values => {
    const next = values[id];
    if (!next) return;
    deploying = next.deploying;
    updateDeployment();
    for (const cell of guide.querySelectorAll("[data-count]")) {
      cell.textContent = next[cell.dataset.count];
    }
    if (next.tickets?.key) update(next.tickets);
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
