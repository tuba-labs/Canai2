import { watchView } from "./live-view.js";
import { displayRead } from "./board-updates.js";

const currentSubtask = document.getElementById("current-subtask");
if (currentSubtask && !location.hash) {
  const list = currentSubtask.parentElement;
  list.scrollTop = currentSubtask.getBoundingClientRect().top - list.getBoundingClientRect().top;
}

const labels = {
  REPAIR: "Repairing",
  DESIGN: "Designing",
  TEST_FEATURE: "Testing feature",
  IMPLEMENTATION: "Implementing",
  IMPLEMENTATION_RESUME: "Implementing",
  MERGE: "Merging",
  MERGE_RESUME: "Merging",
  REVERT: "Reverting",
  REVERT_RESUME: "Reverting"
};

const subtasks = document.getElementById("subtask-progress");

// Keep open history rows intact when a new attempt advances beyond this page's snapshot.
function updateSummary(summary) {
  const label = document.querySelector("[data-subtask-summary]");
  if (label.textContent === summary.label) return;
  label.textContent = summary.label;
  subtasks.querySelector("[data-refresh-subtasks]").hidden = false;
  const link = document.querySelector('#subtasks-report a[href$="#current-subtask"]');
  if (link) link.hidden = true;
  const previous = currentSubtask?.querySelector("summary[aria-current]");
  if (previous) {
    previous.removeAttribute("aria-current");
    previous.removeAttribute("data-status");
    previous.querySelector(".subtask-state").textContent = "Refresh for status";
  }
}

function displaySubtasks(estimate, visible, waiting) {
  const summary = estimate?.subtasks;
  const current = subtasks.querySelector("[data-current-progress]");
  current.hidden = waiting || !(visible || summary);
  if (!current.hidden) {
    const scope = summary && !summary.finished ? "Current subtask" : "Current step";
    const bar = current.querySelector("progress");
    current.querySelector("[data-scope]").textContent = scope;
    current.querySelector("[data-estimate]").textContent =
        visible ? "~" + estimate.percent + "%" : "";
    bar.setAttribute("aria-label", scope + " progress");
    if (visible) bar.value = estimate.percent;
    else bar.removeAttribute("value");
  }
  if (!summary) return;
  updateSummary(summary);
  const total = subtasks.querySelector(".subtask-total progress");
  total.max = summary.total;
  total.value = summary.processed;
  subtasks.querySelector("[data-processed]").textContent =
      summary.processed + " of " + summary.total + " processed";
}

const tickets = Array.from(document.querySelectorAll("[data-progress-ticket]"), element => ({
  element,
  status: element.closest(".ticket-editor-id")?.querySelector(".ticket-work-status"),
  id: element.dataset.progressTicket,
  prefix: element.closest(".ticket-editor-id") ? "Running · " : "",
  stage: element.textContent.trim()
}));

function display(estimates) {
  for (const ticket of tickets) {
    const estimate = estimates[ticket.id];
    const label = estimate?.mergeRetry || labels[estimate?.step];
    const value = estimate?.percent;
    const position = estimate?.queuePosition;
    const waiting = label && Number.isInteger(position) && position > 0;
    const visible = !waiting && label && Number.isInteger(value) && value >= 0 && value < 100;
    if (subtasks) displaySubtasks(estimate, visible, waiting);
    if (visible || waiting || estimate?.mergeRetry || estimate?.subtasks) {
      ticket.stage = ticket.prefix + label;
    }
    const text = waiting ? ticket.stage + " · Waiting for resources · Position " + position
        : ticket.stage + (visible && !subtasks ? " · ~" + value + "%" : "");
    if (ticket.element.textContent !== text) ticket.element.textContent = text;
    if (ticket.status) {
      const work = estimate?.activity?.status || "";
      if (ticket.status.textContent !== work) ticket.status.textContent = work;
      ticket.status.hidden = !work;
    }
    if (visible && !subtasks) ticket.element.title = "Agent estimate for this step";
    else ticket.element.removeAttribute("title");
  }
}

let live;
let pending = false;
async function refresh() {
  if (!live.polling() || document.hidden || pending) return;
  const current = live.fallback();
  pending = true;
  try {
    const response = await displayRead(tickets[0].element.dataset.progressUrl, 8000);
    if (response) {
      const estimates = await response.json();
      if (current()) display(estimates);
    }
  } catch {
    // Keep the last confirmed progress until the next successful poll.
  } finally {
    pending = false;
  }
}

if (tickets.length) {
  const board = tickets[0].element.dataset.progressUrl.split("/").at(-2);
  let estimates;
  live = watchView("progress:" + board, (delta, init) => {
    if (init) estimates = {};
    display(Object.assign(estimates, delta));
  });
  if (typeof SharedWorker !== "function") refresh();
  document.addEventListener("visibilitychange", refresh);
  window.addEventListener("canai-board-resumed", refresh);
  setInterval(refresh, 15000);
}

// Pending repairs have read-only details. Never replay the POST or replace an open history tab.
const repair = document.querySelector("[data-repair-pending]");
if (repair) {
  const [board, , ticket] = location.pathname.split("/r/").pop().split("/");
  function showRepair(html) {
    const page = new DOMParser().parseFromString(html, "text/html");
    const next = page.getElementById("ticket-repair");
    if (!next) return;
    const details = repair.querySelector("details");
    const focused = details?.contains(document.activeElement);
    if (details?.open && next.querySelector("details")) next.querySelector("details").open = true;
    repair.replaceChildren(...next.childNodes);
    if (focused) repair.querySelector("summary")?.focus({ preventScroll: true });
    if (next.dataset.repairPending) repair.dataset.repairPending = next.dataset.repairPending;
    else delete repair.dataset.repairPending;
  }

  const repairs = watchView("repair:" + board + ":" + ticket, showRepair);
  async function refreshRepair() {
    if (repairs.polling() && !document.hidden && !repair.closest("[hidden]")) {
      const current = repairs.fallback();
      try {
        const result = await displayRead(location.pathname, 8000);
        if (result) {
          const html = await result.text();
          if (current()) showRepair(html);
        }
      } catch {
        // Keep the last confirmed state while reconnecting.
      }
    }
    if (repair.dataset.repairPending) setTimeout(refreshRepair, 5000);
  }
  setTimeout(refreshRepair, 5000);
}
