import { guardForms } from "./restart-forms.js";

const notice = document.getElementById("restart-notice");
const state = notice.dataset;
const tokens = ["ticketToken", "settingsToken", "connectionToken", "token"];
const aiActions = '#ticket-rewrite, #model-pricing button[type=button], #send, #suggest, '
  + '#ticket-options button[value=suggest], [data-retry-message], #compact-context, '
  + '[data-rewrite-fact], [data-ask], #category-discovery button';
const writes = 'form[method=post] button[type=submit], #chat-menu button, #stop, '
  + '.ticket-proposals [data-register], [data-add-category]';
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
  return state.phase === "RESTARTING" || state.phase === "OFFLINE";
}

function blocked(ai) {
  return frozen() || (ai && state.phase === "AI");
}

// Leave each editor's own validation, disabled state and local editing commands intact.
function markButtons() {
  for (const button of document.querySelectorAll(aiActions + ", " + writes)) {
    if (blocked(button.matches(aiActions))) {
      button.dataset.restartBlocked = "";
      button.setAttribute("aria-disabled", "true");
    } else if (button.hasAttribute("data-restart-blocked")) {
      button.removeAttribute("data-restart-blocked");
      button.removeAttribute("aria-disabled");
    }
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
  const ai = event.target.id === "composer" || event.target.id === "category-discovery" ||
    (event.target.closest("#ticket-options") && event.submitter?.value !== "cancel");
  if ((ai || event.target.method === "post") && blocked(ai)) prevent(event);
}, true);

function show(phase, heading, detail) {
  const changed = state.phase !== phase;
  state.phase = phase;
  notice.hidden = !heading;
  if (notice.querySelector("strong").textContent !== heading) {
    notice.querySelector("strong").textContent = heading;
  }
  if (notice.querySelector("span").textContent !== detail) {
    notice.querySelector("span").textContent = detail;
  }
  if (changed) markButtons();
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
  return { notice: await response.json(), token: response.headers.get("X-Canai-Token") };
}

async function session() {
  // A status response alone cannot recover a failed token renewal.
  renewSession = true;
  // Serialize new servlet session cookies across tabs waking up together.
  const renew = () => read(state.session);
  const next = await (navigator.locks ? navigator.locks.request("canai-session", renew) : renew());
  installToken(next.token);
  renewSession = false;
  return next;
}

async function check(forWrite) {
  clearTimeout(timer);
  try {
    let next = forWrite || renewSession ? await session() : await read(state.status);
    if (!next.token && next.notice.status.instance !== state.instance) {
      next = await session();
    }
    const { status, heading, detail } = next.notice;
    const reconnect = status.instance !== state.instance || frozen();
    unavailable = null;
    state.instance = status.instance;
    show(status.phase, heading, detail);
    window.dispatchEvent(new CustomEvent("canai-status", { detail: status }));
    delay = status.phase === "NORMAL" ? 3000 : 1000;
    if (reconnect && !frozen()) window.dispatchEvent(new Event("canai-connected"));
  } catch (failure) {
    unavailable = failure instanceof MutationBlocked ? failure
      : new MutationBlocked(failure?.name === "TimeoutError" ? "timeout" : "unavailable",
        "Canai unavailable");
    if (unavailable.reason === "restart") {
      show("RESTARTING", "Canai is restarting", unavailable.message);
    } else if (state.phase !== "RESTARTING") {
      show("OFFLINE", "Reconnecting to Canai", "Changes are paused until the connection returns.");
    }
    delay = Math.min(10000, delay * 2);
  } finally {
    timer = setTimeout(refresh, delay);
  }
}

function refresh() {
  if (!checking) checking = check(false).finally(() => { checking = null; });
  return checking;
}

// Only GETs reconnect. An uncertain POST must never be sent a second time.
export async function mutate(url, options, ai = false) {
  while (checking) await checking;
  if (!blocked(ai)) {
    checking = check(true).finally(() => { checking = null; });
    await checking;
  }
  if (blocked(ai)) {
    if (unavailable?.reason === "restart" || state.phase === "OFFLINE") throw unavailable;
    throw new MutationBlocked("restart", notice.querySelector("span").textContent);
  }
  const body = options.body;
  if (body instanceof FormData || body instanceof URLSearchParams) {
    for (const name of tokens) {
      if (body.has(name)) body.set(name, token);
    }
  }
  if (options.headers?.["X-Canai-Token"]) options.headers["X-Canai-Token"] = token;
  try {
    const response = await fetch(url, { ...options, redirect: "error" });
    if (response.headers.has("X-Canai-Restart") || response.status === 403) refresh();
    return response;
  } catch (failure) {
    if (failure.name !== "AbortError") refresh();
    throw failure;
  }
}

guardForms(mutate, refresh);
markButtons();
new MutationObserver(() => {
  if (state.phase !== "NORMAL") markButtons();
}).observe(document.querySelector("main") ?? document.body, { childList: true, subtree: true });
document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
window.addEventListener("pageshow", () => refresh());
timer = setTimeout(refresh, 1000);
