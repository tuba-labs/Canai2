// Browser-local state. Only opaque IDs are retained, never chat text or files.
const fallback = new Map();
const prefix = board => "canai.board." + board + ".investigations.";
const key = (board, chat) => prefix(board) + chat + ".seen";

function read(name) {
  if (fallback.has(name)) return fallback.get(name);
  try { return localStorage.getItem(name); }
  catch { return fallback.get(name); }
}

function write(name, value) {
  try {
    localStorage.setItem(name, value);
    fallback.delete(name);
  } catch { fallback.set(name, value); }
}

function seen(board, chat) {
  return new Set((read(key(board, chat)) || "").split(",").filter(Boolean));
}

function attention(answers, suggestions) {
  const labels = [];
  if (answers) labels.push(answers === 1 ? "1 unseen answer" : answers + " unseen answers");
  if (suggestions) labels.push(suggestions === 1
    ? "1 pending ticket suggestion" : suggestions + " pending ticket suggestions");
  return labels.join(" · ") || "0 unseen answers";
}

export function investigationColumn(board) {
  const id = board.dataset.boardId;
  for (const item of board.querySelectorAll("[data-trashed-chat]")) {
    forgetReplies(id, item.dataset.trashedChat);
  }
  const hiddenKey = prefix(id) + "hidden";
  function render(root) {
    const toggle = root.querySelector("#toggle-investigations");
    const lane = root.querySelector("#investigations-lane");
    if (!toggle || !lane) return;
    lane.hidden = read(hiddenKey) === "true";
    toggle.setAttribute("aria-expanded", String(!lane.hidden));
    toggle.hidden = false;
    toggle.title = lane.hidden ? "Show investigations" : "Hide investigations";
    let answers = 0;
    let suggestions = 0;
    for (const badge of lane.querySelectorAll("[data-chat]")) {
      const viewed = seen(id, badge.dataset.chat);
      const count = (badge.dataset.answers || "").split(",").filter(answer => answer && !viewed.has(answer)).length;
      const waiting = Number(badge.dataset.suggestions || 0);
      badge.hidden = !count && !waiting;
      badge.textContent = attention(count, waiting);
      answers += count;
      suggestions += waiting;
    }
    const total = answers + suggestions;
    toggle.classList.toggle("has-unread", total > 0);
    const badge = toggle.querySelector("b");
    badge.textContent = String(total);
    badge.setAttribute("aria-label", attention(answers, suggestions));
  }
  board.addEventListener("click", event => {
    const button = event.target.closest("#toggle-investigations");
    if (!button) return;
    write(hiddenKey, button.getAttribute("aria-expanded"));
    render(board);
  });
  window.addEventListener("storage", event => {
    if (!event.key || event.key.startsWith(prefix(id))) render(board);
  });
  window.addEventListener("pageshow", () => render(board));
  return { render };
}

export function forgetReplies(board, chat) {
  const name = key(board, chat);
  fallback.delete(name);
  try { localStorage.removeItem(name); }
  catch { /* Storage is unavailable. */ }
}

export function watchReplies(board, chat, transcript) {
  const observer = new IntersectionObserver(entries => {
    if (document.visibilityState !== "visible") return;
    const ids = seen(board, chat);
    const previous = ids.size;
    for (const entry of entries) {
      if (entry.isIntersecting && entry.intersectionRect.height > 0 && entry.target.isConnected) {
        ids.add(entry.target.dataset.answer);
        observer.unobserve(entry.target);
      }
    }
    if (ids.size !== previous) write(key(board, chat), [...ids].join(","));
  });
  function observe() {
    observer.disconnect();
    if (document.visibilityState === "visible") {
      for (const reply of transcript.querySelectorAll("[data-answer]")) observer.observe(reply);
    }
  }
  document.addEventListener("visibilitychange", observe);
  return observe;
}
