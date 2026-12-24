import { button, element } from "./investigation-review.js";
import { beginRequest } from "./request-progress.js";

// The transcript is rebuilt when another reply arrives. Keep an open review with its exchange.
export function syncKnowledgeReview(page) {
  const dialog = page.querySelector(".save-review[open]");
  if (!dialog) return;
  const request = document.getElementById(dialog.dataset.request);
  if (request) request.setAttribute("aria-expanded", "true");
  else dialog.close();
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
    dialog.setAttribute("aria-label", heading.textContent);
    const close = button("Close", () => dialog.close());
    close.autofocus = true;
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
      overwrite.disabled = true;
      alert.textContent = "";
      const finish = beginRequest();
      try {
        const response = await fetch(location.pathname + "/knowledge/" + exchange, { cache: "no-store" });
        if (!response.ok) throw new Error();
        const entries = await response.json();
        if (!entries.length) {
          alert.textContent = "There are no existing entries of this type to overwrite.";
          return;
        }
        chooseTarget(replacement, entries, decide, () => {
          alert.textContent = "";
          replacement.hidden = true;
          actions.hidden = false;
          hint.hidden = false;
          overwrite.focus();
        });
        hint.hidden = true;
        replacement.hidden = false;
        actions.hidden = true;
        replacement.querySelector("select").focus();
      } catch {
        alert.textContent = "Could not load existing entries. Reopen the request to try again.";
      } finally {
        finish();
        overwrite.disabled = false;
      }
    }, "secondary-action");
    actions.append(button("Reject", () => decide("REJECT"), "secondary-action review-reject"),
      overwrite, propose, approve);
    const hint = element("p",
      "Add to proposed sends this entry to Knowledge → Proposed for later review.", "chat-info");
    dialog.append(header, note, details, replacement, hint, alert, actions);
    dialog.dataset.request = line.id;
    line.closest(".investigation").append(dialog);
    line.setAttribute("aria-expanded", "true");
    dialog.onclose = () => {
      const request = document.getElementById(line.id);
      request?.setAttribute("aria-expanded", "false");
      if (request && request !== line) request.focus({ preventScroll: true });
      dialog.remove();
    };
    dialog.showModal();

    async function decide(action, target = {}) {
      dialog.inert = true;
      try {
        if (await post("knowledge", { exchange, action, ...target }, message => {
          alert.textContent = message;
        }) || !alert.textContent) dialog.close();
      } finally {
        dialog.inert = false;
      }
    }
  }
  return line;
}

function chooseTarget(section, entries, decide, back) {
  const label = element("label", "Replace an existing entry");
  const select = element("select");
  select.add(new Option("Choose an entry…", ""));
  for (const entry of entries) {
    select.add(new Option(entry.summary + " · " + entry.categories.join(", "), entry.id));
  }
  label.append(select);
  const current = element("div");
  const actions = element("div", "", "chat-actions");
  const confirm = button("Overwrite", () => {
    const target = entries[select.selectedIndex - 1];
    decide("OVERWRITE", { target: target.id, expected: target.revision });
  });
  confirm.className = "primary-action";
  confirm.disabled = true;
  select.onchange = () => {
    const entry = entries[select.selectedIndex - 1];
    confirm.disabled = !entry;
    current.replaceChildren();
    if (!entry) return;
    current.append(element("h3", entry.summary), element("pre", entry.content),
      element("p", "The saved summary, category and text will be replaced.", "chat-info"));
  };
  actions.append(button("Back", back, "secondary-action"), confirm);
  section.replaceChildren(label, current, actions);
}
