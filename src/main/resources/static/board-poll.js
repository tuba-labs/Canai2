import { setupRunningToggle } from "./board-layout.js";

const board = document.querySelector("main[data-board-id]");
const applyRunningVisibility = setupRunningToggle(board);
const warning = document.getElementById("board-poll-warning");
const interval = 5000;
let pending = false;

function updateBoard(html) {
  const page = new DOMParser().parseFromString(html, "text/html");
  const next = page.querySelector("main[data-board-id]");
  const regions = ["#board-overview", ".board-running", ".lanes"];
  if (next?.dataset.boardId !== board.dataset.boardId ||
      regions.some(selector => !next.querySelector(selector)) ||
      next.querySelectorAll(".lanes > .lane").length !== 3) {
    throw new Error("Incomplete board response");
  }

  applyRunningVisibility(next);
  const toggleFocused = document.activeElement.id === "running-toggle";
  for (const details of board.querySelectorAll("details[open]")) {
    const replacement = page.getElementById(details.id);
    if (replacement) replacement.open = true;
  }
  const selection = ".manual-selection input";
  const checked = new Set(Array.from(board.querySelectorAll(selection + ":checked"), box => box.value));
  for (const box of next.querySelectorAll(selection)) {
    box.checked = checked.has(box.value);
  }
  board.querySelector("#ticket-load-error")?.remove();
  for (const selector of regions) {
    const current = board.querySelector(selector);
    const replacement = next.querySelector(selector);
    if (!current) board.append(replacement);
    else if (!current.isEqualNode(replacement)) current.replaceWith(replacement);
  }
  if (toggleFocused) board.querySelector("#running-toggle")?.focus({ preventScroll: true });
}

async function refresh() {
  if (pending) return;
  pending = true;
  try {
    const response = await fetch(window.location.pathname, {
      cache: "no-store",
      redirect: "error",
      signal: AbortSignal.timeout(interval - 500)
    });
    if (!response.ok) throw new Error("Board refresh failed");
    updateBoard(await response.text());
    warning.hidden = true;
  } catch {
    warning.hidden = false;
  } finally {
    pending = false;
  }
}

window.setInterval(refresh, interval);
