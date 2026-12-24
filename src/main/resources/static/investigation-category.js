import { button, element } from "./investigation-review.js";
import { beginRequest } from "./request-progress.js";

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
    const apply = button("Apply changes", async () => {
      apply.disabled = true;
      dialog.inert = true;
      dialog.closedBy = "none";
      try {
        if (await post("category", fields, message => error.textContent = message)) {
          if (change.action === "MERGE") {
            const retired = fields.survivor === data.selected.name ? data.other.name : data.selected.name;
            const message = element("p", "Existing links now resolve to " + fields.survivor +
              ". Permanently deleted " + retired + " and its name aliases.", "chat-info");
            message.setAttribute("role", "status");
            dialog.replaceChildren(message, button("Close", () => dialog.close()));
          } else {
            dialog.close();
          }
        } else if (!error.textContent) {
          error.textContent = "Check the conversation and reopen this review before trying again.";
        }
      } finally {
        dialog.inert = false;
        dialog.closedBy = "closerequest";
        if (error.textContent) error.scrollIntoView({ block: "nearest" });
      }
    });
    apply.className = "primary-action";
    dialog.append(element("p", change.reason));
    if (change.action === "DELETE") removal(dialog, data, apply, fields);
    else compare(dialog, data, change, apply, fields);
    const actions = element("div", "", "chat-actions");
    actions.append(button("Dismiss", () => dialog.close()), apply);
    dialog.append(error, actions);
  }));
  line.id = "category-request-" + turn.exchange;
  line.classList.add("save-request");
  line.setAttribute("aria-haspopup", "dialog");
  line.setAttribute("aria-expanded", "false");
  return line;
}

async function open(line, title, suffix, render) {
  const dialog = element("dialog", "", "save-review category-review");
  dialog.dataset.request = line.id;
  dialog.setAttribute("aria-label", title);
  const close = button("Close", () => dialog.close());
  const header = element("header", "", "chat-heading");
  header.append(element("h2", title), close);
  const status = element("p", "Loading category…", "chat-info");
  status.setAttribute("role", "status");
  dialog.append(header, status);
  line.closest(".investigation").append(dialog);
  line.setAttribute("aria-expanded", "true");
  dialog.onclose = () => {
    const trigger = document.getElementById(line.id);
    trigger?.setAttribute("aria-expanded", "false");
    trigger?.focus({ preventScroll: true });
    dialog.remove();
  };
  dialog.showModal();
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
    return;
  }
  columns.append(values("Saved · " + other.name, other.instructions, otherColor));
  dialog.append(contents(selected), contents(other),
    element("p", "Existing UUID references stay in place and resolve to the surviving category. " +
      "The other category and its name aliases are permanently deleted."));
  const label = element("label", "Surviving name");
  const survivor = element("select");
  for (const item of [selected, other]) survivor.add(new Option(item.name, item.name));
  survivor.value = change.survivor;
  label.append(survivor);
  dialog.append(label);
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
    fields.survivor = survivor.value;
    fields.resolution = resolution.value;
    const text = data.conflict ? resolution.value
      : change.instructions ?? (selected.instructions.trim() ? selected.instructions : other.instructions);
    apply.disabled = data.conflict && !resolution.value.trim();
    result.replaceChildren(values("Result · " + survivor.value, text,
      change.color ?? (survivor.value === selected.name ? color : otherColor)));
  }
  survivor.onchange = resolution.oninput = update;
  update();
  dialog.append(result);
  apply.textContent = "Merge categories";
}

function removal(dialog, data, apply, fields) {
  const item = data.selected;
  dialog.append(values("Remove · " + item.name, item.instructions, data.color), contents(item),
    element("p", "Aliases will be removed. Ticket links remain and missing categories appear in Problems."));
  apply.disabled = true;
  apply.textContent = "Delete category";
  if (data.ambiguous) {
    dialog.append(element("p", "Assign each entry to one category before deleting."));
    return;
  }
  const entries = item.products.length + item.lessons.length;
  const destination = element("input");
  if (entries) {
    const label = element("label", "Move all entries to an existing or new category");
    destination.type = "text";
    destination.setAttribute("list", "move-categories");
    const list = element("datalist");
    list.id = "move-categories";
    for (const name of data.destinations) list.append(new Option(name, name));
    label.append(destination, list);
    dialog.append(label);
  }
  const permanent = element("input");
  permanent.type = "checkbox";
  const label = element("label", entries
    ? " Permanently delete this category and all its entries." : " Permanently delete this category.");
  label.prepend(permanent);
  dialog.append(label);
  permanent.onchange = destination.oninput = () => {
    fields.destination = destination.value.trim();
    fields.confirm = permanent.checked;
    destination.disabled = permanent.checked;
    permanent.disabled = Boolean(fields.destination);
    apply.disabled = !fields.confirm && !fields.destination;
    apply.textContent = fields.destination ? "Move entries and delete category" : "Delete category";
  };
}
