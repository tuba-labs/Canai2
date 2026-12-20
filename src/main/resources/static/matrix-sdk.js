import { mutate } from "./restart.js";

const panel = document.querySelector("#matrix-sdk");
const install = panel.querySelector("button");
const error = panel.querySelector("[role=alert]");
const progress = panel.querySelector("progress");
const status = panel.querySelector("[role=status]");
const help = panel.querySelector("#matrix-sdk-help");
const form = install.form;
const connect = form.querySelector('[value="CONNECT"]');
const sender = form.querySelector("#matrix-session");
const provider = form.querySelector("#provider");
let revision;
let pending;
let timer;

function reset(connectionError = "") {
  clearTimeout(timer);
  pending = null;
  revision = null;
  error.textContent = connectionError;
  error.hidden = !connectionError;
  install.hidden = help.hidden = false;
  progress.hidden = true;
  connect.textContent = "Connect";
  status.textContent = "";
  status.classList.remove("ready", "failed");
  if (provider.value === "Matrix") refresh();
}

function display(state) {
  revision = state.revision;
  progress.hidden = !state.running;
  if (state.percent) progress.value = state.percent;
  else progress.removeAttribute("value");
  install.disabled = state.running;
  install.hidden = help.hidden = state.ready;
  error.hidden = state.ready || !error.textContent;
  status.classList.toggle("ready", state.ready);
  status.classList.toggle("failed", !state.running && !state.ready && !!state.message);
  let text = state.message;
  if (state.running && state.percent) text += " " + state.percent + "%";
  const retry = state.ready && error.textContent;
  if (retry && ["password", "token"].includes(sender.value)) {
    text += sender.value === "password" ? " Re-enter your password." : " Re-enter your access token.";
  }
  status.textContent = text;
  connect.textContent = retry ? "Retry connection" : "Connect";
  if (state.running) timer = setTimeout(refresh, 1200);
}

async function refresh(start = false) {
  if (pending && !start) return;
  clearTimeout(timer);
  const request = pending = {};
  if (start || !revision) install.disabled = true;
  if (start) {
    status.classList.remove("failed");
    status.textContent = "Starting Codex…";
  }
  try {
    // Never serialize the connection form or replay an uncertain install request.
    const response = start ? await mutate(panel.dataset.url, {
      method: "POST", body: new URLSearchParams({ settingsToken: "", revision }),
      signal: AbortSignal.timeout(10000)
    }, true) : await fetch(panel.dataset.url, {
      cache: "no-store", redirect: "error", signal: AbortSignal.timeout(5000)
    });
    if (!response.ok) throw new Error();
    const state = await response.json();
    if (pending === request) display(state);
  } catch {
    if (pending !== request) return;
    status.textContent = "Couldn’t confirm installation status. Checking again…";
    timer = setTimeout(refresh, 3000);
  } finally {
    if (pending === request) pending = null;
  }
}

form.addEventListener("canai-submit-error", event => {
  if (event.detail.code !== "matrix-sdk") return;
  event.preventDefault();
  form.querySelector("[data-submit-error]")?.remove();
  reset(event.detail.message);
  panel.scrollIntoView({ block: "nearest" });
});

install.addEventListener("click", () => refresh(true));
provider.addEventListener("change", () => reset());
sender.addEventListener("change", () => reset());
form.querySelector("#reconnect")?.addEventListener("click", () => reset());
form.addEventListener("submit", () => reset());
window.addEventListener("canai-status", () => {
  // Follow work started on another board, including a run that finished between polls.
  if (provider.value === "Matrix" && progress.hidden && !pending) refresh();
});
reset();
