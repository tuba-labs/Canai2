export function element(tag, text = "", style = "") {
  const node = document.createElement(tag);
  node.textContent = text;
  node.className = style;
  return node;
}

export function button(label, action) {
  const control = element("button", label, "chat-text-button");
  control.type = "button";
  control.onclick = action;
  return control;
}

function listField(field, items, separator, editable) {
  field.readOnly = !editable;
  field.value = items.join(separator === "," ? ", " : separator);
  const original = field.value;
  return () => field.value === original ? items
    : field.value.split(separator).map(value => value.trim()).filter(Boolean);
}

function details(dialog, draft, files, editable) {
  const title = dialog.querySelector("[name=title]");
  const text = dialog.querySelector("[name=text]");
  title.value = draft.title;
  text.value = draft.text;
  title.readOnly = text.readOnly = !editable;
  const goals = listField(dialog.querySelector("[name=goals]"),
    draft.proposedTestableGoals, "\n", editable);
  const categories = listField(dialog.querySelector("[name=categories]"),
    draft.categories, ",", editable);
  const attachments = dialog.querySelector("fieldset");
  attachments.disabled = !editable;
  for (const file of files) {
    const box = element("input");
    box.type = "checkbox";
    box.value = file.id;
    box.checked = draft.attachmentIds.includes(file.id);
    if (!editable && !box.checked) continue;
    const label = element("label");
    label.append(box, " " + file.name);
    attachments.append(label);
    attachments.hidden = false;
  }
  const model = engine => engine.model || engine.harness;
  dialog.querySelector(".chat-info").textContent = "Design · " + model(draft.designEngine)
    + " / Implementation · " + model(draft.implementationEngine);
  return () => ({
    title: title.value.trim(), text: text.value, goals: goals(), categories: categories(),
    attachmentIds: Array.from(attachments.querySelectorAll(":checked"), box => box.value)
  });
}

function suggestion(card, draft, files, editable, register, onEdit) {
  const open = card.querySelector("h3 button");
  const labels = card.querySelector(".ticket-category-labels");
  const dialog = card.querySelector("dialog");
  const actions = card.querySelector("footer");
  const ready = actions.querySelector("[name=ready]");
  const skipDesign = actions.querySelector("[name=skipDesign]");
  const submit = actions.querySelector("[data-register]");
  const hint = actions.querySelector(".chat-info");
  const error = actions.querySelector("[role=alert]");
  let readDetails;
  const read = () => readDetails?.() ?? {
    title: draft.title, text: draft.text, goals: draft.proposedTestableGoals,
    categories: draft.categories, attachmentIds: draft.attachmentIds
  };
  function summary() {
    const edit = read();
    open.textContent = edit.title || draft.title;
    labels.replaceChildren(...edit.categories.map(name => element("li", name)));
    labels.hidden = !edit.categories.length;
    card.dataset.tone = editable && ready.checked ? "ready" : "";
  }
  summary();
  ready.onchange = summary;
  if (!editable) actions.remove();
  open.onclick = () => {
    readDetails ??= details(dialog, draft, files, editable);
    if (editable) dialog.append(actions);
    dialog.showModal();
  };
  dialog.querySelector("button").onclick = () => dialog.close();
  dialog.onclose = () => {
    if (!dialog.isConnected || dialog.open) return;
    if (editable) dialog.before(actions);
    summary();
    onEdit();
  };
  function saving(pending) {
    for (const control of card.querySelectorAll("input, textarea, [data-register], h3 button")) {
      control.disabled = pending;
    }
  }
  submit.onclick = async () => {
    const edit = { ...read(), ready: ready.checked, skipDesign: skipDesign.checked };
    saving(true);
    const success = await register(edit, message => {
      error.textContent = message;
      error.hidden = !message;
    });
    if (!success) saving(false);
  };
  return missing => {
    hint.hidden = !missing.length;
    hint.textContent = "Register first · " + missing.join(", ");
    submit.disabled = open.disabled || missing.length > 0;
  };
}

function registered(card, board, id) {
  const link = element("a", id + " · Open ticket");
  link.href = "/r/" + board + "/tickets/" + id;
  const focused = card.contains(document.activeElement);
  card.querySelector("dialog")?.close();
  card.replaceChildren(link);
  card.removeAttribute("data-tone");
  if (focused) link.focus({ preventScroll: true });
}

export function review(turn, files, board, post, editable) {
  const area = element("section", "", "ticket-proposals");
  const list = element("ul", "", "ticket-list");
  area.append(element("strong", "Ticket suggestions"), list);
  const template = document.getElementById("ticket-proposal");
  const remaining = new Map();
  function dependencies() {
    for (const [number, show] of remaining) {
      const missing = turn.proposals[number - 1].dependsOn.filter(n => remaining.has(n));
      show(missing.map(n => list.children[n - 1].querySelector("h3").textContent));
    }
  }
  turn.proposals.forEach((draft, index) => {
    const number = index + 1;
    const card = document.importNode(template.content.firstElementChild, true);
    list.append(card);
    const register = (edit, report) => post("promote", {
      turn: turn.id, selected: [{ number, ...edit }]
    }, report);
    remaining.set(number, suggestion(card, draft, files, editable, register, dependencies));
  });
  // Promotion receipts change independently of the conversation revision.
  function update(promotions) {
    for (const { number, ticketId } of promotions) {
      if (remaining.delete(number)) registered(list.children[number - 1], board, ticketId);
    }
    dependencies();
  }
  update(turn.promotions);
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
