import { disableFor } from "./button-state.js";
import { button, element } from "./investigation-review.js";
import { beginRequest } from "./request-progress.js";
import { openReview } from "./investigation-knowledge.js";
import { choiceInput, choiceValue, renderAdaptiveChoice } from "./single-choice.js";
import { moveDestination } from "./category-destination.js";
import { clearFieldError, revealError, showFieldError } from "./field-errors.js";

export function bindCategory(label) {
  if (!label) return;
  label.setAttribute("aria-expanded", "false");
  label.onclick = () => {
    const draft = label.dataset;
    const reference = draft.categoryId || draft.name;
    open(label, "Category details", "?draft=" + encodeURIComponent(reference), (dialog, data) => {
      label.textContent = "Category · " + data.selected.name;
      const compare = element("div", "", "category-compare");
      compare.append(values("Saved · " + data.selected.name, data.selected.instructions, data.color));
      if (draft.instructions !== data.selected.instructions || draft.color !== data.color) {
        compare.append(values("Editor draft at opening · unsaved", draft.instructions, draft.color));
      }
      dialog.append(compare, contents(data.selected));
    });
  };
}

export function categoryRequest(turn, post) {
  const change = turn.categoryChange;
  const title = { EDIT: "Review category changes", MERGE: "Review category merge",
    DELETE: "Review category deletion" }[change.action];
  const line = button(title, () => open(line, title, "/" + turn.exchange, (dialog, data) => {
    const fields = { exchange: turn.exchange, expected: data.expected };
    const error = element("p", "", "board-form-error");
    error.setAttribute("role", "alert");
    error.tabIndex = -1;
    const apply = button("Apply changes", async () => {
      if (dialog.inert || apply.disabled || apply.hidden) return;
      let invalid;
      let accepted = false;
      error.textContent = "";
      for (const field of dialog.querySelectorAll('[aria-invalid="true"]')) clearFieldError(field);
      disableFor(apply, "Saving category changes…");
      dialog.inert = true;
      dialog.closedBy = "none";
      try {
        accepted = await post("category", fields, (message, key) => {
          invalid = key && review.field?.(key);
          if (invalid) showFieldError(invalid, message);
          else error.textContent = message;
        });
      } catch {
        // A lost response cannot establish whether the change was saved.
      } finally {
        dialog.inert = false;
        dialog.closedBy = "closerequest";
      }
      if (accepted) {
        if (change.action === "MERGE") completed(dialog, data, fields.survivor);
        else dialog.close();
      } else if (invalid || error.textContent) {
        review.update();
        if (invalid) revealError(invalid);
        else (apply.disabled ? error : apply).focus();
      } else {
        apply.hidden = true;
        error.textContent = "Change unconfirmed. Check the latest conversation and category list " +
          "before reopening this review to retry.";
        error.focus();
      }
    });
    apply.className = "primary-action";
    dialog.append(element("p", change.reason));
    const review = change.action === "DELETE" ? removal(dialog, data, apply, fields)
      : compare(dialog, data, change, apply, fields);
    review.update();
    const actions = element("div", "", "chat-actions");
    actions.append(button("Dismiss", () => dialog.close(), "secondary-action"), apply);
    dialog.append(error, actions);
  }));
  line.id = "category-request-" + turn.exchange;
  line.classList.add("save-request");
  line.setAttribute("aria-haspopup", "dialog");
  line.setAttribute("aria-expanded", "false");
  return line;
}

function completed(dialog, data, survivor) {
  const retired = survivor === data.selected.name ? data.other.name : data.selected.name;
  const heading = dialog.querySelector("h2");
  heading.textContent = "Categories merged";
  const message = element("p", "Existing links now resolve to " + survivor +
    ". Permanently deleted " + retired + " and its name aliases.", "chat-info");
  dialog.dataset.complete = "";
  dialog.replaceChildren(heading, message, button("Close", () => dialog.close(), "primary-action"));
  heading.focus();
}

async function open(line, title, suffix, render) {
  const dialog = element("dialog", "", "save-review category-review");
  const close = button("Close", () => dialog.close());
  const header = element("header", "", "chat-heading");
  header.append(element("h2", title), close);
  const status = element("p", "Loading category…", "chat-info");
  status.setAttribute("role", "status");
  dialog.append(header, status);
  openReview(dialog, line);
  const finish = beginRequest();
  try {
    const response = await fetch(location.pathname + "/category" + suffix, { cache: "no-store" });
    if (!response.ok) throw new Error();
    const data = await response.json();
    if (dialog.open) render(dialog, data);
    status.remove();
  } catch {
    status.textContent = "Category unavailable. Check for a merge, deletion or completed review.";
  } finally {
    finish();
  }
}

function values(title, body, rgb) {
  const block = element("section");
  const color = element("p", rgb || "No color", "category-color");
  if (rgb) {
    const swatch = element("span");
    swatch.style.backgroundColor = rgb;
    color.prepend(swatch);
  }
  block.append(element("h3", title), color, element("pre", body || "No instructions"));
  return block;
}

function contents(item) {
  const block = element("section");
  block.append(element("h3", item.name), element("p", "Aliases · " + (item.aliases.join(", ") || "None")));
  for (const [title, records] of [["Product knowledge", item.products], ["Lessons", item.lessons],
    ["Ticket links", item.tickets]]) {
    const details = element("details");
    details.append(element("summary", title + " (" + records.length + ")"));
    details.open = records.length > 0 && records.length <= 4;
    for (const record of records) {
      const ticket = title === "Ticket links";
      const label = ticket ? record.title : record.summary;
      details.append(element("p", ticket && record.id ? record.title + " · " + record.id : label));
      if (record.content && (title !== "Product knowledge" || record.content !== label)) {
        details.append(element("pre", record.content));
      }
    }
    if (records.length) block.append(details);
  }
  return block;
}

function compare(dialog, data, change, apply, fields) {
  const { selected, other, color, otherColor } = data;
  const columns = element("div", "", "category-compare");
  columns.append(values("Saved · " + selected.name, selected.instructions, color));
  dialog.append(columns);
  if (!other) {
    columns.append(values("Proposed", change.instructions ?? selected.instructions, change.color ?? color));
    return { update: () => { disableFor(apply); } };
  }
  columns.append(values("Saved · " + other.name, other.instructions, otherColor));
  dialog.append(contents(selected), contents(other),
    element("p", "Existing UUID references stay in place and resolve to the surviving category. " +
      "The other category and its name aliases are permanently deleted."));
  const label = element("h3", "Surviving name");
  label.id = "survivor-" + dialog.dataset.request;
  const select = element("select");
  select.setAttribute("aria-labelledby", label.id);
  for (const { name } of [selected, other]) {
    select.add(new Option(name, name, name === change.survivor, name === change.survivor));
  }
  dialog.append(label, select);
  const survivor = renderAdaptiveChoice(select);
  const resolution = element("textarea");
  resolution.rows = 5;
  resolution.value = change.instructions ?? "";
  if (data.conflict) {
    const instruction = element("label", "Resolve the conflicting instructions");
    instruction.append(resolution);
    dialog.append(instruction);
  }
  const result = element("div");
  function update() {
    fields.survivor = choiceValue(survivor);
    fields.resolution = resolution.value;
    const text = data.conflict ? resolution.value
      : change.instructions ?? (selected.instructions.trim() ? selected.instructions : other.instructions);
    disableFor(apply, data.conflict && !resolution.value.trim()
      && "Resolve the conflicting instructions first.");
    result.replaceChildren(values("Result · " + fields.survivor, text,
      change.color ?? (fields.survivor === selected.name ? color : otherColor)));
  }
  survivor.onchange = resolution.oninput = update;
  dialog.append(result);
  apply.textContent = "Merge categories";
  return { update, field: key => key === "survivor" ? choiceInput(survivor)
    : key === "resolution" && data.conflict ? resolution : null };
}

function removal(dialog, data, apply, fields) {
  const item = data.selected;
  dialog.append(values("Remove · " + item.name, item.instructions, data.color), contents(item),
    element("p", "Aliases will be removed. Ticket links remain and missing categories appear in Problems."));
  apply.textContent = "Delete category";
  if (data.ambiguous) {
    dialog.append(element("p", "Assign each entry to one category before deleting."));
    return { update: () => disableFor(apply, "Assign each entry to one category first.") };
  }
  const entries = item.products.length + item.lessons.length;
  const destination = element("input");
  let target = destination;
  if (entries) {
    const label = element("label", "Move all entries to an existing or new category");
    label.htmlFor = destination.id = "move-destination";
    destination.name = "destination";
    destination.type = "text";
    destination.setAttribute("list", "move-categories");
    const list = element("datalist");
    list.id = "move-categories";
    for (const name of data.destinations) list.append(new Option(name, name));
    dialog.append(label, destination, list);
    target = moveDestination(destination);
  }
  const permanent = element("input");
  permanent.type = "checkbox";
  const label = element("label", entries
    ? " Permanently delete this category and all its entries." : " Permanently delete this category.");
  label.prepend(permanent);
  dialog.append(label);
  function update() {
    fields.destination = (target === destination ? destination.value : choiceValue(target) ?? "").trim();
    fields.confirm = permanent.checked;
    target.disabled = permanent.checked;
    destination.disabled = permanent.checked || destination.hidden;
    permanent.disabled = Boolean(fields.destination);
    disableFor(apply, !fields.confirm && !fields.destination && (entries
      ? "Choose a destination or confirm permanent deletion."
      : "Confirm permanent deletion first."));
    apply.textContent = fields.destination ? "Move entries and delete category" : "Delete category";
  }
  permanent.onchange = target.onchange = destination.oninput = update;
  return { update, field: key => key === "destination" && entries
    ? destination.hidden ? choiceInput(target) : destination : null };
}
