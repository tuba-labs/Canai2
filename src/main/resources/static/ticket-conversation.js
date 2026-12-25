import { conversationHistory, conversationFiles } from "./conversation.js";
import { displayRead } from "./board-updates.js";
import { diagrams } from "./investigation-review.js";
import { attachmentId } from "./ticket-attachments.js";
import { frozen, mutate, MutationBlocked } from "./restart.js";

const byId = id => document.getElementById(id);
const panel = byId("ticket-comments");
const composer = byId("composer");
const text = byId("ticket-comment");
const action = byId("comment-action");
const status = byId("conversation-state");
const error = byId("conversation-error");
const history = byId("history");
const url = panel.dataset.url;
const pending = new Map();
const chat = conversationHistory(history, composer.action.replace(/comments$/, "attachments/"), warn);
let current, revision, draft, refreshId = 0, timer;
let sending = false;
let offline = false;

function warn(message) {
  error.hidden = !message;
  error.textContent = message;
}

function changed() {
  if (!text.value && !pending.size) draft = undefined;
  else if (!draft && current?.exchange) draft = current.exchange;
}

function controls() {
  const running = current?.running;
  action.disabled = sending || offline || frozen() || !current || (running && !current.exchange);
  if (!current) {
    status.textContent = "Checking whether the AI is listening…";
    return;
  }
  byId("comments-tab").textContent = running ? "AI steering comments" : "Comments";
  action.textContent = running ? "Send" : "Add comment";
  if (sending) status.textContent = "Waiting for delivery confirmation…";
  else if (offline) status.textContent = "Reconnecting. Your draft stays here.";
  else if (!running) status.textContent = "Comments are saved on this ticket.";
  else if (current.exchange) status.textContent = current.stage
      + " · AI listening. Delivery confirms receipt only.";
  else status.textContent = ["DESIGNING", "IMPLEMENTING"].includes(current.stage)
      ? "No AI is listening yet. Send will be available during a supported live attempt."
      : "Live input is unavailable at this stage. You can steer Design, Implementation and Test feature.";
}

function display(view) {
  current = view;
  controls();
  if (draft && draft !== view.exchange && !sending && error.hidden) {
    warn("The previous attempt ended. Your draft was kept. Review it before posting.");
  }
  if (!view.messages) return;
  if (revision === view.revision) return;
  const bottom = !revision || history.scrollHeight - history.scrollTop - history.clientHeight < 32;
  const offset = history.scrollTop;
  history.replaceChildren();
  if (!view.messages.length) history.textContent = "No comments yet.";
  for (const entry of view.messages) {
    if (entry.assistant) {
      const item = chat.reply(entry.author, entry.text, entry.html, entry.details);
      chat.appendFiles(item, entry.attachments);
    } else chat.userMessage(entry, entry.text, entry.html, entry.details, entry.author);
  }
  diagrams(history);
  history.scrollTop = bottom ? history.scrollHeight : offset;
  revision = view.revision;
}

async function refresh() {
  clearTimeout(timer);
  const id = ++refreshId;
  try {
    if (document.hidden) return;
    const params = new URLSearchParams({ history: !panel.hidden });
    if (revision) params.set("known", revision);
    const response = await displayRead(url + "?" + params, 8000);
    if (!response) {
      offline = true;
      controls();
      status.textContent = "Refresh the board to check the conversation. Your draft stays here.";
      return;
    }
    const view = await response.json();
    if (id !== refreshId) return;
    offline = false;
    display(view);
  } catch {
    if (id === refreshId) {
      offline = true;
      controls();
      status.textContent = "Live updates unavailable. Reconnecting…";
    }
  } finally {
    if (id === refreshId) timer = setTimeout(refresh, panel.hidden ? 5000 : 1500);
  }
}

conversationFiles(composer, text, pending, changed);
text.addEventListener("input", changed);
text.onkeydown = event => {
  if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    composer.requestSubmit();
  }
};

const uncertain = "Delivery unconfirmed. Check the conversation before trying again. Your draft was kept.";
composer.onsubmit = async event => {
  event.preventDefault();
  if (sending || action.disabled || !current) return;
  if (!text.value.trim() && !pending.size) {
    warn("Enter a message or attach a file.");
    text.focus();
    return;
  }
  if (draft && draft !== current.exchange) {
    draft = current.exchange;
    warn("That attempt ended. Nothing sent. Review the current destination and submit again if intended.");
    return;
  }
  const body = new FormData(composer);
  body.set("version", current.version);
  body.set("submission", attachmentId());
  if (current.exchange) body.set("exchange", current.exchange);
  const submitted = new Map(pending);
  for (const [id, { file }] of submitted) {
    body.append("attachments", file);
    body.append("attachmentIds", id);
  }
  sending = true;
  warn("");
  controls();
  byId("chat-progress").hidden = false;
  try {
    const response = await mutate(url, { method: "POST", body, localProgress: true,
      signal: AbortSignal.timeout(40000) });
    if (!response.ok) throw new Error();
    const receipt = await response.json();
    if (["SAVED", "ACCEPTED"].includes(receipt.delivery)) {
      if (text.value === body.get("comment") && pending.size === submitted.size
          && [...submitted.keys()].every(id => pending.has(id))) {
        text.value = "";
        text.dispatchEvent(new Event("input", { bubbles: true }));
        for (const [id, { row }] of submitted) {
          pending.delete(id);
          row.remove();
        }
        changed();
      }
      revision = undefined;
    } else if (receipt.delivery === "REJECTED") {
      warn(receipt.error || "Message rejected. The attempt ended or stopped accepting input. Your draft was kept.");
    } else if (receipt.delivery === "UNSUPPORTED") {
      warn("This agent does not support live input. Your draft was kept.");
    } else warn(uncertain);
  } catch (failure) {
    warn(failure instanceof MutationBlocked ? failure.message : uncertain);
  } finally {
    sending = false;
    byId("chat-progress").hidden = true;
    controls();
    text.focus({ preventScroll: true });
    refresh();
  }
};

if (composer.querySelector("[data-feedback-draft]")) location.hash = panel.id;
new MutationObserver(refresh).observe(panel, { attributes: true, attributeFilter: ["hidden"] });
document.addEventListener("visibilitychange", refresh);
document.addEventListener("canai-connected", refresh);
window.addEventListener("canai-board-resumed", refresh);
controls();
refresh();
