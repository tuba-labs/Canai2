import { interviewComposer } from "./investigation-interview.js";
import { setupOrder, creationProgress } from "./investigation-creation.js";
import { investigationMode, planReview } from "./investigation-yolo.js";
import { investigationPost } from "./investigation-post.js";
import { chatAttempt, draftTarget, finishedDuringDraft } from "./investigation-draft.js";
import { bindCategory, categoryRequest } from "./investigation-category.js";
import { entryReview, knowledgeRequest, syncKnowledgeReview } from "./investigation-knowledge.js";
import { restarting, observeRestart } from "./restart.js";
import { watchInvestigation } from "./investigation-events.js";
import { investigationExpertise } from "./investigation-expertise.js";
import { contextPicker } from "./investigation-picker.js";
import { contextFooter, latestContext } from "./investigation-context.js";
import { element, button, review, diagrams, confirmInvestigationDeletion } from "./investigation-review.js";
import { forgetReplies, watchReplies } from "./investigation-visibility.js";
import { attachmentId } from "./ticket-attachments.js";
import { onFilePaste } from "./attachment-paste.js";
import { conversationNotifications } from "./notification-events.js";
import { setupSounds } from "./notification-sounds.js";

const byId = id => document.getElementById(id);
const page = document.querySelector(".investigation");
const base = location.pathname;
bindCategory(byId("source-category"));
const composer = byId("composer");
const expertise = byId("investigation-expertise");
const showExpertise = investigationExpertise(expertise);
const text = composer.elements.text;
const picker = byId("picker");
const mode = investigationMode(page, text);
const context = contextPicker(page, text);
const pending = new Map();
const transcript = byId("transcript");
const history = byId("history");
const chatId = page.dataset.investigation;
const observeReplies = watchReplies(page.dataset.board, chatId, transcript);
const notifyChanges = conversationNotifications(page.dataset.board, chatId, setupSounds(),
  Number(page.dataset.answerCount));
const options = byId("ticket-options");
if (options) setupOrder(options, byId("suggest"), submitOrder);
const interview = options && interviewComposer(composer, updateActions, post);
const jump = byId("jump-bottom");
let chat;
let events;
let sending = false;
let latestProgress;
let pinned = true;
let preview;
let latestReview;
let creationUpdates = new AbortController();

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
  const alert = byId("chat-error");
  alert.hidden = !message;
  if (alert.textContent !== message) alert.textContent = message;
}

const warning = byId("chat-unconfirmed");
const submit = investigationPost(page, () => chat.revision, error, reconcile);
let posting = false;
let refreshing = false;
let rejected;
let recoveryStarted;

function running() {
  return chat?.history?.at(-1)?.status === "RUNNING";
}

function liveChat() {
  return chatAttempt(chat, "RUNNING");
}

// A draft can outlive its intended attempt when another window stops or retries it.
let draft;
function trackDraft() {
  if (!text.value.trim() && !pending.size) draft = undefined;
  else if (chat) draft ??= draftTarget(chat);
}
text.addEventListener("input", trackDraft);

function updateActions() {
  const busy = running();
  const locked = posting || refreshing || !warning.hidden || sending
    || Boolean(events && chat.revision === "new");
  const resuming = latestReview?.pending;
  byId("send").hidden = busy && !liveChat();
  byId("send").disabled = locked || byId("send").hidden;
  if (liveChat()) text.placeholder = "Add context or ask about the work in progress\u2026";
  expertise.inert = sending || liveChat();
  const suggest = byId("suggest");
  if (suggest) suggest.disabled = locked || !chat.canSuggest || busy || resuming
    || chat.archived || Boolean(chat.interview);
  const plan = history.querySelector(".yolo-review");
  if (plan) plan.inert = locked || busy;
  interview?.controls(locked || busy || resuming || chat.archived);
  byId("stop").hidden = !busy;
  byId("stop").disabled = posting || refreshing;
  const controls = "#chat-menu button, #compact-context, [data-retry-message]";
  for (const control of page.querySelectorAll(controls)) {
    control.disabled = locked || busy || resuming;
  }
  for (const request of history.querySelectorAll(".save-request")) {
    request.disabled = locked || resuming;
  }
  if (latestReview) latestReview.area.inert = locked || busy;
  for (const panel of history.querySelectorAll(".creation-progress")) {
    panel.inert = !warning.hidden || refreshing;
  }
  if (!warning.hidden) warning.querySelector("button").disabled = refreshing;
  if (rejected) {
    const state = refreshing ? "Refreshing the conversation…"
      : rejected.live ? rejected.reason
      : busy ? "A request is already running. Review the conversation before trying again."
      : rejected.revision === chat.revision ? rejected.reason
      : "Conversation refreshed. Review the latest messages before trying again.";
    error(rejected.outcome + " " + state);
  }
}

function reconcile(action, conflict) {
  refreshing = true;
  recoveryStarted = Date.now();
  const message = action === "messages" || action === "steer";
  if (!conflict) {
    const outcome = message ? "Message delivery unconfirmed." : "Change unconfirmed.";
    warning.replaceChildren(outcome + " Check the latest conversation before retrying. ",
      button("I’ve checked", () => {
        warning.hidden = true;
        updateActions();
        if (message && !composer.hidden) text.focus();
        else transcript.focus({ preventScroll: true });
      }));
    warning.hidden = false;
  } else {
    const outcome = message ? "Message rejected." : "Request rejected.";
    rejected = { ...conflict, outcome, live: action === "steer" };
  }
  updateActions();
  if (events) events.refresh();
  else connect(true);
}

async function post(action, data, report, progressOptions) {
  if (posting || refreshing || (!warning.hidden && action !== "stop") || !chat
      || (running() && !["stop", "steer", "knowledge", "knowledge/decision", "category"].includes(action))) {
    return false;
  }
  const before = chat.revision;
  const trigger = document.activeElement;
  const live = action === "steer";
  posting = true;
  rejected = null;
  error();
  updateActions();
  try {
    const accepted = await submit(action, data, report, { trigger, ...progressOptions });
    // Until a receipt or a new turn arrives, the displayed actions are still the old ones.
    if (accepted && live) {
      if (!chat.history.at(-1)?.live?.some(item => item.id === data.get("submission"))) {
        events.afterWrite();
      }
    } else if (accepted && events && before === chat.revision && action !== "trash") {
      refreshing = true;
      events.afterWrite();
    }
    return accepted;
  } finally {
    posting = false;
    updateActions();
  }
}

function pick(files) {
  for (const file of files) {
    const id = attachmentId();
    const token = "${attachment:" + id + "}";
    const row = element("div", "", "chat-actions");
    row.append(button(file.name, () => {
      const target = chat.interview ? interview.attachmentField() : text;
      if (!target.isConnected || target.disabled || (chat.interview && !chat.interview.questionsHtml.length)) return;
      target.setRangeText(token, target.selectionStart, target.selectionEnd, "end");
      target.dispatchEvent(new Event("input", { bubbles: true }));
      target.focus();
    }), button("Remove", () => {
      pending.delete(id);
      interview?.removeReference(token);
      if (text.value.includes(token)) {
        text.value = text.value.replaceAll(token, "");
        text.dispatchEvent(new Event("input", { bubbles: true }));
      }
      row.remove();
      trackDraft();
    }));
    row.firstChild.title = "Insert file reference";
    pending.set(id, { file, row });
    trackDraft();
    byId("files").append(row);
  }
}

byId("attach").onclick = () => picker.click();
picker.onchange = () => { pick(picker.files); picker.value = ""; };
composer.ondragover = event => { event.preventDefault(); composer.classList.add("drag"); };
composer.ondragleave = () => composer.classList.remove("drag");
composer.ondrop = event => {
  event.preventDefault();
  composer.classList.remove("drag");
  pick(event.dataTransfer.files);
};
onFilePaste(composer, pick);
text.onkeydown = event => {
  if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    composer.requestSubmit();
  }
};
if (interview) {
  interview.answer.onkeydown = text.onkeydown;
}
composer.onsubmit = async event => {
  event.preventDefault();
  if (sending || byId("send").disabled || byId("send").hidden
      || (!chat.interview && !text.value.trim() && !pending.size)) return;
  const live = liveChat();
  if (draft && draft.revision !== chat.revision && (!chat.interview || pending.size)
      && !finishedDuringDraft(draft, chat)) {
    const target = chat.interview ? "the current interview"
      : live ? "the current running attempt" : "a new turn";
    if (!confirm("The conversation changed. Send this draft to " + target + "?")) return;
    draft = { revision: chat.revision };
  }
  const form = new FormData(composer);
  const category = byId("source-category")?.dataset;
  if (category && chat.revision === "new") {
    form.set("sourceCategory", category.name);
    if (category.categoryId) form.set("sourceCategoryId", category.categoryId);
    form.set("categoryColor", category.color);
    form.set("categoryInstructions", category.instructions);
  }
  if (live) form.set("submission", attachmentId());
  const replying = Boolean(chat.interview);
  if (replying && !interview.submit(form)) return;
  if (live) {
    // A rejected or uncertain live send still needs review before changing targets.
    draft = { revision: chat.revision };
    form.delete("categories");
  } else if (!form.has("categories")) form.set("categories", "");
  mode.submit(form);
  context?.submit(form);
  const submitted = new Map(pending);
  for (const [id, { file }] of submitted) {
    form.append("attachments", file);
    form.append("attachmentIds", id);
  }
  sending = true;
  text.readOnly = true;
  context?.busy(true);
  expertise.inert = true;
  byId("files").inert = true;
  const engine = byId("investigation-engine");
  if (engine) engine.disabled = true;
  try {
    if (!await post(live ? "steer" : "messages", form)) return;
    if (!events) {
      window.history.replaceState(null, "", base);
      showProgress({ message: "Connecting…" });
      connect();
    }
    engine?.remove();
    context?.finish();
    if (!replying) {
      text.value = "";
      text.dispatchEvent(new Event("input", { bubbles: true }));
    }
    for (const [id, { row }] of submitted) {
      pending.delete(id);
      row.remove();
    }
    pinned = true;
    follow();
  } finally {
    if (engine?.isConnected) engine.disabled = false;
    text.readOnly = false;
    context?.busy(false);
    byId("files").inert = false;
    sending = false;
    renderProgress(latestProgress);
    trackDraft();
    updateActions();
    if (!chat.interview) text.focus();
  }
};
async function compact() {
  if (sending || !chat.canCompact) return;
  await post("compact");
}

byId("stop").onclick = () => post("stop");
if (options) byId("draft-now").onclick = async () => {
  if ((text.value.trim() || pending.size)
      && !confirm("Draft without your unsent message and files? They will stay in the composer.")) return;
  if (await post("draft")) {
    pinned = true;
    follow();
  }
};
async function submitOrder(form, report) {
  if (chat.interview) return false;
  const selection = new FormData(composer).getAll("categories");
  for (const name of selection.length ? selection : [""]) form.append("categories", name);
  const accepted = await post("messages", form, report);
  if (accepted) {
    pinned = true;
    follow();
  }
  return accepted;
}
byId("rename").onclick = () => {
  const title = prompt("Investigation title", chat.title);
  if (title?.trim()) post("update", { title, archived: chat.archived });
};
byId("archive").onclick = async () => {
  const archived = !chat.archived;
  if (await post("update", { title: chat.title, archived }) && archived) back();
};
byId("trash").onclick = async () => {
  const revision = chat.revision;
  if (!await confirmInvestigationDeletion(chat, byId("chat-menu").querySelector("summary"))) return;
  if (revision !== chat.revision || byId("trash").disabled) {
    error("The investigation changed. Review the conversation before deleting.");
    return;
  }
  if (await post("trash")) {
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

function message(author, raw, metrics = "") {
  const item = element("article", "", author === "You" ? "chat-user" : "chat-answer");
  const header = element("header", "", "message-heading");
  header.append(element("strong", author), element("span", metrics));
  if (raw) header.append(copy("Copy", raw));
  const content = element("div", "", "chat-content");
  item.append(header, content);
  history.append(item);
  return { item, header, content };
}

function markdown(content, html) {
  // Only the server's escaped, URL-filtered CommonMark output is inserted as HTML.
  content.innerHTML = html;
  for (const code of content.querySelectorAll("pre > code")) {
    code.parentNode.after(copy("Copy code", code.textContent));
  }
}

function reply(author, raw, html, metrics) {
  const { item, content } = message(author, raw, metrics);
  markdown(content, html);
  return item;
}

// Keep the selected view through live history refreshes, only for this page.
const markdownPreviews = new Set();

function userMessage({ id, attachments }, raw, html, metrics) {
  const { item, header, content } = message("You", raw, metrics);
  const toggle = button("", () => {
    const formatted = !markdownPreviews.has(id);
    if (formatted) markdownPreviews.add(id);
    else markdownPreviews.delete(id);
    render(formatted);
    if (formatted) diagrams(content);
  });
  function render(formatted) {
    toggle.textContent = formatted ? "Show plain text" : "Markdown preview";
    content.classList.toggle("chat-plain", !formatted);
    if (formatted) markdown(content, html);
    else content.textContent = raw;
  }
  if (html) header.append(toggle);
  render(markdownPreviews.has(id));
  appendFiles(item, attachments);
  return item;
}

function appendFiles(message, attachments, label = "") {
  for (const file of attachments) {
    const link = element("a", label + file.name, "file-link");
    link.href = base + "/files/" + file.id;
    message.append(link);
    if (["image/jpeg", "image/png", "image/gif"].includes(file.mediaType)) {
      const image = new Image();
      image.alt = file.name;
      image.src = link.href + "?inline=true";
      message.append(image);
    } else if (label && file.mediaType === "video/webm") {
      const video = document.createElement("video");
      video.controls = true;
      video.playsInline = true;
      video.preload = "metadata";
      video.setAttribute("aria-label", file.name);
      video.src = link.href + "?inline=true";
      message.append(video);
    }
  }
}

function showLive(turn, expanded) {
  let log;
  let attempt;
  for (const entry of turn.live ?? []) {
    if (attempt !== entry.attempt) {
      attempt = entry.attempt;
      log = null;
      if (turn.attempts?.length > 1) {
        const label = attempt === turn.exchange ? "Latest attempt" : "Earlier attempt";
        history.append(element("small", label, "chat-info"));
      }
    }
    if (entry.kind === "PROGRESS") {
      if (!log) {
        log = element("details", "", "chat-progress-log");
        log.dataset.first = entry.id;
        log.open = expanded.has(entry.id);
        log.append(element("summary", "Progress"), element("ol"));
        history.append(log);
      }
      const list = log.lastChild;
      const percent = Number.isInteger(entry.percent) ? " \u00b7 ~" + entry.percent + "%" : "";
      list.append(element("li", entry.text + percent));
      log.firstChild.replaceChildren("Progress (" + list.childElementCount + ")",
        element("span", " \u00b7 " + entry.text, "chat-progress-latest"));
    } else {
      log = null;
      if (entry.kind === "USER") {
        userMessage(entry, entry.text, entry.html, "Sent during work");
      } else if (entry.kind === "REPLY") {
        reply("Assistant", entry.text, entry.html, "Interim reply");
      }
    }
  }
}

function preparation(parent, turn) {
  for (const attempt of turn.attempts ?? []) {
    const timing = attempt.preparation;
    const prefix = turn.attempts.length > 1 ? "Attempt " + attempt.number + " / " : "";
    if (!timing) {
      if (turn.status !== "RUNNING") {
        parent.append(element("div", prefix + "Preparation timing unavailable", "settings-note"));
      }
      continue;
    }
    const details = element("details", "", "preparation");
    details.append(element("summary", prefix + timing.group + " / " + timing.summary));
    const readings = element("dl", "", "preparation-readings");
    for (const reading of timing.readings) {
      const pair = element("div", "");
      pair.append(element("dt", reading.label), element("dd", reading.duration));
      readings.append(pair);
    }
    details.append(readings);
    parent.append(details);
  }
}

function showPreview(update) {
  if (!update.html) {
    preview?.remove();
    preview = null;
  } else {
    if (!preview) {
      preview = message("Assistant", "").item;
      preview.classList.add("chat-preview");
    }
    preview.querySelector(".chat-content").innerHTML = update.html;
  }
  follow();
}

function showProgress(update) {
  // A live attempt can advance while its follow-up message is in flight.
  latestProgress = update;
  if (!sending) renderProgress(update);
}

function renderProgress({ message, percent, attempt }) {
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
  byId("typing").hidden = !message && bar.hidden;
  const status = byId("chat-status");
  const label = message + (estimated ? " · ~" + percent + "%" : "");
  if (status.textContent !== label) status.textContent = label;
}

function show(next) {
  showExpertise(next.categories);
  byId("chat-actions").hidden = false;
  notifyChanges(next);
  showProgress(next.archived ? { message: "Archived · Reopen to continue." } : next.progress);
  const lastMessage = next.history.findLast(turn => turn.kind !== "COMPACT");
  const sameReview = latestReview && latestReview.id === lastMessage?.id
    && !latestReview.pending && !lastMessage.pending.length && !next.archived;
  const sameHistory = chat?.interview?.usage === next.interview?.usage
    && chat?.history?.at(-1)?.live?.at(-1)?.id === next.history.at(-1)?.live?.at(-1)?.id;
  if (chat && sameHistory && chat.canCompact === next.canCompact && (chat.revision === next.revision ||
      (sameReview && chat.revision.split("/review/")[0] === next.revision.split("/review/")[0]))) {
    if (latestReview) {
      latestReview.update(lastMessage.promotions, next.revision, lastMessage.rejected);
    }
    chat = next;
    showPreview(chat.preview);
    return;
  }
  const planFeedback = next.planDigest && chat?.planDigest === next.planDigest
    ? history.querySelector(".yolo-review textarea")?.value : "";
  chat = next;
  const latest = chat.history.at(-1);
  if (latest) {
    context?.finish();
    byId("investigation-engine")?.remove();
    composer.elements.ticket?.remove();
    byId("subtask-question")?.remove();
    byId("ticket-hint")?.remove();
    composer.elements.dreamRun?.remove();
    composer.elements.dreamReview?.remove();
    byId("dream-hint")?.remove();
    mode.display(chat.yolo);
  }
  const resuming = Boolean(lastMessage?.pending?.length);
  const indicator = chat.canCompact ? latestContext(chat.history) : null;
  byId("chat-title").textContent = chat.title;
  const revision = chat.history.findLast(turn => turn.commit);
  byId("revision").textContent = revision ? "· " + revision.branch + " @ " + revision.commit.slice(0, 8) : "";
  byId("archive").textContent = chat.archived ? "Reopen" : "Archive";
  composer.hidden = chat.archived || resuming || Boolean(chat.planDigest)
    || (chat.yolo && page.dataset.enabled !== "true" && !running());
  if (!chat.yolo) interview.show(chat.interview, running());
  preview = null;
  const retainedReview = sameReview ? latestReview : null;
  latestReview = null;
  creationUpdates.abort();
  creationUpdates = new AbortController();
  const expanded = new Set(Array.from(history.querySelectorAll(".chat-progress-log[open]"),
    item => item.dataset.first));
  history.replaceChildren();
  if (!latest) history.append(element("p", "Ask how the code works, trace a problem or plan a change.", "chat-info"));
  const files = chat.history.flatMap(turn => [
    ...turn.attachments, ...(turn.live ?? []).flatMap(entry => entry.attachments),
    ...(turn.answerFiles ?? [])
  ]);
  for (const turn of chat.history) {
    const action = turn === indicator ? compact : null;
    if (turn.kind === "COMPACT") {
      if (turn.status === "COMPLETED") history.append(contextFooter(turn, action));
      preparation(history, turn);
      if (turn.error) {
        const failure = element("div", turn.error, "board-form-error");
        failure.setAttribute("role", "alert");
        history.append(failure);
      }
      continue;
    }
    const metrics = [turn.commit.slice(0, 8), turn.metrics].filter(Boolean).join(" · ");
    const labels = { SINGLE: "Suggest one ticket", BREAKDOWN: "Suggest a breakdown",
      PLAN: "Read-only planning", EXECUTE: "YOLO execution", REJECT: "Plan review" };
    const user = userMessage(turn, turn.input, turn.inputHtml, turn.interview
      ? "Ticket requirements" : labels[turn.kind]);
    showLive(turn, expanded);
    if (turn.answer) {
      const author = turn.kind === "PLAN" ? "Read-only plan" : "Assistant";
      const answer = reply(author, turn.answer, turn.html, metrics);
      appendFiles(answer, turn.answerFiles ?? [], "Download ");
      if (turn.interview) answer.classList.add("interview-answer");
      if (chat.yolo || turn.kind === "CHAT") answer.dataset.answer = turn.id;
      if (!chat.yolo) {
        answer.append(contextFooter(turn, action));
        preparation(answer, turn);
        if (turn.categoryChange && !chat.archived &&
            (turn.categoryChange.action === "EDIT" || page.dataset.knowledge === "true")) {
          answer.append(categoryRequest(turn, post));
        }
        if (!chat.archived && page.dataset.knowledge === "true") {
          if (turn.saveRequest) answer.append(knowledgeRequest(turn, post));
          for (const item of turn.knowledgeReviews ?? []) {
            answer.append(entryReview(turn.exchange, item, post));
          }
        }
      } else if (turn === latest && chat.planDigest && !chat.archived) {
        answer.append(planReview(page, chat, post, planFeedback));
      }
    } else if (!chat.yolo) {
      preparation(user, turn);
    }
    if (!chat.yolo && turn.order?.automatic && !turn.interview && turn.status === "COMPLETED") {
      const panel = element("section", "", "creation-progress");
      history.append(panel);
      creationProgress(panel, page, turn, chat.archived, submit, creationUpdates.signal);
    }
    if (turn.proposals.length) {
      const editable = turn === lastMessage && !chat.archived;
      const saved = editable && retainedReview;
      const suggestions = saved || review(turn, files, page.dataset.board, post,
        editable ? { investigation: chatId, turn: turn.id, revision: chat.revision } : null);
      if (saved) suggestions.update(turn.promotions, chat.revision, turn.rejected);
      history.append(suggestions.area);
      if (editable) {
        latestReview = { ...suggestions, id: turn.id, pending: resuming };
      }
    }
    if (turn.error) {
      const warning = element("div", turn.error, "board-form-error");
      if (turn.status !== "COMPLETED" && turn === latest && !chat.archived && !chat.yolo
          && (!turn.interview || chat.interview)) {
        const retry = button("Retry", () => post("retry"));
        retry.dataset.retryMessage = "";
        warning.append(retry);
      }
      history.append(warning);
    }
  }
  syncKnowledgeReview(page);
  observeReplies();
  diagrams(history);
  showPreview(chat.preview);
}

function receive(type, update) {
  if (type === "conversation") {
    if (recoveryStarted !== undefined) {
      console.info("Investigation refreshed after", Date.now() - recoveryStarted, "ms");
      recoveryStarted = undefined;
    }
    if (chat?.revision === "new") window.history.replaceState(null, "", base);
    refreshing = false;
    show(update);
    updateActions();
  } else if (type === "preview") {
    if (!update.attempt || update.attempt !== chat?.preview.attempt ||
        update.revision <= chat.preview.revision) return;
    chat.preview = update;
    showPreview(update);
  } else if (type === "progress") {
    if (update.attempt && update.attempt === chat?.preview.attempt) showProgress(update);
  } else if (type === "offline") {
    if (update === 404 && chat?.revision === "new") {
      events.close();
      events = null;
      refreshing = false;
      recoveryStarted = undefined;
      if (rejected) error(rejected.outcome + " No saved investigation found.");
      rejected = null;
      showProgress({ message: "No saved investigation found. Check your draft before retrying." });
      updateActions();
      return;
    }
    if (update === 404) {
      showProgress({ message: "Investigation unavailable. Check the board before retrying." });
      return;
    }
    showProgress({ message: "Live updates interrupted. Reconnecting…" });
  }
}

function connect(refresh = false) {
  events = watchInvestigation(page.dataset.board, chatId, receive,
    { refresh, restarting, observeRestart });
}

if (page.dataset.draft === "true") {
  chat = { revision: "new" };
  showExpertise([]);
  composer.hidden = false;
  showProgress({ message: "" });
  const category = byId("source-category")?.dataset;
  if (category) {
    history.append(element("p", "What do you mean when you use this category on a ticket?"),
      element("p", "Describe an example or an exception. Your editor draft will be included "
        + "on first send. You can review any changes here before applying them.", "chat-info"));
    text.value = "Help me define when to use “" + category.name + "” and what it should guide.";
    text.dispatchEvent(new Event("input", { bubbles: true }));
  }
  history.append(element("p", "Send your first message to save this investigation.", "chat-info"));
  text.focus();
} else {
  connect();
}
