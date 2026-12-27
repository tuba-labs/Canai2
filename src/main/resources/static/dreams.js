import { disableFor } from "./button-state.js";
import { mutate } from "./restart.js";
import { confirmRemoval } from "./dialogs.js";
import { revealError, showFieldError } from "./field-errors.js";
import { choiceInput, choiceValue, renderAdaptiveChoice } from "./single-choice.js";

function bindRejection(form, group, run) {
  const button = form.querySelector('[value="REJECT_ALL"]');
  button.disabled = false;
  let confirmed = false;
  form.addEventListener("submit", async event => {
    if (confirmed) return;
    event.preventDefault();
    if (event.submitter !== button) return;
    const count = form.dataset.count;
    const name = group.dataset.name || "Other";
    if (!await confirmRemoval({
      title: "Reject " + count + " pending " + (count === "1" ? "suggestion" : "suggestions") +
        " in “" + name + "”?",
      message: "This records rejection for the " + run.querySelector("h2").textContent +
        " run. " + form.querySelector(".settings-note").textContent.trim(),
      keep: "Keep suggestions", action: "Reject all (" + count + ")", opener: button
    })) return;
    confirmed = true;
    try {
      form.requestSubmit(button);
    } finally {
      confirmed = false;
    }
  });
}

function validateReview(event) {
  const choice = event.submitter?.value;
  const fields = event.target.elements;
  let first;
  function invalid(field, message) {
    showFieldError(field, message);
    first ??= field;
  }
  if (choice === "RENAME" && !fields.newName.value.trim()) {
    invalid(fields.newName, "Enter a new category name.");
  }
  if (choice === "ACCEPT" || choice === "PUBLISH") {
    if (fields.instructions && !fields.instructions.checked) {
      invalid(fields.instructions, "Confirm the replacement or reject this suggestion.");
    }
  }
  if (["ACCEPT", "LESSON", "PUBLISH", "MOVE"].includes(choice) && fields.content) {
    if (fields.summary.type !== "hidden" && !fields.summary.value.trim()) {
      invalid(fields.summary, "Enter a summary.");
    }
    if (!fields.content.value.trim()) invalid(fields.content, "Enter the text to save.");
  }
  if (["MOVE", "MERGE"].includes(choice) && !fields.destination.value) {
    const control = event.target.querySelector("select[name=destination], .segments");
    invalid(choiceInput(control), "Choose another category.");
  }
  if (first) {
    event.preventDefault();
    revealError(first);
  }
}

function navigate(run) {
  const list = run.querySelector("[data-category]");
  if (!list) return;
  const select = renderAdaptiveChoice(list);
  const groups = [...run.querySelectorAll("[data-group]")];
  const previous = run.querySelector("[data-prev]");
  const next = run.querySelector("[data-next]");
  const key = location.pathname + "/" + run.id;
  let current;
  function remember(id) {
    try {
      localStorage.setItem(key, id);
    } catch {
      // The URL still identifies the selected finding when storage is disabled.
    }
  }

  function show(article, updateHash = false) {
    current = article;
    const group = article.closest("[data-group]");
    const items = [...group.querySelectorAll("article")];
    const index = items.indexOf(article);
    const name = group.dataset.name || "";
    if (select.matches("select")) select.value = name;
    else for (const input of select.elements) input.checked = input.value === name;
    groups.forEach(row => row.hidden = row !== group);
    items.forEach(row => row.hidden = row !== article);
    disableFor(previous, index === 0 && "This is the first finding.");
    disableFor(next, index === items.length - 1 && "This is the last finding.");
    run.querySelector("[data-position]").textContent = (index + 1) + " of " + items.length;
    remember(article.id);
    if (updateHash) history.replaceState(null, "", "#" + article.id);
  }

  function restore() {
    const target = document.getElementById(location.hash.slice(1));
    let saved;
    try {
      saved = document.getElementById(localStorage.getItem(key));
    } catch {
      saved = null;
    }
    const pending = row => row && run.contains(row) && row.closest("[data-group]");
    show(pending(target) ? target : pending(saved) ? saved : groups[0].querySelector("article"));
  }

  run.addEventListener("submit", validateReview);
  for (const form of run.querySelectorAll("[data-group] form")) {
    const group = form.closest("[data-group]");
    if (form.matches(".dream-reject")) bindRejection(form, group, run);
    form.addEventListener("canai-saved", event => {
      const choice = event.detail.get("choice");
      if (choice === "INVESTIGATE" || choice === "MOVE") return;
      const items = [...group.querySelectorAll("article")];
      const nextItem = items[items.indexOf(current) + 1] || items.find(row => row !== current);
      if (nextItem) remember(nextItem.id);
    });
  }

  select.onchange = () => {
    const group = groups.find(row => row.dataset.name === choiceValue(select));
    show(group.querySelector("article"), true);
  };
  previous.onclick = () => show(current.previousElementSibling, true);
  next.onclick = () => show(current.nextElementSibling, true);
  window.addEventListener("hashchange", restore);
  restore();
}

function reveal() {
  const target = document.getElementById(location.hash.slice(1));
  if (!target && location.pathname.endsWith("/knowledge/proposals")
      && /^#(run|review)-[0-9a-f-]{36}$/.test(location.hash)) {
    location.replace("history" + location.hash);
    return;
  }
  if (!target?.matches(".dream-run article")) return;
  for (let parent = target.parentElement; parent; parent = parent.parentElement) {
    if (parent.matches("details")) parent.open = true;
  }
  target.scrollIntoView({ block: "nearest" });
}

function rewrite(panel) {
  const form = panel.closest("form");
  const preview = panel.querySelector("[data-preview]");
  const request = panel.querySelector("[data-request]");
  const status = panel.querySelector("[role=status]");
  const fields = form.elements;
  const snapshot = () => JSON.stringify([fields.summary.value, fields.content.value,
    fields.guidance.value]);
  let before;

  function unchanged() {
    if (before === snapshot()) return true;
    preview.hidden = true;
    status.textContent = "The draft changed. Request a new rewrite.";
    return false;
  }

  request.onclick = async () => {
    before = snapshot();
    disableFor(request, "Rewriting the finding…");
    preview.hidden = true;
    status.textContent = "Rewriting…";
    try {
      const body = new FormData();
      for (const name of ["settingsToken", "summary", "content", "guidance"]) {
        body.set(name, fields[name].value);
      }
      const response = await mutate(form.action + "/rewrite", {
        method: "POST", body, progress: "Rewriting finding…", trigger: request
      }, true);
      if (!response.ok) throw new Error();
      const draft = await response.json();
      if (!unchanged()) return;
      preview.querySelector("input").value = draft.summary;
      preview.querySelector("textarea").value = draft.content;
      preview.hidden = false;
      status.textContent = "Review the suggestion. Applying it leaves the finding pending.";
    } catch {
      status.textContent = "Rewrite unavailable. Your draft is unchanged.";
    } finally {
      disableFor(request);
    }
  };
  panel.querySelector("[data-apply]").onclick = () => {
    if (!unchanged()) return;
    fields.summary.value = preview.querySelector("input").value;
    fields.content.value = preview.querySelector("textarea").value;
    fields.summary.dispatchEvent(new Event("input", { bubbles: true }));
    fields.content.dispatchEvent(new Event("input", { bubbles: true }));
    preview.hidden = true;
    panel.open = false;
    fields.content.focus();
  };
}

for (const select of document.querySelectorAll(".dream-run form select")) renderAdaptiveChoice(select);
document.querySelectorAll(".dream-run").forEach(navigate);
document.querySelectorAll("[data-rewrite]").forEach(rewrite);
window.addEventListener("hashchange", reveal);
reveal();
