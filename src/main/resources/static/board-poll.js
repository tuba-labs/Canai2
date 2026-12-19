import { frozen, mutate } from "./restart.js";
import { setupTestApproval } from "./test-approval.js";
import { setupRunningToggle } from "./board-layout.js";
import { setupTicketSelection } from "./board-selection.js";
import { investigationColumn } from "./investigation-visibility.js";
import { boardNotifications } from "./notification-events.js";
import { setupSounds } from "./notification-sounds.js";

const board = document.querySelector("main[data-board-id]");
const applyRunningVisibility = setupRunningToggle(board);
const applyTicketSelection = setupTicketSelection(board);
setupTestApproval(board, mutate);
const column = investigationColumn(board);
column.render(board);
const notifyChanges = boardNotifications(board, setupSounds());
const warning = document.getElementById("board-poll-warning");
const interval = 5000;
let pending = false;

function updateBoard(html) {
  const page = new DOMParser().parseFromString(html, "text/html");
  if (frozen() || page.getElementById("restart-notice")?.dataset.instance !==
      document.getElementById("restart-notice").dataset.instance) return;
  const next = page.querySelector("main[data-board-id]");
  const regions = ["#board-overview", ".board-running", ".lanes"];
  if (next?.dataset.boardId !== board.dataset.boardId ||
      regions.some(selector => !next.querySelector(selector)) ||
      !["INVESTIGATIONS", "TODO", "NEEDS_INPUT", "MANUAL_TEST"]
        .every(stage => next.querySelector('.lanes > [data-stage="' + stage + '"]'))) {
    throw new Error("Incomplete board response");
  }

  applyRunningVisibility(next);
  applyTicketSelection(next);
  const focused = document.activeElement.id;
  for (const details of board.querySelectorAll("details[open]")) {
    const replacement = page.getElementById(details.id);
    if (replacement) replacement.open = true;
  }
  column.render(next);
  notifyChanges(next);
  board.querySelector("#ticket-load-error")?.remove();
  for (const selector of regions) {
    const current = board.querySelector(selector);
    const replacement = next.querySelector(selector);
    if (!current) board.append(replacement);
    else if (!current.isEqualNode(replacement)) current.replaceWith(replacement);
  }
  if (focused === "running-toggle" || focused === "toggle-investigations") {
    document.getElementById(focused)?.focus({ preventScroll: true });
  }
}

async function refresh() {
  if (pending || frozen()) return;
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

window.addEventListener("canai-connected", refresh);
window.setInterval(refresh, interval);
