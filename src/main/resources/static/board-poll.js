import { restarting, observeRestart, mutate, MutationBlocked } from "./restart.js";
import { connectionDiagnostics } from "./connection-diagnostics.js";
import { setupBoardActions } from "./board-actions.js";
import { setupRunningToggle } from "./board-layout.js";
import { announceActivity, updateProgressTitles } from "./board-progress.js";
import { setupWhip } from "./board-whip.js";
import { setupTicketSelection } from "./board-selection.js";
import { setupTicketFilter } from "./board-filter.js";
import { setupTicketTooltips, removeTicketTooltip } from "./board-tooltip.js";
import { investigationColumn } from "./investigation-visibility.js";
import { boardNotifications, deploymentNotifications } from "./notification-events.js";
import { setupSounds } from "./notification-sounds.js";
import { watchView } from "./live-view.js";
import {
  checkActivity, displayCurrent, displayPaused, onBoardRefresh, recoveryPending, refreshBoard,
  resumeBoard
} from "./board-updates.js";

const board = document.querySelector("main[data-board-id]");
updateProgressTitles(board);
const applyRunningVisibility = setupRunningToggle(board);
const refreshWhip = setupWhip(board);
setupTicketTooltips(board);
const applyTicketFilter = setupTicketFilter(board, setupTicketSelection(board));
setupBoardActions(board, mutate);
const column = investigationColumn(board);
column.render(board);
const notify = setupSounds();
const notifyChanges = boardNotifications(board, notify);
const deployments = deploymentNotifications(board, notify);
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
  const progress = board.querySelector("#deployment-progress");
  deploying = true;
  cancelRead();
  button.disabled = true;
  progress.hidden = false;
  document.dispatchEvent(new Event("canai-deployment"));
  status.textContent = "Requesting deployment…";
  try {
    const response = await mutate(button.dataset.url, {
      method: "POST", progress: "Requesting deployment…", trigger: button,
      body: new URLSearchParams({ ticketToken: "" }),
      signal: AbortSignal.timeout(15000)
    });
    if (!response.ok) throw new Error();
    const result = await response.json();
    deployments.requested(result);
    status.textContent = result.message;
    progress.hidden = !result.running;
    button.disabled = !result.available;
  } catch (failure) {
    progress.hidden = true;
    status.textContent = failure instanceof MutationBlocked ? failure.message
      : "Request unconfirmed. Check deployment status before retrying.";
  } finally {
    deploying = false;
    document.dispatchEvent(new Event("canai-deployment"));
    // Even a failed submission may have changed both the button and the server state.
    delete board.dataset.boardRevision;
    live.reconnect();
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
  displayCurrent();
  diagnostics.recovered();
  lastRead = Date.now();
  // Elapsed time changes even when the server returns an unchanged board.
  updateProgressTitles(board, lastRead);
  warning.hidden = true;
  delete board.dataset.resume;
  document.dispatchEvent(new Event("canai-board-rendered"));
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
    removeTicketTooltip(copy);
    slot.replaceWith(copy);
    cards.delete(id);
  }
}

function replacementFocus(page) {
  const active = document.activeElement;
  if (!board.contains(active)) return;
  if (active.id) return page.getElementById(active.id);
  const card = active.closest("[data-board-card]");
  const scope = card || active.closest("details[id], [id], [data-stage]");
  if (!scope) return;
  const next = card ? page.querySelector('[data-board-card="' + card.dataset.boardCard + '"]')
    : scope.id ? page.getElementById(scope.id)
    : page.querySelector('[data-stage="' + scope.dataset.stage + '"]');
  return Array.from(next?.querySelectorAll(active.localName) || []).find(item =>
    item.name === active.name && item.href === active.href && item.type === active.type &&
    (item.type === "checkbox" || item.value === active.value) &&
    item.getAttribute("aria-label") === active.getAttribute("aria-label"));
}

async function updateBoard(html, current, sourceInstance, explicit = false) {
  const page = new DOMParser().parseFromString(html, "text/html");
  const instance = sourceInstance ?? page.getElementById("restart-notice")?.dataset.instance;
  const currentInstance = () => current() &&
    instance === document.getElementById("restart-notice").dataset.instance;
  if (!currentInstance()) throw new Error("Board instance changed");
  const next = page.querySelector("main[data-board-id]");
  const regions = ["#board-overview", ".board-scroll > .board-running", ".lanes", ".board-bottom"];
  if (next?.dataset.boardId !== board.dataset.boardId ||
      regions.some(selector => !next.querySelector(selector)) ||
      !["INVESTIGATIONS", "TODO", "NEEDS_INPUT", "MANUAL_TEST"]
        .every(stage => next.querySelector('.lanes > [data-stage="' + stage + '"]'))) {
    throw new Error("Incomplete board response");
  }

  restoreCards(next);
  if (sourceInstance) {
    const token = board.querySelector("[name=ticketToken]")?.value;
    for (const field of next.querySelectorAll("[name=ticketToken]")) field.value = token || "";
    const lens = board.querySelector('[aria-label="CBM Lens"]');
    if (lens) next.querySelector(".board-project-actions")?.prepend(lens.cloneNode(true));
  }
  // A local keystroke can supersede a filter worker. Finish this delta with the new filter
  // before applying the next one, which may reference cards introduced here.
  while (currentInstance() && !await applyTicketFilter(next, currentInstance)) {
    if (!sourceInstance && !explicit) return;
  }
  if (!currentInstance()) return;
  applyRunningVisibility(next);
  const focused = document.activeElement;
  const replacement = replacementFocus(page);
  for (const details of board.querySelectorAll("details[open]")) {
    const replacement = page.getElementById(details.id);
    if (replacement) replacement.open = true;
  }
  column.render(next);
  announceActivity(board, next);
  notifyChanges(next);
  deployments.update(next);
  board.querySelector("#ticket-load-error")?.remove();
  for (const selector of regions) {
    const current = board.querySelector(selector);
    const replacement = next.querySelector(selector);
    if (!current) board.querySelector(".board-scroll").append(replacement);
    else if (current.isEqualNode(replacement)) continue;
    else if (selector === ".board-bottom") {
      // Keep the scroll container in place as running progress changes.
      current.replaceChildren(...replacement.childNodes);
    } else current.replaceWith(replacement);
  }
  refreshWhip();
  if (!focused.isConnected) replacement?.focus({ preventScroll: true });
  board.dataset.boardRevision = next.dataset.boardRevision || "";
  successfulRead();
}

async function refresh() {
  if (!live.polling()) return updateProgressTitles(board, Date.now());
  if (pending || restarting() || deploying || recoveryPending()) {
    updateWarning();
    return;
  }
  const start = Date.now();
  const request = new AbortController();
  pending = request;
  const timeout = setTimeout(() => request.abort(new DOMException("Board timeout", "TimeoutError")),
    interval - 500);
  const polling = live.fallback();
  const current = () => pending === request && !restarting() && polling();
  let response;
  try {
    const revision = board.dataset.boardRevision;
    response = await fetch(window.location.pathname + window.location.search, {
      cache: "no-store",
      headers: { "X-Canai-Board": "poll",
        ...revision && { "X-Canai-Board-Revision": revision } },
      redirect: "error",
      signal: request.signal
    });
    if (!current()) return;
    observeRestart(response);
    if (!current()) return;
    if (displayPaused(response)) return;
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

const creation = new URLSearchParams(window.location.search).get("creation");
let rendering;
const live = watchView("board:" + board.dataset.boardId + (creation ? ":" + creation : ""),
  (data, init, current) => {
    if (init) {
      cancelRead();
      rendering = Promise.resolve();
    }
    rendering = rendering.then(() => {
      if (current() && !deploying && !restarting()) {
        return updateBoard(data.html, () => current() && !deploying && !restarting(), data.instance);
      }
    });
    return rendering;
  });

function check() {
  if (deploying) return;
  // Keep the live delta base, including updates still waiting for the filter worker.
  if (live.checkConnection()) return checkActivity();
  refresh();
}

async function reconnect() {
  if (restarting() || deploying) throw new Error("Board unavailable");
  cancelRead();
  live.retire();
  const request = pending = new AbortController();
  const current = () => pending === request && !restarting() && !deploying;
  try {
    const response = await refreshBoard(window.location.pathname + window.location.search, request.signal);
    observeRestart(response);
    if (!current() || !response.ok || response.status === 204) throw new Error();
    await updateBoard(await response.text(), current, null, true);
    if (!current()) throw new Error();
  } finally {
    if (pending === request) pending = null;
  }
}

onBoardRefresh({ check, reconnect });

if (board.dataset.resume) resumeBoard();

window.addEventListener("canai-restarting", cancelRead);
window.addEventListener("canai-connected", () => {
  cancelRead();
  if (typeof SharedWorker !== "function") refresh();
});
window.setInterval(refresh, interval);
