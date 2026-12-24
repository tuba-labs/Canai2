import { confirmRemoval } from "./dialogs.js";

function preview(boxes, describe) {
  const items = boxes.slice(0, 5).map(describe);
  if (boxes.length > items.length) items.push(`… and ${boxes.length - items.length} more`);
  return items;
}

export function deletionReviews(action, checked) {
  const count = checked.length;
  if (action === "DELETE") {
    const noun = count === 1 ? "ticket" : "tickets";
    return [{
      title: `Delete ${count} selected To do ${noun}?`,
      message: "This removes the selected tickets, their attachments and their history from the board.",
      items: preview(checked, box => {
        const title = box.closest(".ticket-card")?.querySelector("h3")?.textContent.trim();
        const id = box.dataset.selectionKey ?? box.value.split(":")[0];
        return title ? id + " · " + title : id;
      }),
      keep: "Keep " + noun, action: "Delete " + noun
    }];
  }
  const noun = count === 1 ? "investigation" : "investigations";
  const title = box => box.closest(".investigation-choice")?.querySelector("strong")?.textContent.trim()
    || box.value.split(":")[0];
  const ongoing = checked.filter(box =>
    box.closest(".investigation-choice")?.querySelector(".ongoing-interview"));
  const reviews = [{
    title: `Delete ${count} selected ${noun}?`,
    message: "All messages and files will be deleted. Created tickets will remain.",
    items: preview(checked, title), keep: "Keep " + noun,
    action: ongoing.length ? "Review ongoing interviews" : "Delete " + noun
  }];
  if (ongoing.length) {
    const warning = ongoing.length === 1 ? "One interview is in progress."
      : `${ongoing.length} interviews are in progress.`;
    reviews.push({
      title: `Delete ${count} selected ${noun} anyway?`,
      message: warning + " You won't be able to resume after deletion.",
      items: preview(ongoing, title), keep: "Keep " + noun, action: "Delete " + noun
    });
  }
  return reviews;
}

// Polling can replace both the menu and its selection while the dialog is open.
export async function reviewDeletion(form, button, checked, checkedSelection) {
  const id = form.id;
  const action = button.value;
  const revisions = new Set(checked.map(box => box.value));
  const fallback = () => document.getElementById(id)?.closest("details")?.querySelector("summary");
  for (const review of deletionReviews(action, checked)) {
    if (!await confirmRemoval({ ...review, opener: button, fallback })) return;
  }
  const current = document.getElementById(id);
  const selected = current ? checkedSelection(current) : [];
  const submitter = current?.querySelector(`button[value="${action}"]:enabled`);
  if (submitter && selected.length === revisions.size && selected.every(box => revisions.has(box.value))) {
    return submitter;
  }
  const area = current?.closest(".lane") ?? document.querySelector("main");
  area.querySelector("[data-selection-changed]")?.remove();
  const alert = document.createElement("p");
  alert.dataset.selectionChanged = "";
  alert.className = "board-form-error";
  alert.setAttribute("role", "alert");
  alert.textContent = "The selection changed. Review the current items before deleting.";
  area.prepend(alert);
}
