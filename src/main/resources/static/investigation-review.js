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

function suggestion(card, draft, files, url, register) {
  const open = card.querySelector("h3 button");
  const labels = card.querySelector(".ticket-category-labels");
  const actions = card.querySelector("footer");
  open.textContent = draft.title;
  labels.replaceChildren(...draft.categories.map(name => element("li", name)));
  labels.hidden = !draft.categories.length;
  if (!url) {
    actions.remove();
    let dialog;
    open.onclick = () => {
      dialog ??= historyDetails(card, draft, files);
      dialog.showModal();
    };
    return () => {};
  }

  card.querySelector("dialog").remove();
  const ready = actions.querySelector("[name=ready]");
  const skipDesign = actions.querySelector("[name=skipDesign]");
  const edit = actions.querySelector("[data-review]");
  const title = element("a", draft.title);
  title.target = edit.target;
  title.rel = edit.rel;
  open.replaceWith(title);
  function options() {
    card.dataset.tone = ready.checked ? "ready" : "";
    url.searchParams.set("ready", ready.checked);
    url.searchParams.set("skipDesign", skipDesign.checked);
    title.href = edit.href = url.href;
  }
  ready.onchange = skipDesign.onchange = options;
  options();

  const submit = actions.querySelector("[data-register]");
  const hint = actions.querySelector(".chat-info");
  const error = actions.querySelector("[role=alert]");
  submit.onclick = async () => {
    actions.inert = true;
    const success = await register({
      title: draft.title, text: draft.text, goals: draft.proposedTestableGoals,
      categories: draft.categories, attachmentIds: draft.attachmentIds,
      ready: ready.checked, skipDesign: skipDesign.checked
    }, message => {
      error.textContent = message;
      error.hidden = !message;
    });
    if (!success) actions.inert = false;
  };
  return missing => {
    hint.hidden = !missing.length;
    hint.textContent = "Register first · " + missing.join(", ");
    submit.disabled = missing.length > 0;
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

export function review(turn, files, board, post, source) {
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
    const url = source ? new URL("/r/" + board + "/tickets/new", location.origin) : null;
    if (url) url.search = new URLSearchParams({ ...source, proposal: number });
    remaining.set(number, suggestion(card, draft, files, url, register));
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
