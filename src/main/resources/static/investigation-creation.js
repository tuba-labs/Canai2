import { engineChoices } from "./engine-choices.js";
import { openDialog } from "./dialogs.js";
import { choiceInput, choiceValue, renderAdaptiveChoice } from "./single-choice.js";
import { clearFieldError, showFieldError } from "./field-errors.js";
import { element, button } from "./investigation-review.js";

export function setupOrder(dialog, suggest, submit) {
  const form = dialog.querySelector("form");
  const { automatic, maximum, ready, interview } = form.elements;
  const engines = dialog.querySelector("details");
  const skip = dialog.querySelector("#skip-interview");
  skip.onchange = update;
  if (engines.querySelector("select:invalid, input:invalid")) engines.open = true;
  engines.addEventListener("invalid", () => { engines.open = true; }, true);
  function update() {
    const auto = automatic.checked;
    const single = interview.value !== "BREAKDOWN";
    dialog.querySelector("#sequential-help").hidden = interview.value !== "SEQUENTIAL";
    maximum.disabled = !auto || single;
    if (maximum.disabled) clearFieldError(maximum);
    document.getElementById("ticket-maximum").hidden = maximum.disabled;
    document.getElementById("registration-hint").textContent = auto
      ? "Approve one plan, then create tickets in the background. You can pause or stop between batches."
      : "Review and edit suggestions before registration.";
    dialog.querySelector("[value=suggest]").textContent =
      skip.checked ? (auto ? "Plan now" : "Draft now")
        : auto ? "Prepare plan" : single ? "Prepare draft" : "Prepare drafts";
  }
  const selector = form.elements.template && renderAdaptiveChoice(form.elements.template);
  const selectedTemplate = () => selector?.selectedOptions?.[0]?.dataset
    ?? selector?.querySelector("input:checked")?.dataset ?? {};
  const warning = dialog.querySelector("#order-yolo-warning");
  function updateWarning() {
    if (!warning || !selector) return;
    warning.hidden = selectedTemplate().type !== "YOLO";
    if (warning.hidden) selector.removeAttribute("aria-describedby");
    else selector.setAttribute("aria-describedby", warning.id);
  }
  suggest.onclick = () => {
    updateWarning();
    openDialog(dialog, { opener: suggest, focus: selector ? choiceInput(selector) : skip,
      fallback: () => document.getElementById("transcript") });
  };
  const previous = new Map();
  function applyTemplate() {
    updateWarning();
    const preset = selectedTemplate();
    const note = document.getElementById("order-template-note");
    note.hidden = !choiceValue(selector);
    note.textContent = (preset.type?.replaceAll("_", " ") || "Type suggested per ticket")
      + " · Template fields apply to every draft. Expertise stays unchanged.";
    function setFlag(input, value) {
      if (value != null) {
        if (!previous.has(input)) previous.set(input, input.checked);
      } else {
        if (!previous.has(input)) return;
        value = previous.get(input);
        previous.delete(input);
      }
      input.checked = String(value) === "true";
      input.disabled = previous.has(input);
    }
    for (const key of ["ready", "skipDesign", "aiTests"]) {
      setFlag(form.elements[key], key === "ready" && preset.type === "YOLO" ? "false" : preset[key]);
    }
    for (const key of ["design", "implementation"]) {
      const engine = engineChoices(form, key + "Engine");
      if (preset[key]) {
        if (!previous.has(engine)) previous.set(engine, engine.read());
        engine.apply({ harness: preset[key], model: preset[key + "Model"],
          effort: preset[key + "Effort"] });
        engine.disabled = true;
      } else if (previous.has(engine)) {
        engine.apply(previous.get(engine));
        engine.disabled = false;
        previous.delete(engine);
      }
    }
  }
  if (selector) {
    selector.onchange = applyTemplate;
    if (choiceValue(selector)) applyTemplate();
  }
  form.addEventListener("reset", event => queueMicrotask(() => {
    if (event.defaultPrevented) return;
    report("");
    for (const field of previous.keys()) field.disabled = false;
    previous.clear();
    if (selector) applyTemplate();
    update();
  }));
  automatic.onchange = () => {
    if (previous.has(ready)) previous.set(ready, !automatic.checked && ready.defaultChecked);
    else ready.checked = !automatic.checked && ready.defaultChecked;
    update();
  };
  for (const radio of interview) radio.onchange = () => {
    if (selector) clearFieldError(choiceInput(selector));
    update();
  };
  const error = dialog.querySelector("#order-error");
  function report(message) {
    error.hidden = !message;
    error.textContent = message;
  }
  form.addEventListener("input", () => {
    if (!error.hidden) report("");
  });
  form.onsubmit = async event => {
    if (event.submitter?.value === "cancel") return;
    event.preventDefault();
    if (form.inert || suggest.disabled) return;
    const data = new FormData(form);
    const type = selectedTemplate().type;
    if (interview.value === "SEQUENTIAL" && type && type !== "SEQUENTIAL") {
      const field = choiceInput(selector);
      showFieldError(field, "Choose a template that allows sequential tickets or select No template.");
      field.focus();
      return;
    }
    if (skip.checked) {
      data.set("kind", data.get("interview"));
      data.delete("interview");
    }
    report("");
    form.inert = true;
    try {
      if (await submit(data, report)) {
        dialog.close();
        if (automatic.checked) automatic.click();
      } else if (!error.textContent) {
        // Conflicts and uncertain outcomes need the conversation's recovery controls.
        dialog.close();
      }
    } finally {
      form.inert = false;
      if (dialog.open && !error.hidden) error.focus();
    }
  };
  update();
}

function ticketLink(board, id, title = "") {
  const link = element("a", title ? id + " · " + title : id);
  link.href = "/r/" + encodeURIComponent(board) + "/tickets/" + encodeURIComponent(id);
  return link;
}

const readable = value => value[0] + value.slice(1).toLowerCase().replaceAll("_", " ");

function planDetails(board, { scope, candidates }) {
  const fields = element("dl", "", "plan-fields");
  function row(name, value) {
    if (!value) return;
    const field = element("dd");
    field.append(value);
    fields.append(element("dt", name), field);
  }
  row("Objective", scope.objective);
  row("Create", scope.create.map(readable).join(", "));
  row("Set priority", scope.priorities.map(readable).join(", "));
  row("Add or remove categories", scope.categories.join(", "));
  row("Add or remove prerequisites", scope.dependencies.join(", "));
  if (candidates.length) {
    const details = element("details");
    const list = element("ul");
    for (const item of candidates) {
      const li = element("li");
      li.append(ticketLink(board, item.id, item.title), " · " + readable(item.priority));
      list.append(li);
    }
    details.append(element("summary", candidates.length + (scope.targets.length
      ? " selected To do tickets" : " eligible To do tickets at review")), list);
    row("Choose from", details);
  }
  row("Limit", "Up to " + scope.maximum + " tickets across all calls, including prerequisites. "
    + "Each attempted edit counts once.");
  row("Consequences", scope.consequences);
  return fields;
}

function operationHistory(board, history) {
  const list = element("ul", "", "plan-results");
  for (const entry of history.decisions) {
    list.append(element("li", readable(entry.action) + " · " + entry.user
      + (entry.feedback ? " · " + entry.feedback : "")));
  }
  for (const { change, outcome, detail } of history.edits) {
    const row = element("li");
    const edits = [change.priority && readable(change.priority),
      ...change.addCategories.map(name => "+ " + name),
      ...change.removeCategories.map(name => "− " + name),
      ...change.addDependencies.map(id => "+ " + id),
      ...change.removeDependencies.map(id => "− " + id)];
    row.append(ticketLink(board, change.ticket), " · " + readable(outcome) + " · "
      + edits.filter(Boolean).join(", ") + (outcome === "COMPLETED" ? "" : " · " + detail));
    list.append(row);
  }
  for (const receipt of history.created) {
    const row = element("li");
    row.append(ticketLink(board, receipt.ticketId), " · Registered");
    list.append(row);
  }
  return list;
}

const feedbackDrafts = new Map();
const labels = {
  PLAN: "Review plan", RUNNING: "Executing plan", PAUSED: "Paused",
  REJECTED: "Rejected", CHANGES_REQUESTED: "Changes requested",
  STOPPED: "Stopped", COMPLETE: "Complete", LIMIT: "Maximum reached"
};

export function creationProgress(panel, page, turn, archived, submit, signal) {
  const path = "creation/" + turn.id;
  const order = turn.order;
  const plan = turn.backlogPlan;
  const hasEdits = Boolean(plan?.candidates.length);
  const title = element("strong", "Checking plan…");
  title.setAttribute("role", "status");
  title.tabIndex = -1;
  const bar = element("progress");
  bar.setAttribute("aria-label", hasEdits ? "Operations against approved limit" : "Tickets registered");
  bar.hidden = true;
  const settings = [
    "Maximum " + order.maximum, order.ready ? "Mark ready" : "Leave unready",
    order.skipDesign ? "Skip design" : "Design stage", order.aiTests ? "AI tests" : "No AI tests"
  ];
  if (turn.preset) settings.unshift(turn.preset.name);
  if (page.dataset.enabled === "true") settings.push("YOLO always stays unready");
  const detail = element("div", settings.join(" · "), "settings-note");
  const assignments = turn.assignments || [];
  const heading = element("div");
  heading.append(element("strong", "Existing prerequisites" + (assignments.length ? "" : " · None")));
  detail.append(heading);
  for (const assignment of assignments) {
    const row = element("div", assignment.number + ". " + assignment.title + " waits for ");
    for (const id of assignment.dependsOnTicketIds) {
      const link = element("a", id);
      link.href = "/r/" + page.dataset.board + "/tickets/" + id;
      link.target = "_blank";
      link.rel = "noopener";
      row.append(" ", link);
    }
    detail.append(row);
  }
  const engines = [order.design, order.implementation].filter(Boolean).map(engine =>
    [engine.harness, engine.mode?.modelName, engine.effort].filter(Boolean).join(" / "));
  if (engines.length) detail.append(element("div", "Design · " + engines[0]
    + "   ·   Implementation · " + engines[1]));
  const remaining = element("div");
  const problem = element("div", "", "board-form-error");
  const controls = element("div", "", "chat-actions");
  const view = element("a", "View generated tickets");
  view.href = "/r/" + page.dataset.board + "/?creation=" + turn.id;
  const error = element("div", "", "board-form-error");
  error.setAttribute("role", "alert");
  const results = element("details");
  const feedback = element("textarea");
  feedback.placeholder = "What should change in the plan?";
  feedback.setAttribute("aria-label", "Requested changes");
  feedback.maxLength = 4000;
  feedback.rows = 2;
  feedback.hidden = true;
  feedback.value = feedbackDrafts.get(turn.id) || "";
  feedback.oninput = () => feedbackDrafts.set(turn.id, feedback.value);
  panel.append(title);
  if (plan) panel.append(planDetails(page.dataset.board, plan));
  if (!plan || plan.scope.create.length) panel.append(detail);
  panel.append(bar, remaining, problem, results, feedback, controls, error);
  let timer;
  let sequence = 0;
  let version;
  let historyKey;
  let sending = false;

  function action(name, command, primary = false) {
    const control = button(name, async () => {
      if (sending) return;
      if (command === "REQUEST_CHANGES" && (feedback.hidden || !feedback.value.trim())) {
        feedback.hidden = false;
        control.textContent = "Send changes";
        feedback.focus();
        return;
      }
      sequence++;
      clearTimeout(timer);
      sending = controls.inert = true;
      try {
        const data = { command, version };
        if (command === "REQUEST_CHANGES") data.feedback = feedback.value.trim();
        const starting = command === "APPROVE" || command === "RESUME";
        const progress = hasEdits && starting ? "Starting backlog plan…" : undefined;
        const accepted = await submit(path, data, text => error.textContent = text,
          { progress, trigger: control });
        if (accepted) {
          feedbackDrafts.delete(turn.id);
          version = null;
          bar.hidden = !starting;
          title.textContent = command === "PAUSE" || command === "STOP"
            ? "Finishing the current batch…" : "Refreshing plan…";
          title.focus({ preventScroll: true });
        }
      } finally {
        sending = false;
        controls.inert = !version;
        refresh();
      }
    });
    control.className = primary ? "primary-action" : "secondary-action";
    if (command === "REJECT") control.classList.add("review-reject");
    controls.append(control);
  }

  function render(state) {
    const { decisions, edits, created } = state.history;
    const changed = version !== state.revision;
    version = state.revision;
    const count = status => edits.filter(edit => edit.outcome === status).length;
    const done = count("COMPLETED") + state.registered;
    const total = state.registered + edits.length;
    const summary = done + " completed · " + count("SKIPPED") + " skipped · " + count("FAILED") + " failed";
    const message = labels[state.status] + (state.status === "PLAN"
      ? state.estimate ? " · About " + state.estimate + " tickets" : "" : " · " + summary);
    if (title.textContent !== message) title.textContent = message;
    bar.hidden = state.status !== "RUNNING" && state.status !== "PAUSED";
    if (hasEdits || state.estimate) {
      bar.max = hasEdits ? order.maximum : Math.max(total, state.estimate);
      bar.value = total;
    } else {
      bar.removeAttribute("value");
    }
    results.hidden = !decisions.length && !edits.length && !created.length;
    const log = element("summary", "Decisions and results" + (total ? " · " + total + " of " + order.maximum : ""));
    const nextHistory = JSON.stringify(state.history);
    if (historyKey !== nextHistory) {
      historyKey = nextHistory;
      results.replaceChildren(log, operationHistory(page.dataset.board, state.history));
    }
    if (plan && state.status === "PLAN" && state.revision !== plan.revision) {
      controls.replaceChildren();
      title.textContent = "Plan changed. Reload to review it before approval.";
      return;
    }
    if (!changed) return;
    feedback.hidden = state.status !== "PLAN" || !feedback.value;
    remaining.textContent = state.remaining ? "Remaining work · " + state.remaining : "";
    remaining.hidden = !state.remaining;
    problem.textContent = state.error;
    problem.hidden = !state.error;
    controls.replaceChildren();
    if (!archived) {
      if (state.status === "PLAN") {
        action("Reject", "REJECT");
        action(feedback.hidden ? "Request changes" : "Send changes", "REQUEST_CHANGES");
        action(hasEdits ? "Approve backlog plan" : "Approve ticket creation", "APPROVE", true);
      }
      if (state.status === "RUNNING") action("Pause", "PAUSE");
      if (state.status === "PAUSED") action("Resume", "RESUME", true);
    }
    if (["RUNNING", "PAUSED"].includes(state.status)) action("Stop", "STOP");
    if (state.registered) controls.append(view);
  }

  async function refresh() {
    if (signal.aborted || sending) return;
    const current = ++sequence;
    let delay = 3000;
    try {
      const response = await fetch(location.pathname + "/" + path, {
        signal: AbortSignal.any([signal, AbortSignal.timeout(10000)]),
        cache: "no-store", redirect: "error"
      });
      if (!response.ok) throw new Error();
      const state = await response.json();
      if (signal.aborted || current !== sequence) return;
      controls.inert = false;
      render(state);
      if (["COMPLETE", "STOPPED", "LIMIT", "REJECTED", "CHANGES_REQUESTED"].includes(state.status)) return;
      if (state.status === "RUNNING") delay = 1500;
    } catch {
      if (signal.aborted || current !== sequence) return;
      controls.inert = true;
      version = null;
      title.textContent = "Could not refresh plan. Retrying…";
    }
    timer = setTimeout(refresh, delay);
  }
  signal.addEventListener("abort", () => clearTimeout(timer), { once: true });
  refresh();
}
