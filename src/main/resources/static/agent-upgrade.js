import { frozen, mutate } from "./restart.js";

const url = document.getElementById("agent-service").dataset.url;
const button = document.getElementById("upgrade-agent");
const label = document.getElementById("agent-status");
const progress = document.getElementById("upgrade-progress");
const state = document.getElementById("restart-notice").dataset;
let submitting = false;
let reading = false;
let generation = 0;
let uncertain = "";

function render(status) {
  label.textContent = status.label;
  progress.textContent = status.message || uncertain;
  button.disabled = !status.available;
}

button.addEventListener("click", async () => {
  const owner = state.instance;
  if (submitting || frozen() || !confirm(document.getElementById("upgrade-impact")
      .textContent.replace(/\s+/g, " ").trim() + "\n\nUpgrade agent?")) return;
  generation++;
  submitting = true;
  button.disabled = true;
  progress.textContent = "Submitting upgrade request…";
  try {
    const response = await mutate(url, {
      method: "POST", progress: "Submitting upgrade request…", trigger: button,
      body: new URLSearchParams({ settingsToken: "", owner }) });
    if (!response.ok) throw new Error();
    const status = await response.json();
    uncertain = status.pending ? "" : status.message;
    render(status);
  } catch {
    uncertain = "Request unconfirmed. Check the running services and upgrade logs before retrying.";
    progress.textContent = uncertain;
  } finally {
    submitting = false;
  }
});

window.addEventListener("canai-status", async () => {
  if (submitting || reading || frozen()) return;
  reading = true;
  const before = generation;
  try {
    const response = await fetch(url, { cache: "no-store", signal: AbortSignal.timeout(4500) });
    if (!response.ok) throw new Error();
    const status = await response.json();
    if (before === generation) render(status);
  } catch {
    if (before === generation) {
      progress.textContent = "Agent status unavailable. Reconnecting…";
      button.disabled = true;
    }
  } finally {
    reading = false;
  }
});
