import { restarting, observeRestart, mutate, MutationBlocked } from "./restart.js";
import { connectionDiagnostics } from "./connection-diagnostics.js";
import { setupBoardActions } from "./board-actions.js";
import { setupRunningToggle } from "./board-layout.js";
import { announceActivity, updateProgressTitles } from "./board-progress.js";
import { setupWhip } from "./board-whip.js";
import { setupTicketSelection } from "./board-selection.js";
import { setupTicketFilter } from "./board-filter.js";
import { investigationColumn } from "./investigation-visibility.js";
import { boardNotifications } from "./notification-events.js";
import { setupSounds } from "./notification-sounds.js";

const board = document.querySelector("main[data-board-id]");
updateProgressTitles(board);
const applyRunningVisibility = setupRunningToggle(board);
const refreshWhip = setupWhip(board);
const applyTicketFilter = setupTicketFilter(board, setupTicketSelection(board));
setupBoardActions(board, mutate);
const column = investigationColumn(board);
column.render(board);
const notifyChanges = boardNotifications(board, setupSounds());
const warning = document.getElementById("board-poll-warning");
const warningMessage = warning.textContent.trim();
const relativeTime = new Intl.RelativeTimeFormat("en");
const interval = 5000;
const diagnostics = connectionDiagnostics("Board refresh");
let lastRead = board.querySelector(".lanes") ? Date.now() : null;
let pending;
let deploying = false;

board.addEventListener("click", async event => {
  const button = event.target.closest("#deploy-now");
  if (!button || deploying || button.disabled) return;
  const status = board.querySelector("#deployment-status");
  deploying = true;
  cancelRead();
  button.disabled = true;
  status.textContent = "Requesting deployment…";
  try {
    const response = await mutate(button.dataset.url, {
      method: "POST", progress: "Requesting deployment…", trigger: button,
      body: new URLSearchParams({ ticketToken: "" }),
      signal: AbortSignal.timeout(15000)
    });
    if (!response.ok) throw new Error();
    const result = await response.json();
    status.textContent = result.message;
    button.disabled = !result.available;
  } catch (failure) {
    status.textContent = failure instanceof MutationBlocked ? failure.message
      : "Request unconfirmed. Check deployment status before retrying.";
  } finally {
    deploying = false;
    // Even a failed submission may have changed both the button and the server state.
    delete board.dataset.boardRevision;
  }
});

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
  diagnostics.recovered();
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
    const copy = card.cloneNode(true);
    copy.querySelector(".whip-bubble")?.remove();
    slot.replaceWith(copy);
    cards.delete(id);
  }
}

async function updateBoard(html, current) {
  const page = new DOMParser().parseFromString(html, "text/html");
  const instance = page.getElementById("restart-notice")?.dataset.instance;
  const currentInstance = () => current() &&
    instance === document.getElementById("restart-notice").dataset.instance;
  if (!currentInstance()) throw new Error("Board instance changed");
  const next = page.querySelector("main[data-board-id]");
  const regions = ["#board-overview", ".board-running", ".lanes"];
  if (next?.dataset.boardId !== board.dataset.boardId ||
      regions.some(selector => !next.querySelector(selector)) ||
      !["INVESTIGATIONS", "TODO", "NEEDS_INPUT", "MANUAL_TEST"]
        .every(stage => next.querySelector('.lanes > [data-stage="' + stage + '"]'))) {
    throw new Error("Incomplete board response");
  }

  restoreCards(next);
  if (!await applyTicketFilter(next, currentInstance) || !currentInstance()) return;
  applyRunningVisibility(next);
  const focused = document.activeElement.id;
  const candidateFocused = document.activeElement.matches("#candidate-filter input");
  const ticketMenu = document.activeElement.closest(".ticket-menu");
  for (const details of board.querySelectorAll("details[open]")) {
    const replacement = page.getElementById(details.id);
    if (replacement) replacement.open = true;
  }
  column.render(next);
  announceActivity(board, next);
  notifyChanges(next);
  board.querySelector("#ticket-load-error")?.remove();
  for (const selector of regions) {
    const current = board.querySelector(selector);
    const replacement = next.querySelector(selector);
    if (!current) board.append(replacement);
    else if (!current.isEqualNode(replacement)) current.replaceWith(replacement);
  }
  refreshWhip();
  if (candidateFocused) {
    board.querySelector("#candidate-filter input:checked")?.focus({ preventScroll: true });
  } else if (ticketMenu || focused.startsWith("retry-") ||
      ["running-toggle", "toggle-investigations", "whip-toggle", "deploy-now",
        "quick-register"]
        .includes(focused)) {
    document.getElementById(focused)?.focus({ preventScroll: true });
  }
  board.dataset.boardRevision = next.dataset.boardRevision || "";
  successfulRead();
}

async function refresh() {
  if (pending || restarting() || deploying) {
    updateWarning();
    return;
  }
  const start = Date.now();
  const request = new AbortController();
  pending = request;
  const timeout = setTimeout(() => request.abort(new DOMException("Board timeout", "TimeoutError")),
    interval - 500);
  const current = () => pending === request && !restarting();
  let response;
  try {
    const revision = board.dataset.boardRevision;
    response = await fetch(window.location.pathname + window.location.search, {
      cache: "no-store",
      headers: revision ? { "X-Canai-Board-Revision": revision } : {},
      redirect: "error",
      signal: request.signal
    });
    if (!current()) return;
    observeRestart(response);
    if (!current()) return;
    if (!response.ok) throw new Error("Board refresh failed");
    if (response.status === 204) {
      successfulRead();
    } else {
      await updateBoard(await response.text(), current);
    }
  } catch (failure) {
    if (!current()) return;
    diagnostics.failed(start, response?.status, failure.name === "TimeoutError" ? "timeout" : "failed");
    warning.hidden = lastRead !== null && Date.now() - lastRead < 30000;
  } finally {
    clearTimeout(timeout);
    if (pending === request) pending = null;
    updateWarning();
  }
}

function cancelRead() {
  pending?.abort();
  pending = null;
}

window.addEventListener("canai-restarting", cancelRead);
window.addEventListener("canai-connected", () => {
  cancelRead();
  refresh();
});
window.setInterval(refresh, interval);
