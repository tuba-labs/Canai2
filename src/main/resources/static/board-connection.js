import { disableFor } from "./button-state.js";
import { revealError, showFieldError } from "./field-errors.js";
import { clearSubmission } from "./form-errors.js";
import { beginModal } from "./modal-progress.js";
import { mutate, MutationBlocked } from "./restart.js";
import { OperationFailure, readOperation } from "./operation-stream.js";

const form = document.querySelector(".add-board .board-form");
const button = form.querySelector('button[type="submit"]');
const feedback = form.querySelector(".connection-feedback");
const stage = feedback.querySelector("#connection-stage");
const numbers = feedback.querySelector(".connection-numbers");
const bar = feedback.querySelector("progress");
const hint = feedback.querySelector(".settings-note");
const initialHint = hint.textContent;
const open = feedback.querySelector("[data-open-board]");
const error = form.querySelector("[data-connection-error]");
const detail = error.querySelector("span");
const boards = error.querySelector("a");
const label = button.textContent;
let busy = false;

function lock(active) {
  busy = active;
  for (const part of form.querySelectorAll(".settings-group, .settings-actions")) part.inert = active;
  disableFor(button, active && "Connecting to the board…");
  button.textContent = active ? "Connecting…" : label;
}

function explain(failure) {
  if (failure instanceof MutationBlocked) {
    return failure.reason === "restart" ? failure.message
      : "Connection not started. Canai could not verify your session. Try again when it reconnects.";
  }
  if (failure instanceof OperationFailure) return failure.message;
  return "Connection interrupted. Check the board list before trying again. "
    + "Canai may still be finishing the connection.";
}

async function connect(event) {
  if (event.defaultPrevented) return;
  event.preventDefault();
  if (busy) return;
  clearSubmission(form);
  const body = new URLSearchParams(new FormData(form));
  body.set("progress", "true");
  lock(true);
  bar.hidden = false;
  error.hidden = true;
  feedback.hidden = false;
  hint.hidden = false;
  open.hidden = true;
  const started = performance.now();
  let updated = started;
  let percent = null;
  function clock() {
    const seconds = Math.floor((performance.now() - started) / 1000);
    const time = Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0");
    numbers.textContent = (percent === null ? "" : percent + "% · ") + time;
    const silent = Math.floor((performance.now() - updated) / 1000);
    const note = silent < 15 ? initialHint
      : "Waiting for the next update (" + silent + " seconds). Keep this page open.";
    if (hint.textContent !== note) hint.textContent = note;
  }
  function show(value, message) {
    updated = performance.now();
    percent = value;
    update(value, message);
    clock();
  }
  const { finish, update } = beginModal("Connecting board", button, feedback);
  show(null, "Checking your Canai session");
  const timer = setInterval(clock, 1000);
  try {
    const response = await mutate(form.action, {
      method: "POST", body, localProgress: true, headers: { Accept: "application/x-ndjson" }
    });
    if (response.headers.has("X-Canai-Restart")) throw new OperationFailure(await response.text());
    if (response.status === 403) {
      await response.text();
      throw new OperationFailure(response.headers.get("X-Canai-Forbidden")
        || "Your session changed. Submit again.");
    }
    const result = await readOperation(response, show, 100);
    if (!result.path) throw new Error();
    const url = new URL(result.path, location.href);
    if (url.origin !== location.origin) throw new Error();
    const setup = url.pathname.endsWith("/setup");
    show(100, setup ? "Opening setup" : "Board connected. Opening board…");
    hint.hidden = true;
    open.href = url.href;
    open.textContent = setup ? "Open setup" : "Open board";
    open.hidden = false;
    bar.hidden = true;
    finish();
    location.assign(url);
  } catch (failure) {
    finish();
    const last = stage.textContent;
    feedback.hidden = true;
    lock(false);
    if (failure instanceof OperationFailure && ["name", "gitPath"].includes(failure.field)) {
      const field = form.elements.namedItem(failure.field);
      showFieldError(field, failure.message, document.getElementById(field.id + "-error"));
      revealError(field);
      return;
    }
    boards.hidden = failure instanceof OperationFailure || failure instanceof MutationBlocked;
    detail.textContent = last + " — " + explain(failure);
    error.hidden = false;
    error.scrollIntoView({ block: "nearest" });
    button.focus({ preventScroll: true });
  } finally {
    clearInterval(timer);
  }
}

form.addEventListener("submit", connect);
window.addEventListener("pageshow", event => {
  if (event.persisted && !open.hidden) {
    feedback.hidden = true;
    lock(false);
  }
});
