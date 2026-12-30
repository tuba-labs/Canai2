import { disableFor } from "./button-state.js";
import { button, element } from "./investigation-review.js";
import { beginRequest } from "./request-progress.js";
import { openDialog } from "./dialogs.js";
import { bindKnowledgeText } from "./knowledge-text.js";
import { bindProductDecisions, decisionNotice, productSource, reviewSplit } from "./product-decisions.js";
import { choiceInput, choiceValue, renderAdaptiveChoice } from "./single-choice.js";

export function openReview(dialog, line, focus = "heading") {
  dialog.dataset.request = line.id;
  line.closest(".investigation").append(dialog);
  line.setAttribute("aria-expanded", "true");
  dialog.onclose = () => {
    document.getElementById(line.id)?.setAttribute("aria-expanded", "false");
    dialog.remove();
  };
  openDialog(dialog, { focus, opener: line, fallback: () => {
    const replacement = document.getElementById(line.id);
    return replacement && !replacement.disabled ? replacement : document.getElementById("transcript");
  } });
}

// The transcript is rebuilt when another reply arrives. Keep an open review with its exchange.
export function syncKnowledgeReview(page) {
  const dialog = page.querySelector(".save-review[open]");
  if (!dialog || dialog.hasAttribute("data-complete")
      || (dialog.inert && dialog.matches(".category-review"))) return;
  const request = document.getElementById(dialog.dataset.request);
  if (request) request.setAttribute("aria-expanded", "true");
  else dialog.close();
}

const resolved = new Set();

function sourceFor(data) {
  const template = document.getElementById("product-draft").content;
  return {
    ...data, base: template.querySelector("[data-rewrite-url]").dataset.rewriteUrl,
    token: template.querySelector("[name=token]").value,
    limit: Number(template.querySelector("[data-fact-limit]").dataset.factLimit)
  };
}

function chatSource(id, { original, change }) {
  return sourceFor({ id, revision: original?.revision ?? "", saved: original?.body,
    forceFact: original?.forceFact, original: change.content });
}

function finish(source, split, dialog) {
  resolved.add(source.id);
  dialog?.close();
  const notice = decisionNotice(source, split);
  const line = document.getElementById("knowledge-review-" + source.id);
  const target = document.getElementById("source-proposal");
  const anchor = target && productSource(target)?.id === source.id ? target : line;
  anchor?.replaceWith(notice);
  document.querySelectorAll("[data-review-split]").forEach(button => {
    if (button.dataset.reviewSplit === source.id) button.remove();
  });
  notice.focus();
}

export function bindSourceProposal(mutate) {
  const target = document.getElementById("source-proposal");
  if (!target) return;
  const data = productSource(target);
  if (!data) return;
  const line = target.querySelector("button");
  line.id = "review-source-proposal";
  const source = sourceFor(data);
  line.onclick = () => {
    const dialog = element("dialog", "", "save-review");
    const heading = element("header", "", "chat-heading");
    heading.append(element("h2", "Review Product proposal"), button("Close", () => dialog.close()));
    dialog.append(heading);
    if (data.revision) dialog.append(element("h3", "Existing knowledge"), element("pre", data.saved));
    const editor = productDraft(dialog, source, {}, mutate);
    if (data.revision) {
      const mode = element("input");
      mode.type = "hidden";
      mode.name = "mode";
      mode.value = "MERGE";
      editor.form.append(mode);
    }
    openReview(dialog, line, editor);
  };
}

export function splitRequest(split, history, mutate) {
  if (resolved.has(split.proposal)) return;
  const target = document.getElementById("source-proposal");
  const data = target && productSource(target);
  const item = history.flatMap(turn => turn.knowledgeReviews ?? [])
    .find(item => item.id === split.proposal && !item.lesson && !item.lessonDraft);
  const source = data?.id === split.proposal ? sourceFor(data)
    : item && chatSource(item.id, item.proposal);
  if (!source) return;
  const line = button("Review split · " + split.facts.length + " facts", () =>
    reviewSplit(source, split.facts, line, mutate, applied => finish(source, applied)));
  line.classList.add("save-request");
  line.dataset.reviewSplit = source.id;
  line.setAttribute("aria-haspopup", "dialog");
  return line;
}

function productDraft(dialog, source, change, mutate) {
  const template = document.getElementById("product-draft");
  const form = template.content.querySelector("form").cloneNode(true);
  form.dataset.summary = change.summary ?? "";
  form.elements.revision.value = source.revision;
  if (source.forceFact) form.querySelector("[data-fact-limit]").dataset.forceFact = "true";
  const panel = form.querySelector("[data-rewrite-url]");
  panel.dataset.rewriteUrl += "/" + source.id + "/rewrite";
  const editor = form.elements.body;
  editor.value = source.original;
  dialog.append(form);
  bindKnowledgeText(editor, mutate);
  bindProductDecisions(form, source, mutate, split => finish(source, split, dialog));
  editor.addEventListener("input", () => editor.setCustomValidity(""));
  return editor;
}

export function entryReview(exchange, { id, lesson, proposal, lessonDraft }, post, mutate) {
  if (resolved.has(id)) return document.createDocumentFragment();
  const { original, change, confirmed } = proposal;
  const removal = change.operation === "remove";
  const verb = removal ? "Remove" : original ? "Replace" : "Create";
  const title = lessonDraft ? "Finish saving Lesson" : verb + (lesson ? " Lesson" : " Product knowledge");
  const line = button(title + " · " + (original?.summary ?? change.summary), open);
  line.id = "knowledge-review-" + id;
  line.classList.add("save-request");
  line.setAttribute("aria-haspopup", "dialog");
  line.setAttribute("aria-expanded", "false");

  function open() {
    const dialog = element("dialog", "", "save-review");
    const close = button("Close", () => dialog.close());
    const header = element("header", "", "chat-heading");
    header.append(element("h2", title), close);
    dialog.append(header);
    if (original) {
      dialog.append(element("h3", original.summary), element("p", original.category, "chat-info"),
        element("pre", original.body));
    }
    let editor;
    if (removal) {
      dialog.append(element("h3", "What changed"), element("p", change.change),
        element("h3", "Reason for removal"), element("p", change.reason),
        element("h3", "Evidence"), element("pre", change.evidence),
        element("p", "Removal takes this entry out of future lookups. Review history is preserved.",
          "knowledge-warning"));
    } else {
      dialog.append(element("h3", "Proposed text · " + change.summary),
        element("p", change.category ?? change.categories[0], "chat-info"));
      if (!lesson && !lessonDraft) {
        editor = productDraft(dialog, chatSource(id, proposal), change, mutate);
      } else dialog.append(element("pre", lessonDraft ?? change.content));
      if (!lesson && original && !lessonDraft) dialog.append(element("p",
        "Accept as Lesson saves your text separately and leaves Product knowledge unchanged.", "chat-info"));
    }
    const alert = element("p", "", "board-form-error");
    alert.setAttribute("role", "alert");
    const actions = element("div", "", "chat-actions");
    if (lessonDraft) {
      actions.append(button("Finish saving Lesson", () => decide("LESSON"), "primary-action"));
    } else {
      if (!confirmed) actions.append(button("Reject", () => decide("REJECT"), "secondary-action"));
      if (!lesson && !removal) {
        actions.append(button("Accept as Lesson", () => decide("LESSON"), "secondary-action"));
      }
      actions.append(button(removal ? (confirmed ? "Finish removal" : "Confirm removal") : verb + " entry",
        () => decide(verb.toUpperCase()), removal ? "primary-action ticket-delete-submit" : "primary-action"));
    }
    dialog.append(alert, actions);
    openReview(dialog, line, removal ? close : editor ?? "heading");

    async function decide(action) {
      const decision = { exchange, proposal: id, action, expected: original?.revision ?? "" };
      if (editor && action !== "REJECT") {
        if (!editor.value.trim()) {
          editor.setCustomValidity("Enter the resulting entry text.");
          editor.reportValidity();
          return;
        }
        decision.body = editor.value;
      }
      const trigger = document.activeElement;
      dialog.inert = true;
      try {
        const accepted = await post("knowledge/decision", decision,
          message => { alert.textContent = message; });
        if (accepted || !alert.textContent) dialog.close();
      } finally {
        dialog.inert = false;
        if (dialog.open) trigger.focus({ preventScroll: true });
      }
    }
  }
  return line;
}

export function knowledgeRequest({ exchange, saveRequest }, post) {
  const lesson = saveRequest.kind === "LESSON";
  const type = lesson ? "a Lesson" : "Product knowledge";
  const line = button("The AI has asked to save " + type, open);
  line.id = "save-request-" + exchange;
  line.classList.add("save-request");
  line.setAttribute("aria-haspopup", "dialog");
  line.setAttribute("aria-expanded", "false");

  function open() {
    const dialog = element("dialog", "", "save-review");
    const heading = element("h2", lesson ? "Save a Lesson" : "Save Product knowledge");
    const close = button("Close", () => dialog.close());
    const header = element("header", "", "chat-heading");
    header.append(heading, close);
    const note = element("p", lesson
      ? "Lessons offer engineering advice. Approval creates a new Lesson."
      : "Approval creates a new entry that guides future work on this board.", "chat-info");
    const details = element("section");
    details.append(element("h3", saveRequest.summary), element("p", saveRequest.category, "chat-info"),
      element("pre", saveRequest.content));
    const replacement = element("section");
    replacement.hidden = true;
    const alert = element("p", "", "board-form-error");
    alert.setAttribute("role", "alert");
    const actions = element("div", "", "chat-actions");
    const approve = button(lesson ? "Save Lesson" : "Save Product knowledge",
      () => decide("APPROVE"), "primary-action");
    const propose = button("Add to proposed", () => decide("PROPOSE"), "secondary-action");
    const overwrite = button("Overwrite…", async () => {
      disableFor(overwrite, "Loading existing entries…");
      alert.textContent = "";
      const finish = beginRequest();
      try {
        const response = await fetch(location.pathname + "/knowledge/" + exchange, { cache: "no-store" });
        if (!response.ok) throw new Error();
        const entries = await response.json();
        if (!dialog.open) return;
        if (!entries.length) {
          alert.textContent = "There are no existing entries of this type to overwrite.";
          return;
        }
        const target = chooseTarget(replacement, entries, decide, () => {
          alert.textContent = "";
          replacement.hidden = true;
          actions.hidden = false;
          hint.hidden = false;
          overwrite.focus();
        });
        hint.hidden = true;
        replacement.hidden = false;
        actions.hidden = true;
        choiceInput(target).focus();
      } catch {
        alert.textContent = "Could not load existing entries. Reopen the request to try again.";
      } finally {
        finish();
        disableFor(overwrite);
      }
    }, "secondary-action");
    actions.append(button("Reject", () => decide("REJECT"), "secondary-action review-reject"),
      overwrite, propose);
    if (!lesson) actions.append(button("Accept as Lesson", () => decide("LESSON"), "secondary-action"));
    actions.append(approve);
    const hint = element("p",
      "Add to proposed sends this entry to Knowledge → Proposed for later review.", "chat-info");
    dialog.append(header, note, details, replacement, hint, alert, actions);
    openReview(dialog, line);

    async function decide(action, target = {}) {
      const trigger = document.activeElement;
      dialog.inert = true;
      try {
        if (await post("knowledge", { exchange, action, ...target }, message => {
          alert.textContent = message;
        }) || !alert.textContent) dialog.close();
      } finally {
        dialog.inert = false;
        if (dialog.open) trigger.focus({ preventScroll: true });
      }
    }
  }
  return line;
}

function chooseTarget(section, entries, decide, back) {
  const label = element("h3", "Replace an existing entry");
  label.id = "overwrite-target-" + section.closest("dialog").dataset.request;
  const select = element("select");
  select.setAttribute("aria-labelledby", label.id);
  const prompt = new Option("Choose an entry…", "", true, true);
  prompt.dataset.prompt = "";
  select.add(prompt);
  for (const entry of entries) {
    select.add(new Option(entry.summary + " · " + entry.categories.join(", "), entry.id));
  }
  function selected() {
    const id = choiceValue(targets);
    return entries.find(entry => entry.id === id);
  }
  const current = element("div");
  const actions = element("div", "", "chat-actions");
  const confirm = button("Overwrite", () => {
    const target = selected();
    if (target) decide("OVERWRITE", { target: target.id, expected: target.revision });
  });
  confirm.className = "primary-action";
  const promptTitle = "Choose an entry to overwrite.";
  disableFor(confirm, promptTitle);
  actions.append(button("Back", back, "secondary-action"), confirm);
  section.replaceChildren(label, select, current, actions);
  const targets = renderAdaptiveChoice(select);
  targets.onchange = () => {
    const entry = selected();
    disableFor(confirm, !entry && promptTitle);
    current.replaceChildren();
    if (!entry) return;
    current.append(element("h3", entry.summary), element("pre", entry.content),
      element("p", "The saved summary, category and text will be replaced.", "chat-info"));
  };
  return targets;
}
