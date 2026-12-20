import { frozen, mutate } from "./restart.js";
import { setupTestApproval } from "./test-approval.js";
import { setupRunningToggle } from "./board-layout.js";
import { updateProgressTitles } from "./board-progress.js";
import { setupTicketSelection } from "./board-selection.js";
import { setupTicketFilter } from "./board-filter.js";
import { investigationColumn } from "./investigation-visibility.js";
import { boardNotifications } from "./notification-events.js";
import { setupSounds } from "./notification-sounds.js";

const board = document.querySelector("main[data-board-id]");
updateProgressTitles(board);
const applyRunningVisibility = setupRunningToggle(board);
const applyTicketFilter = setupTicketFilter(board, setupTicketSelection(board));
setupTestApproval(board, mutate);
const column = investigationColumn(board);
column.render(board);
const notifyChanges = boardNotifications(board, setupSounds());
const warning = document.getElementById("board-poll-warning");
const warningMessage = warning.textContent.trim();
const relativeTime = new Intl.RelativeTimeFormat("en");
const interval = 5000;
let lastRead = board.querySelector(".lanes") ? Date.now() : null;
let pending = false;

function readAge() {
  const seconds = Math.max(0, Math.floor((Date.now() - lastRead) / 1000));
  if (seconds < 60) return relativeTime.format(-seconds, "second");
  if (seconds < 3600) return relativeTime.format(-Math.floor(seconds / 60), "minute");
  if (seconds < 86400) return relativeTime.format(-Math.floor(seconds / 3600), "hour");
  return relativeTime.format(-Math.floor(seconds / 86400), "day");
}

function updateWarning() {
  if (warning.hidden) return;
  const detail = lastRead === null
    ? "No successful read yet." : `Last successful read ${readAge()}.`;
  const message = `${warningMessage} ${detail}`;
  if (warning.textContent !== message) warning.textContent = message;
}

function successfulRead() {
  lastRead = Date.now();
  // Elapsed time changes even when the server returns an unchanged board.
  updateProgressTitles(board, lastRead);
  warning.hidden = true;
}

function restoreCards(next) {
  const cards = new Map(Array.from(board.querySelectorAll("[data-board-card]"),
    card => [card.dataset.boardCard, card]));
  for (const slot of next.querySelectorAll("[data-reuse-card]")) {
    const id = slot.dataset.reuseCard;
    const card = cards.get(id);
    if (!card) {
      // A partial response is unusable without its base. Ask for a full view on the next tick.
      delete board.dataset.boardRevision;
      throw new Error("Missing ticket in board revision");
    }
    slot.replaceWith(card.cloneNode(true));
    cards.delete(id);
  }
}

async function updateBoard(html) {
  const page = new DOMParser().parseFromString(html, "text/html");
  const instance = page.getElementById("restart-notice")?.dataset.instance;
  const currentInstance = () => !frozen() &&
    instance === document.getElementById("restart-notice").dataset.instance;
  if (!currentInstance()) return;
  const next = page.querySelector("main[data-board-id]");
  const regions = ["#board-overview", ".board-running", ".lanes"];
  if (next?.dataset.boardId !== board.dataset.boardId ||
      regions.some(selector => !next.querySelector(selector)) ||
      !["INVESTIGATIONS", "TODO", "NEEDS_INPUT", "MANUAL_TEST"]
        .every(stage => next.querySelector('.lanes > [data-stage="' + stage + '"]'))) {
    throw new Error("Incomplete board response");
  }

  restoreCards(next);
  if (!await applyTicketFilter(next, currentInstance)) return;
  applyRunningVisibility(next);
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
  board.dataset.boardRevision = next.dataset.boardRevision || "";
  successfulRead();
}

async function refresh() {
  if (pending || frozen()) {
    updateWarning();
    return;
  }
  pending = true;
  try {
    const revision = board.dataset.boardRevision;
    const response = await fetch(window.location.pathname, {
      cache: "no-store",
      headers: revision ? { "X-Canai-Board-Revision": revision } : {},
      redirect: "error",
      signal: AbortSignal.timeout(interval - 500)
    });
    if (!response.ok) throw new Error("Board refresh failed");
    if (response.status === 204) {
      if (!frozen()) successfulRead();
    } else {
      await updateBoard(await response.text());
    }
  } catch {
    warning.hidden = lastRead !== null && Date.now() - lastRead < 30000;
  } finally {
    pending = false;
    updateWarning();
  }
}

window.addEventListener("canai-connected", refresh);
window.setInterval(refresh, interval);
