import { guardForms } from "./restart-forms.js";
import { beginModal } from "./modal-progress.js";
import { withProgress } from "./request-progress.js";
import { sharedStatus } from "./shared-status.js";
import { connectionDiagnostics } from "./connection-diagnostics.js";

const notice = document.getElementById("restart-notice");
const state = notice.dataset;
const tokens = ["ticketToken", "settingsToken", "connectionToken", "token"];
const aiActions = '#ticket-rewrite, #model-pricing button[type=button], #send, #suggest, '
  + '#ticket-options button[value=suggest], #draft-now, '
  + '[data-retry-message], #compact-context, '
  + '[data-rewrite-fact], [data-split-facts], button[value=UPDATE_KNOWLEDGE], [data-ask], #category-discovery button, '
  + '#generate-audit button, #discover-products, #generate-summaries, #retry-summaries';
const writes = 'form[method=post] button:is([type=submit], :not([type])), '
  + '#chat-menu button, #stop, #deploy-now, #retry-failed, [data-card-retry], '
  + '#test-approval [value=retry], #test-approval [value=confirm], '
  + '#upgrade-agent, .ticket-proposals [data-register], [data-add-category]';
const diagnostics = connectionDiagnostics("Canai availability");
let failures = 0;
let lastCheck = -1;
let restartGeneration = 0;
let delay = 1000;
let timer;
let checking;
let token;
let unavailable;
let renewSession = false;

// Thrown only before the write fetch. Other fetch failures have no delivery guarantee.
export class MutationBlocked extends Error {
  constructor(reason, message, status) {
    super(message);
    this.reason = reason;
    this.status = status;
  }
}

export function frozen() {
  return restarting() || state.phase === "OFFLINE";
}

export function restarting() {
  return state.phase === "RESTARTING";
}

export function observeRestart(response) {
  if (response.headers.get("X-Canai-Restart") !== "RESTARTING") return;
  restartGeneration++;
  lastCheck = Date.now();
  show("RESTARTING", "Canai is restarting", "Changes are paused until Canai restarts.");
  refresh();
}

export function blocked(ai) {
  return frozen() || (ai && (state.aiPaused === "true" || state.phase === "AI"));
}

function blockReason() {
  if (restarting()) return "Canai is restarting. Try again after it reconnects.";
  if (state.phase === "OFFLINE") return "Connection lost. Try again when Canai reconnects.";
  return "New AI requests are paused while Canai prepares to restart.";
}

// Board refreshes can clone a blocked card. Keep its original hint on the button.
function temporaryTitle(button, reason) {
  if (reason) {
    button.dataset.restartTitle ??= button.title;
    if (button.title !== reason) button.title = reason;
  } else if (button.hasAttribute("data-restart-title")) {
    if (button.dataset.restartTitle) button.title = button.dataset.restartTitle;
    else button.removeAttribute("title");
    delete button.dataset.restartTitle;
  }
}

// Leave each editor's own validation, disabled state and local editing commands intact.
function markButtons() {
  for (const button of document.querySelectorAll(aiActions + ", " + writes)) {
    if (blocked(button.matches(aiActions))) {
      button.dataset.restartBlocked = "";
      button.setAttribute("aria-disabled", "true");
      temporaryTitle(button, blockReason());
    } else if (button.hasAttribute("data-restart-blocked")) {
      button.removeAttribute("data-restart-blocked");
      button.removeAttribute("aria-disabled");
      temporaryTitle(button, "");
    }
  }
  markServiceButtons();
}

// Deployment and upgrade can still be busy after the restart guard lifts.
function markServiceButtons() {
  if (frozen()) return;
  const services = [["deploy-now", "deployment-status"], ["upgrade-agent", "upgrade-progress"]];
  for (const [id, status] of services) {
    const button = document.getElementById(id);
    if (!button) continue;
    const reason = button.disabled ? document.getElementById(status)?.textContent.trim() : "";
    temporaryTitle(button, reason);
  }
}

function prevent(event) {
  event.preventDefault();
  event.stopImmediatePropagation();
}

document.addEventListener("click", event => {
  if (event.target.closest("[data-restart-blocked]")) prevent(event);
}, true);
document.addEventListener("submit", event => {
  const ai = event.submitter?.value === "UPDATE_KNOWLEDGE" ||
    (event.target.id === "composer" && !event.target.closest("#ticket-comments")) ||
    event.target.id === "category-discovery" ||
    event.target.id === "generate-audit" ||
    (event.target.closest("#ticket-options") && event.submitter?.value !== "cancel");
  if ((ai || event.target.method === "post") && blocked(ai)) prevent(event);
}, true);

function show(phase, heading, detail, aiPaused = false) {
  const changed = state.phase !== phase;
  const pauseChanged = state.aiPaused !== String(aiPaused);
  state.phase = phase;
  state.aiPaused = String(aiPaused);
  notice.hidden = !heading;
  if (notice.querySelector("strong").textContent !== heading) {
    notice.querySelector("strong").textContent = heading;
  }
  if (notice.querySelector("span").textContent !== detail) {
    notice.querySelector("span").textContent = detail;
  }
  if (changed || pauseChanged) markButtons();
  if (changed && restarting()) window.dispatchEvent(new Event("canai-restarting"));
}

function installToken(next) {
  if (!next) throw new Error("Session unavailable");
  token = next;
  for (const input of document.querySelectorAll('input[type=hidden]')) {
    if (tokens.includes(input.name)) input.value = token;
  }
  for (const page of document.querySelectorAll(".investigation")) page.dataset.token = token;
}

async function read(url) {
  const response = await fetch(url, {
    cache: "no-store", redirect: "error", signal: AbortSignal.timeout(4500)
  });
  if (!response.ok) {
    if (response.headers.has("X-Canai-Restart")) {
      const detail = await response.text().catch(() => "");
      throw new MutationBlocked("restart", detail || "Canai is restarting.", response.status);
    }
    throw new MutationBlocked("unavailable", "Canai unavailable", response.status);
  }
  const notice = await response.json();
  if (!notice?.status?.instance ||
      !["NORMAL", "TICKETS", "AI", "RESTARTING"].includes(notice.status.phase)) {
    throw new Error("Invalid availability response");
  }
  return { notice, token: response.headers.get("X-Canai-Token"),
    display: response.headers.get("X-Canai-Display") };
}

async function session() {
  // A status response alone cannot recover a failed token renewal.
  renewSession = true;
  // Serialize new servlet session cookies across tabs waking up together.
  const renew = () => read(state.session);
  const next = await (navigator.locks ? navigator.locks.request("canai-session", renew) : renew());
  installToken(next.token);
  if (next.display && next.display !== state.displayScope) {
    state.displayScope = next.display;
    next.displayChanged = true;
  }
  renewSession = false;
  return next;
}

function blockedRequest(failure) {
  if (failure instanceof MutationBlocked) return failure;
  return new MutationBlocked(failure?.name === "TimeoutError" ? "timeout" : "unavailable",
    "Canai unavailable");
}

async function statusRead() {
  const start = Date.now();
  try {
    const { notice } = await read(state.status);
    return { start, notice };
  } catch (failure) {
    const { reason, status } = blockedRequest(failure);
    return { start, reason, status };
  }
}

const background = sharedStatus(statusRead, result => {
  if (checking || renewSession || !Number.isFinite(result?.start)) return;
  const age = Date.now() - result.start;
  if (result.start <= lastCheck || age < 0 || age >= 5000) return;
  if (result.reason && !["timeout", "unavailable", "restart"].includes(result.reason)) return;
  refresh(result);
});

async function check(forWrite, shared) {
  clearTimeout(timer);
  const generation = restartGeneration;
  let start = Date.now();
  try {
    let next;
    if (forWrite || (renewSession && !restarting())) {
      next = await session();
    } else {
      next = shared ?? await background();
      if (!next) {
        start = null;
        delay = 5000;
        return;
      }
      start = next.start;
      if (next.reason) {
        throw new MutationBlocked(next.reason,
          next.reason === "restart" ? "Canai is restarting." : "Canai unavailable", next.status);
      }
      if ((renewSession || next.notice.status.instance !== state.instance) &&
          next.notice.status.phase !== "RESTARTING") {
        next = await session();
      }
    }
    if (generation !== restartGeneration) return;
    const { status, heading, detail } = next.notice;
    const reconnect = next.displayChanged || failures > 0 ||
      status.instance !== state.instance || frozen();
    failures = 0;
    diagnostics.recovered();
    unavailable = null;
    if (status.phase !== "RESTARTING") state.instance = status.instance;
    show(status.phase, heading, detail, status.aiPaused);
    window.dispatchEvent(new CustomEvent("canai-status", { detail: status }));
    delay = status.phase === "NORMAL" && !status.aiPaused ? 3000 : 1000;
    if (reconnect && !frozen()) window.dispatchEvent(new Event("canai-connected"));
  } catch (failure) {
    unavailable = blockedRequest(failure);
    diagnostics.failed(start, unavailable.status, unavailable.reason);
    failures++;
    if (unavailable.reason === "restart") {
      show("RESTARTING", "Canai is restarting", unavailable.message);
    } else if (failures >= 2 && !restarting()) {
      show("OFFLINE", "Reconnecting to Canai", "Changes are paused until the connection returns.");
    }
    delay = Math.min(10000, 1000 * 2 ** (failures - 1));
  } finally {
    if (start !== null) lastCheck = Date.now();
    if (restarting()) delay = 1000;
    timer = setTimeout(refresh, delay);
  }
}

function refresh(shared) {
  if (!checking) checking = check(false, shared).finally(() => { checking = null; });
  return checking;
}

export async function mutate(url, {
  localProgress, disposable, progress = "Submitting changes…", trigger, ...options
}, ai = false) {
  if (localProgress) return sendMutation(url, options, ai);
  if (disposable) return withProgress(bufferedMutation(url, options, ai));
  const { finish } = beginModal(progress, trigger);
  try {
    return await bufferedMutation(url, options, ai);
  } finally {
    finish();
  }
}

// Fetch resolves at headers. Streams and attachments own their progress separately.
async function bufferedMutation(url, options, ai) {
  const response = await sendMutation(url, options, ai);
  // Chrome can expose an empty stream for a network 204. Rebuilding such a response throws.
  if (!response.body || [204, 205, 304].includes(response.status)) return response;
  return new Response(await response.blob(), response);
}

// Only GETs reconnect. An uncertain POST must never be sent a second time.
async function sendMutation(url, options, ai) {
  while (checking) await checking;
  if (!blocked(ai)) {
    checking = check(true).finally(() => { checking = null; });
    await checking;
    if (unavailable) throw unavailable;
  }
  if (blocked(ai)) {
    if (unavailable?.reason === "restart" || state.phase === "OFFLINE") throw unavailable;
    throw new MutationBlocked("restart", notice.querySelector("span").textContent ||
      "New AI requests are paused. Try again when Canai is ready.");
  }
  // Explicit cancellation can arrive while the shared session check is pending.
  options.signal?.throwIfAborted();
  const body = options.body;
  if (body instanceof FormData || body instanceof URLSearchParams) {
    for (const name of tokens) {
      if (body.has(name)) body.set(name, token);
    }
  }
  if (options.headers?.["X-Canai-Token"]) options.headers["X-Canai-Token"] = token;
  try {
    const response = await fetch(url, { ...options, redirect: "error" });
    observeRestart(response);
    if (response.headers.has("X-Canai-Restart")
        || response.status === 403 && !response.headers.has("X-Canai-Forbidden")) refresh();
    return response;
  } catch (failure) {
    if (failure.name !== "AbortError") refresh();
    throw failure;
  }
}

guardForms(sendMutation, refresh);
markButtons();
new MutationObserver(() => {
  if (blocked(true)) markButtons();
  else markServiceButtons();
}).observe(document.querySelector("main") ?? document.body, { childList: true, subtree: true });
document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
window.addEventListener("pageshow", () => refresh());
window.addEventListener("online", () => refresh());
timer = setTimeout(refresh, 1000);
