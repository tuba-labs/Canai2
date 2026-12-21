import { element, button } from "./investigation-review.js";

export function setupOrder(dialog) {
  const { automatic, maximum, ready, kind } = dialog.querySelector("form").elements;
  const engines = dialog.querySelector("details");
  if (engines.querySelector("select:invalid")) engines.open = true;
  engines.addEventListener("invalid", () => { engines.open = true; }, true);
  function update() {
    const auto = automatic.checked;
    maximum.disabled = !auto || kind.value === "SINGLE";
    document.getElementById("ticket-maximum").hidden = maximum.disabled;
    document.getElementById("registration-hint").textContent = auto
      ? "Approve one plan, then create tickets in the background. You can pause or stop between batches."
      : "Review and edit suggestions before registration.";
    const skip = auto ? "Plan now" : "Draft now";
    dialog.querySelector("[value=draft]").textContent = skip;
    dialog.querySelector("form > p").textContent =
      "Suggest tickets checks requirements first. Answer or skip each question to "
      + (auto ? "get a plan for approval. " : "get drafts for review. ")
      + skip + " skips the interview.";
  }
  automatic.onchange = () => {
    ready.checked = !automatic.checked && ready.defaultChecked;
    update();
  };
  for (const radio of kind) radio.onchange = update;
  update();
}

const labels = {
  PLAN: "Review plan", RUNNING: "Creating tickets", PAUSED: "Paused",
  STOPPED: "Stopped", COMPLETE: "Complete", LIMIT: "Maximum reached"
};

export function creationProgress(panel, page, turn, archived, submit, signal) {
  const path = "creation/" + turn.id;
  const order = turn.order;
  const title = element("strong", "Checking ticket creation…");
  title.setAttribute("role", "status");
  const bar = element("progress");
  bar.setAttribute("aria-label", "Tickets registered");
  const settings = [
    "Maximum " + order.maximum, order.ready ? "Mark ready" : "Leave unready",
    order.skipDesign ? "Skip design" : "Design stage", order.aiTests ? "AI tests" : "No AI tests"
  ];
  const detail = element("div", settings.join(" · "), "settings-note");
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
  panel.append(title, detail, bar, remaining, problem, controls, error);
  let timer;
  let sequence = 0;
  let version;
  let sending = false;

  function action(name, command, primary = false) {
    const control = button(name, async () => {
      if (sending) return;
      sequence++;
      clearTimeout(timer);
      sending = controls.inert = true;
      try {
        const accepted = await submit(path, { command, version }, text => error.textContent = text);
        if (accepted) {
          version = null;
          title.textContent = command === "PAUSE" || command === "STOP"
            ? "Finishing the current batch…" : "Starting ticket creation…";
        }
      } finally {
        sending = controls.inert = false;
        refresh();
      }
    });
    control.className = primary ? "primary-action" : "secondary-action";
    controls.append(control);
  }

  function render(state) {
    if (version === state.revision) return;
    version = state.revision;
    const total = state.estimate ? " of about " + state.estimate : "";
    title.textContent = labels[state.status] + " · " + state.registered + total + " registered";
    bar.hidden = state.status !== "RUNNING" && state.status !== "PAUSED";
    if (state.estimate) {
      bar.max = Math.max(state.registered, state.estimate);
      bar.value = state.registered;
    }
    remaining.textContent = state.remaining ? "Remaining work · " + state.remaining : "";
    remaining.hidden = !state.remaining;
    problem.textContent = state.error;
    problem.hidden = !state.error;
    controls.replaceChildren();
    if (!archived) {
      if (state.status === "PLAN") action("Approve plan and create", "APPROVE", true);
      if (state.status === "RUNNING") action("Pause", "PAUSE");
      if (state.status === "PAUSED") action("Resume", "RESUME", true);
      if (["PLAN", "RUNNING", "PAUSED"].includes(state.status)) action("Stop", "STOP");
    }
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
      if (["COMPLETE", "STOPPED", "LIMIT"].includes(state.status)) return;
      if (state.status === "RUNNING") delay = 1500;
    } catch {
      if (signal.aborted || current !== sequence) return;
      controls.inert = true;
      version = null;
      title.textContent = "Could not refresh ticket creation. Retrying…";
    }
    timer = setTimeout(refresh, delay);
  }
  signal.addEventListener("abort", () => clearTimeout(timer), { once: true });
  refresh();
}
