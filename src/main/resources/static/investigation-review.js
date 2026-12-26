import { disableFor } from "./button-state.js";
import { confirmRemoval, openDialog } from "./dialogs.js";
import { proposalOrder } from "./proposal-order.js";

export function element(tag, text = "", style = "") {
  const node = document.createElement(tag);
  node.textContent = text;
  node.className = style;
  return node;
}

export function button(label, action, style = "chat-text-button") {
  const control = element("button", label, style);
  control.type = "button";
  control.onclick = action;
  return control;
}

export async function confirmInvestigationDeletion(chat, opener) {
  const review = {
    opener, keep: "Keep investigation",
    title: "Delete investigation “" + chat.title + "”?",
    message: "All messages and files will be deleted. Created tickets will remain.",
    action: chat.interview ? "Review ongoing interview" : "Delete investigation"
  };
  if (!await confirmRemoval(review)) return false;
  return !chat.interview || confirmRemoval({ ...review,
    message: "An interview is in progress. You won't be able to resume it after deletion.",
    action: "Delete investigation"
  });
}

function historyDetails(card, draft, files) {
  const dialog = card.querySelector("dialog");
  const fields = {
    title: draft.title, text: draft.text,
    goals: draft.proposedTestableGoals.join("\n"), categories: draft.categories.join(", ")
  };
  for (const [name, value] of Object.entries(fields)) {
    const field = dialog.querySelector("[name=" + name + "]");
    field.readOnly = true;
    field.value = value;
  }
  const attachments = dialog.querySelector("fieldset");
  for (const file of files) {
    if (!draft.attachmentIds.includes(file.id)) continue;
    attachments.append(element("span", file.name));
    attachments.hidden = false;
  }
  const model = engine => [engine.model || engine.harness, engine.effort].filter(Boolean).join(" · ");
  dialog.querySelector(".chat-info").textContent = "Design · " + model(draft.designEngine)
    + " / Implementation · " + model(draft.implementationEngine);
  dialog.querySelector("button").onclick = () => dialog.close();
  return dialog;
}

function check(parent, text, checked) {
  const label = element("label");
  const input = element("input");
  input.type = "checkbox";
  input.checked = checked;
  label.append(input, " " + text);
  parent.append(label);
  return input;
}

function existingTickets(choices, ids, board, number) {
  const selected = ids.map(id => {
    const row = element("div");
    const input = check(row, "", true);
    input.setAttribute("aria-label", "Keep prerequisite " + id);
    const link = ticketLink(board, id);
    link.target = "_blank";
    link.rel = "noopener";
    row.append(link);
    choices.append(row);
    return { id, input };
  });
  const other = element("input");
  other.type = "text";
  other.placeholder = ids.length ? "Other ticket IDs" : "Existing ticket IDs";
  other.setAttribute("aria-label", other.placeholder + " for proposal " + number);
  other.title = "Enter full ticket IDs separated by commas or spaces";
  choices.append(other);
  const read = () => selected.filter(item => item.input.checked).map(item => item.id)
    .concat(other.value?.trim().split(/[\s,]+/).filter(Boolean) || []);
  function validate() {
    const links = read();
    const invalid = links.some(id => !/^CA-[0-9]{6}-[A-HJ-NP-Z2-9]{6}$/.test(id));
    const error = invalid ? "Enter full ticket IDs such as CA-260101-ABC234."
      : new Set(links).size !== links.length ? "Remove duplicate prerequisites." : "";
    if (!error) return true;
    other.setCustomValidity(error);
    other.reportValidity();
    other.setCustomValidity("");
    return false;
  }
  return { read, validate };
}

function suggestion(card, draft, files, url, register, reject, number, titles, board) {
  const open = card.querySelector("h3 button");
  const labels = card.querySelector(".ticket-category-labels");
  const actions = card.querySelector("footer");
  open.textContent = titles[number - 1];
  labels.replaceChildren(...draft.categories.map(name => element("li", name)));
  labels.hidden = !draft.categories.length;
  if (!url) {
    actions.remove();
    let dialog;
    open.onclick = () => {
      dialog ??= historyDetails(card, draft, files);
      // Keep an open proposal alive when a conversation refresh rebuilds its card.
      card.closest(".investigation").append(dialog);
      dialog.onclose = () => { if (!dialog.open) dialog.remove(); };
      openDialog(dialog, { focus: "heading", opener: open,
        fallback: () => document.getElementById(open.id) ?? document.getElementById("transcript") });
    };
    const targets = draft.dependsOn.map(n => titles[n - 1]).concat(draft.dependsOnTicketIds || []);
    if (targets.length) {
      card.append(element("p", "Depends on " + targets.join(", ")));
    }
    return;
  }

  card.querySelector("dialog").remove();
  const ready = actions.querySelector("[name=ready]");
  const skipDesign = actions.querySelector("[name=skipDesign]");
  const aiTests = actions.querySelector("[name=aiTests]");
  const edit = actions.querySelector("[data-review]");
  const title = element("a", open.textContent);
  title.target = edit.target;
  title.rel = edit.rel;
  open.replaceWith(title);
  const group = element("fieldset", "", "proposal-files");
  actions.before(group);
  const box = check(group, "Include in selected tickets", true);
  box.setAttribute("aria-label", "Include " + title.textContent);
  box.parentElement.hidden = titles.length === 1;
  const links = element("div", "", "settings-row");
  const choices = element("div", "", "settings-control");
  links.append(element("span", "Depends on", "settings-label"), choices);
  group.append(links);
  const edges = titles.slice(0, number - 1).map((label, index) => {
    const target = index + 1;
    const row = element("div");
    choices.append(row);
    const input = check(row, label, draft.dependsOn.includes(target));
    return { target, input, row };
  });
  const existing = existingTickets(choices, draft.dependsOnTicketIds || [], board, number);
  const selected = () => edges.filter(edge => !edge.row.hidden && edge.input.checked)
    .map(edge => edge.target);
  const read = () => ({
    number, title: draft.title, text: draft.text, goals: draft.proposedTestableGoals,
    categories: draft.categories, attachmentIds: draft.attachmentIds,
    ready: ready.checked, skipDesign: skipDesign.checked, aiTests: aiTests.checked,
    dependsOn: selected(), dependsOnTicketIds: existing.read()
  });
  const submit = actions.querySelector("[data-register]");
  const hint = actions.querySelector(".chat-info");
  const error = actions.querySelector("[role=alert]");
  hint.setAttribute("role", "status");
  const report = message => {
    error.textContent = message;
    error.hidden = !message;
  };
  submit.onclick = () => register([number], report);
  const decline = actions.querySelector(".reject-suggestion");
  decline.onclick = () => reject(number, report, decline);
  decline.setAttribute("aria-label", "Reject suggestion " + title.textContent);
  function checkEditor(event) {
    if (!existing.validate()) event.preventDefault();
  }
  title.onclick = edit.onclick = checkEditor;
  function update(options, revision) {
    card.dataset.tone = ready.checked ? "ready" : "";
    url.searchParams.set("revision", revision);
    url.searchParams.set("ready", ready.checked);
    url.searchParams.set("skipDesign", skipDesign.checked);
    url.searchParams.set("aiTests", aiTests.checked);
    url.searchParams.set("reviewed", true);
    url.searchParams.delete("existing");
    for (const id of existing.read()) url.searchParams.append("existing", id);
    url.searchParams.delete("prerequisites");
    for (const n of selected()) url.searchParams.append("prerequisites", n);
    const earlier = [...options.values()].filter(item => item.number < number);
    url.searchParams.set("reviewOptions", JSON.stringify(earlier));
    title.href = edit.href = url.href;
    const required = proposalOrder(selected(), options);
    hint.hidden = !required.length;
    hint.textContent = "Will register first · " + required.map(n => titles[n - 1]).join(", ");
  }
  const controls = [...card.children];
  let declined = false;
  function rejection(rejected, undo) {
    if (rejected === declined) return;
    declined = rejected;
    const focused = card.contains(document.activeElement);
    if (rejected) {
      const restore = button("Undo rejection", undo);
      restore.className = "secondary-action";
      restore.setAttribute("aria-label", "Undo rejection of " + title.textContent);
      const notice = element("div", "", "chat-actions");
      notice.append(element("span", title.textContent + " · Rejected", "chat-info"), restore);
      card.replaceChildren(notice);
      card.removeAttribute("data-tone");
      if (focused) restore.focus({ preventScroll: true });
    } else {
      card.replaceChildren(...controls);
      if (focused) decline.focus({ preventScroll: true });
    }
  }
  return { box, edges, read, update, rejection, validate: existing.validate };
}

function ticketLink(board, id, text = id) {
  const link = element("a", text);
  link.href = "/r/" + board + "/tickets/" + id;
  return link;
}

function resume(area, turn, post, source) {
  area.append(element("p", "Creation interrupted. Resume the saved review to unlock all tickets."));
  for (const item of turn.pending) {
    area.append(element("span", item.number + ". " + item.title + " · Depends on "
      + (item.dependsOn.concat(item.dependsOnTicketIds || []).join(", ") || "none")));
  }
  if (source) {
    const submit = button("Resume Create tickets", async () => {
      disableFor(submit, "Registering the pending tickets…");
      if (!await post("promote", { turn: turn.id, selected: turn.pending })) disableFor(submit);
    });
    area.append(submit);
  }
}

export function review(turn, files, board, post, source) {
  const area = element("section", "", "ticket-proposals");
  area.append(element("strong", "Ticket suggestions"));
  if (turn.pending?.length) {
    resume(area, turn, post, source);
    return { area, update() {} };
  }
  const list = element("ul", "", "ticket-list");
  area.append(list);
  const template = document.getElementById("ticket-proposal");
  const titles = turn.proposals.map((draft, index) => (index + 1) + ". " + draft.title);
  const pending = new Map();
  let rows = new Map();
  let revision = source?.revision;
  function options() {
    const choices = new Map();
    for (const [number, row] of rows) {
      const { ready, skipDesign, aiTests, dependsOn, dependsOnTicketIds } = row.read();
      choices.set(number, { number, ready, skipDesign, aiTests, dependsOn, dependsOnTicketIds });
    }
    return choices;
  }
  async function register(roots, report) {
    const included = proposalOrder(roots, options()).map(n => rows.get(n));
    if (!included.every(row => row.validate())) return;
    const selected = included.map(row => row.read());
    area.inert = true;
    if (!await post("promote", { turn: turn.id, selected }, report)) area.inert = false;
  }
  async function reject(number, report, opener) {
    const reviewed = revision;
    const linked = [...rows.values()].some(row =>
      row.edges.some(edge => edge.target === number && edge.input.checked));
    const effect = linked ? " This will remove it as a prerequisite from other suggestions." : "";
    if (!await confirmRemoval({
      title: "Reject “" + titles[number - 1] + "”?",
      message: "This suggestion will be excluded from registration." + effect
        + " You can undo the rejection.",
      keep: "Keep suggestion", action: "Reject suggestion", opener
    })) return;
    if (!rows.has(number) || !area.isConnected) return;
    if (revision !== reviewed) {
      report("Suggestions changed. Review the current prerequisites before rejecting.");
      return;
    }
    area.inert = true;
    if (!await post("reject-suggestion", { turn: turn.id, number }, report)) area.inert = false;
  }
  async function undo(number) {
    area.inert = true;
    if (!await post("undo-rejection", { turn: turn.id, number })) area.inert = false;
  }
  turn.proposals.forEach((draft, index) => {
    const number = index + 1;
    const card = document.importNode(template.content.firstElementChild, true);
    if (turn.order) {
      for (const field of ["ready", "skipDesign", "aiTests"]) {
        card.querySelector("[name=" + field + "]").checked = turn.order[field];
      }
    }
    const type = draft.work?.type || "IMPLEMENTATION";
    const summary = card.querySelector(".proposal-summary");
    const label = type === "SEQUENTIAL" ? "Sequential subtasks"
      : type === "TEST_FEATURE" ? "Test feature"
      : type === "YOLO" ? "YOLO" : type === "MAINTENANCE" ? "Maintenance" : "Implementation";
    const info = [label, draft.work?.scope, draft.work?.resource, turn.preset?.branchSuffix,
      turn.preset?.color].filter(Boolean);
    if (type === "YOLO") {
      info.push("Unrestricted server access can permanently delete data or restart the server."
        + " Registration leaves this ticket unready. Authorize execution separately.");
    }
    summary.append(element("p", info.join(" · "), type === "YOLO" ? "yolo-warning" : "chat-info"));
    if (turn.preset?.priority) {
      const priority = summary.querySelector(".ticket-priority-static");
      priority.replaceWith(element("span", turn.preset.priority));
    }
    if (type !== "IMPLEMENTATION" && type !== "SEQUENTIAL") {
      for (const key of type === "YOLO" ? ["ready", "skipDesign", "aiTests"] : ["skipDesign", "aiTests"]) {
        if (type === "TEST_FEATURE" && key === "skipDesign") continue;
        const field = card.querySelector("[name=" + key + "]");
        field.checked = false;
        field.disabled = field.parentElement.hidden = true;
      }
    }
    list.append(card);
    const url = source ? new URL("/r/" + board + "/tickets/new", location.origin) : null;
    if (!source) card.querySelector("h3 button").id = "proposal-" + turn.id + "-" + number;
    if (url) url.search = new URLSearchParams({ ...source, proposal: number });
    pending.set(number, suggestion(card, draft, files, url, register, reject, number, titles, board));
  });
  const selected = () => [...rows.keys()].filter(n => rows.get(n).box.checked);
  const submit = button("Create selected in To do", () => register(selected()));
  const createAll = button("Create all", () => register([...rows.keys()]));
  const preview = element("p", "", "settings-note");
  preview.setAttribute("role", "status");
  const actions = element("div", "", "chat-actions");
  if (source && titles.length > 1) {
    createAll.className = "secondary-action";
    submit.className = "primary-action";
    actions.append(createAll, submit);
    area.append(preview, actions);
  }
  function validate() {
    if (!source) return;
    const choices = options();
    for (const row of rows.values()) row.update(choices, revision);
    const roots = selected();
    const extra = proposalOrder(roots, choices).filter(n => !rows.get(n).box.checked);
    preview.hidden = !extra.length;
    preview.textContent = "Also required · " + extra.map(n => titles[n - 1]).join(", ")
      + ". Clear the corresponding links to leave these tickets out.";
    disableFor(submit, !roots.length && "Select at least one suggestion to register.");
    createAll.hidden = rows.size < 2;
    actions.hidden = rows.size === 0;
  }
  function resolve(number, ticketId) {
    if (!pending.delete(number)) return;
    const card = list.children[number - 1];
    const focused = card.contains(document.activeElement);
    card.querySelector("dialog")?.close();
    const title = titles[number - 1] + " · " + (ticketId || "Rejected");
    const result = ticketId ? ticketLink(board, ticketId, title) : element("span", title, "chat-info");
    if (!ticketId) result.tabIndex = -1;
    card.replaceChildren(result);
    card.removeAttribute("data-tone");
    if (focused) result.focus({ preventScroll: true });
    if (!source) return;
    for (const other of pending.values()) {
      const edge = other.edges.find(edge => edge.target === number);
      if (edge) edge.row.append(ticketLink(board, ticketId));
    }
  }
  function update(promotions, current = revision, rejected = []) {
    revision = current;
    if (!source) {
      for (const number of rejected) resolve(number);
    }
    for (const { number, ticketId } of promotions) resolve(number, ticketId);
    area.inert = false;
    if (!source) return;
    const excluded = new Set(rejected);
    const active = new Map();
    for (const [number, row] of pending) {
      const declined = excluded.has(number);
      row.rejection(declined, () => undo(number));
      if (!declined) active.set(number, row);
      for (const edge of row.edges) edge.row.hidden = excluded.has(edge.target);
    }
    rows = active;
    validate();
  }
  area.addEventListener("input", validate);
  update(turn.promotions, revision, turn.rejected);
  return { area, update };
}

let bundle;
let diagramId = 0;

function mermaid() {
  if (!bundle) bundle = new Promise((resolve, reject) => {
    const script = document.createElement("script");
    script.src = "/webjars/mermaid/12.3.0/dist/mermaid.min.js";
    script.onerror = reject;
    script.onload = () => {
      window.mermaid.initialize({ startOnLoad: false, securityLevel: "strict", htmlLabels: false });
      resolve(window.mermaid);
    };
    document.head.append(script);
  });
  return bundle;
}

export async function diagrams(history) {
  for (const code of history.querySelectorAll("pre > code.language-mermaid")) {
    try {
      const api = await mermaid();
      if (!code.isConnected) return;
      const { svg } = await api.render("diagram-" + (++diagramId), code.textContent);
      const image = new Image();
      image.alt = code.textContent;
      image.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg);
      code.parentElement.replaceWith(image);
    } catch {
      // Keep the code block when a diagram is incomplete or invalid.
    }
  }
}
