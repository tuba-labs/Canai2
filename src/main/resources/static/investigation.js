import { mutate } from "./restart.js";
import { contextFooter, latestContext } from "./investigation-context.js";
import { element, button, review, diagrams } from "./investigation-review.js";
import { forgetReplies, watchReplies } from "./investigation-visibility.js";
import { attachmentId } from "./ticket-attachments.js";
import { conversationNotifications } from "./notification-events.js";
import { setupSounds } from "./notification-sounds.js";

const byId = id => document.getElementById(id);
const page = document.querySelector(".investigation");
const base = location.pathname;
const composer = byId("composer");
const text = composer.elements.text;
const picker = byId("picker");
const pending = new Map();
const transcript = byId("transcript");
const history = byId("history");
const chatId = page.dataset.investigation;
const observeReplies = watchReplies(page.dataset.board, chatId, transcript);
const notifyChanges = conversationNotifications(page.dataset.board, chatId, setupSounds(),
  Number(page.dataset.answerCount));
const options = byId("ticket-options");
const jump = byId("jump-bottom");
let chat;
let sending = false;
let pinned = true;
let preview;
let latestReview;

function follow() {
  if (pinned) transcript.scrollTop = transcript.scrollHeight;
  jump.hidden = pinned;
}

transcript.addEventListener("scroll", () => {
  pinned = transcript.scrollHeight - transcript.scrollTop - transcript.clientHeight < 65;
  jump.hidden = pinned;
});
jump.onclick = () => {
  pinned = true;
  follow();
  transcript.focus({ preventScroll: true });
};
const resize = new ResizeObserver(follow);
for (const node of [history, transcript, byId("typing")]) resize.observe(node);

function error(message = "") {
  byId("chat-error").hidden = !message;
  byId("chat-error").textContent = message;
}

async function post(action, data = {}, report = error) {
  const headers = { "X-Canai-Token": page.dataset.token };
  let body;
  if (action === "promote") {
    headers["Content-Type"] = "application/json";
    body = JSON.stringify({ revision: chat.revision, ...data });
  } else {
    body = data instanceof FormData ? data : new URLSearchParams(data);
    body.set("revision", chat.revision);
  }
  report("");
  try {
    const response = await mutate(base + "/" + action, { method: "POST", body, headers },
      action === "messages" || action === "retry" || action === "compact");
    if (response.ok) return true;
    report(response.headers.get("content-type")?.startsWith("text/plain")
      ? await response.text() : "The operation failed. Check the investigation and try again.");
  } catch {
    report("Connection lost. Check the latest message before retrying.");
  }
  return false;
}

function pick(files) {
  for (const file of files) {
    const id = attachmentId();
    const token = "${attachment:" + id + "}";
    const row = element("div", "", "chat-actions");
    row.append(button(file.name, () => {
      text.setRangeText(token, text.selectionStart, text.selectionEnd, "end");
      text.dispatchEvent(new Event("input", { bubbles: true }));
      text.focus();
    }), button("Remove", () => {
      pending.delete(id);
      if (text.value.includes(token)) {
        text.value = text.value.replaceAll(token, "");
        text.dispatchEvent(new Event("input", { bubbles: true }));
      }
      row.remove();
    }));
    row.firstChild.title = "Insert file reference";
    pending.set(id, file);
    byId("files").append(row);
  }
}

byId("attach").onclick = () => picker.click();
if (byId("investigation-engine")) {
  const dialog = byId("model-options");
  byId("change-model").onclick = () => dialog.showModal();
  byId("model-done").onclick = () => dialog.close();
  composer.elements.model.onchange = event => {
    byId("current-model").textContent = event.target.selectedOptions[0].text;
  };
}
picker.onchange = () => { pick(picker.files); picker.value = ""; };
composer.ondragover = event => { event.preventDefault(); composer.classList.add("drag"); };
composer.ondragleave = () => composer.classList.remove("drag");
composer.ondrop = event => {
  event.preventDefault();
  composer.classList.remove("drag");
  pick(event.dataTransfer.files);
};
text.onpaste = event => {
  if (event.clipboardData.files.length) {
    event.preventDefault();
    pick(event.clipboardData.files);
  }
};
text.onkeydown = event => {
  if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    composer.requestSubmit();
  }
};
composer.onsubmit = async event => {
  event.preventDefault();
  if (sending || byId("send").disabled || byId("send").hidden
      || (!text.value.trim() && !pending.size)) return;
  const form = new FormData(composer);
  for (const [id, file] of pending) {
    form.append("attachments", file);
    form.append("attachmentIds", id);
  }
  sending = true;
  text.readOnly = true;
  const engine = byId("investigation-engine");
  if (engine) engine.disabled = true;
  if (await post("messages", form)) {
    engine?.remove();
    text.value = "";
    text.dispatchEvent(new Event("input", { bubbles: true }));
    pending.clear();
    byId("files").replaceChildren();
    pinned = true;
    follow();
  } else if (engine) {
    engine.disabled = false;
  }
  text.readOnly = false;
  sending = false;
  text.focus();
};
async function compact() {
  if (sending || !chat.canCompact) return;
  const control = byId("compact-context");
  if (control.disabled) return;
  control.disabled = true;
  byId("send").disabled = true;
  byId("suggest").disabled = true;
  if (!await post("compact") && control.isConnected) {
    control.disabled = false;
    byId("send").disabled = false;
    byId("suggest").disabled = !chat.canSuggest;
  }
}

byId("stop").onclick = () => post("stop");
byId("suggest").onclick = () => options.showModal();
options.querySelector("form").onsubmit = async event => {
  if (event.submitter.value === "cancel") return;
  event.preventDefault();
  options.close();
  if (byId("suggest").disabled) return;
  await post("messages", new FormData(event.target));
};
byId("rename").onclick = () => {
  const title = prompt("Investigation title", chat.title);
  if (title?.trim()) post("update", { title, archived: chat.archived });
};
byId("archive").onclick = async () => {
  const archived = !chat.archived;
  if (await post("update", { title: chat.title, archived }) && archived) back();
};
byId("trash").onclick = async () => {
  if (confirm("Delete this investigation, its messages and files? Created tickets will remain.")
      && await post("trash")) {
    forgetReplies(page.dataset.board, chatId);
    back();
  }
};
function back() {
  events.close();
  location.assign(page.querySelector(".board-back-link").href);
}
byId("chat-menu").onclick = event => {
  if (event.target.tagName === "BUTTON") byId("chat-menu").open = false;
};

function copy(label, source) {
  const control = button(label, async () => {
    try {
      await navigator.clipboard.writeText(source);
      control.textContent = "Copied";
      setTimeout(() => { control.textContent = label; }, 1400);
    } catch { error("Clipboard unavailable. Select the text to copy it."); }
  });
  return control;
}

function message(author, html, raw, metrics = "") {
  const item = element("article", "", author === "You" ? "chat-user" : "chat-answer");
  const header = element("header", "", "message-heading");
  header.append(element("strong", author), element("span", metrics));
  if (raw) header.append(copy("Copy", raw));
  const content = element("div", "", "chat-content");
  // Only the server's escaped, URL-filtered CommonMark output is inserted as HTML.
  content.innerHTML = html;
  for (const code of content.querySelectorAll("pre > code")) {
    code.parentNode.after(copy("Copy code", code.textContent));
  }
  item.append(header, content);
  history.append(item);
  return item;
}

function showPreview(update) {
  if (!update.html) {
    preview?.remove();
    preview = null;
  } else {
    if (!preview) {
      preview = message("Assistant", "", "");
      preview.classList.add("chat-preview");
    }
    preview.querySelector(".chat-content").innerHTML = update.html;
  }
  follow();
}

function showProgress({ message, percent, attempt }) {
  const bar = byId("chat-progress");
  const estimated = attempt && Number.isInteger(percent) && percent >= 0 && percent < 100;
  bar.hidden = !attempt;
  if (estimated) {
    bar.value = percent;
    bar.title = "Estimated " + percent + "%";
  } else {
    bar.removeAttribute("value");
    bar.removeAttribute("title");
  }
  byId("typing").hidden = !message && !attempt;
  byId("chat-status").textContent = message + (estimated ? " · ~" + percent + "%" : "");
}

function show(next) {
  notifyChanges(next);
  showProgress(next.archived ? { message: "Archived · Reopen to continue." } : next.progress);
  const lastMessage = next.history.findLast(turn => turn.kind !== "COMPACT");
  const sameReview = latestReview && latestReview.id === lastMessage?.id
    && !latestReview.pending && !lastMessage.pending.length && !next.archived;
  if (chat && chat.canCompact === next.canCompact && (chat.revision === next.revision ||
      (sameReview && chat.revision.split("/review/")[0] === next.revision.split("/review/")[0]))) {
    if (latestReview) {
      latestReview.update(lastMessage.promotions, next.revision);
      latestReview.area.inert = next.history.at(-1).status === "RUNNING";
    }
    chat = next;
    showPreview(chat.preview);
    return;
  }
  chat = next;
  const latest = chat.history.at(-1);
  if (latest) byId("investigation-engine")?.remove();
  const busy = latest?.status === "RUNNING";
  const resuming = Boolean(lastMessage?.pending?.length);
  const indicator = chat.canCompact ? latestContext(chat.history) : null;
  byId("chat-title").textContent = chat.title;
  const revision = chat.history.findLast(turn => turn.commit);
  byId("revision").textContent = revision ? "· " + revision.branch + " @ " + revision.commit.slice(0, 8) : "";
  byId("suggest").disabled = !chat.canSuggest || busy || resuming || chat.archived;
  byId("stop").hidden = !busy;
  byId("send").disabled = busy;
  byId("send").hidden = busy;
  for (const control of byId("chat-menu").querySelectorAll("button")) control.disabled = busy || resuming;
  byId("archive").textContent = chat.archived ? "Reopen" : "Archive";
  composer.hidden = chat.archived || resuming;
  preview = null;
  const retainedReview = sameReview ? latestReview : null;
  latestReview = null;
  history.replaceChildren();
  if (!latest) history.append(element("p", "Ask how the code works, trace a problem or plan a change.", "chat-info"));
  const files = chat.history.flatMap(turn => turn.attachments);
  for (const turn of chat.history) {
    const action = turn === indicator ? compact : null;
    if (turn.kind === "COMPACT") {
      if (turn.status === "COMPLETED") history.append(contextFooter(turn, action));
      if (turn.error) {
        const failure = element("div", turn.error, "board-form-error");
        failure.setAttribute("role", "alert");
        history.append(failure);
      }
      continue;
    }
    const metrics = [turn.commit.slice(0, 8), turn.metrics].filter(Boolean).join(" · ");
    const user = message("You", turn.inputHtml, turn.input, turn.kind === "CHAT" ? ""
      : turn.kind === "SINGLE" ? "Suggest one ticket" : "Suggest a breakdown");
    for (const file of turn.attachments) {
      const link = element("a", file.name, "file-link");
      link.href = base + "/files/" + file.id;
      user.append(link);
      if (["image/jpeg", "image/png", "image/gif"].includes(file.mediaType)) {
        const image = new Image();
        image.alt = file.name;
        image.src = link.href + "?inline=true";
        user.append(image);
      }
    }
    if (turn.answer) {
      const answer = message("Assistant", turn.html, turn.answer, metrics);
      answer.dataset.answer = turn.id;
      answer.append(contextFooter(turn, action));
    }
    if (turn.proposals.length) {
      const editable = turn === lastMessage && !chat.archived;
      const saved = editable && retainedReview;
      const suggestions = saved || review(turn, files, page.dataset.board, post,
        editable ? { investigation: chatId, turn: turn.id, revision: chat.revision } : null);
      if (saved) suggestions.update(turn.promotions, chat.revision);
      history.append(suggestions.area);
      if (editable) {
        suggestions.area.inert = busy;
        latestReview = { ...suggestions, id: turn.id, pending: resuming };
      }
    }
    if (turn.error) {
      const warning = element("div", turn.error, "board-form-error");
      if (turn === latest && !chat.archived) {
        const retry = button("Retry", () => post("retry"));
        retry.dataset.retryMessage = "";
        warning.append(retry);
      }
      history.append(warning);
    }
  }
  observeReplies();
  diagrams(history);
  showPreview(chat.preview);
}

let events;
function connect() {
  events?.close();
  events = new EventSource(base + "/events");
  events.addEventListener("conversation", event => show(JSON.parse(event.data)));
  events.addEventListener("preview", event => {
    const update = JSON.parse(event.data);
    if (!update.attempt || update.attempt !== chat?.preview.attempt ||
        update.revision <= chat.preview.revision) return;
    chat.preview = update;
    showPreview(update);
  });
  events.addEventListener("progress", event => {
    const update = JSON.parse(event.data);
    if (update.attempt && update.attempt === chat?.preview.attempt) showProgress(update);
  });
  events.onerror = () => showProgress({ message: "Connection lost. Reconnecting…" });
}

connect();
window.addEventListener("canai-connected", connect);
window.addEventListener("pagehide", () => events.close());
window.addEventListener("pageshow", event => {
  if (event.persisted) connect();
});
