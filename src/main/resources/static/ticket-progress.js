import { watchView } from "./live-view.js";

const currentSubtask = document.getElementById("current-subtask");
if (currentSubtask && !location.hash) {
  const list = currentSubtask.parentElement;
  list.scrollTop = currentSubtask.getBoundingClientRect().top - list.getBoundingClientRect().top;
}

const labels = {
  REPAIR: "Repairing",
  DESIGN: "Designing",
  TEST_FEATURE: "Testing feature",
  MICRO_IMPLEMENTATION: "Micro implementation",
  IMPLEMENTATION: "Implementing",
  IMPLEMENTATION_RESUME: "Implementing",
  MERGE: "Merging",
  MERGE_RESUME: "Merging",
  REVERT: "Reverting",
  REVERT_RESUME: "Reverting"
};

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
    if (visible || waiting || estimate?.mergeRetry) ticket.stage = ticket.prefix + label;
    const text = waiting ? ticket.stage + " · Waiting for resources · Position " + position
        : ticket.stage + (visible ? " · ~" + value + "%" : "");
    if (ticket.element.textContent !== text) ticket.element.textContent = text;
    if (ticket.status) {
      const work = estimate?.activity?.status || "";
      if (ticket.status.textContent !== work) ticket.status.textContent = work;
      ticket.status.hidden = !work;
    }
    if (visible) ticket.element.title = "Agent estimate for this step";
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
    const response = await fetch(tickets[0].element.dataset.progressUrl, {
      cache: "no-store",
      signal: AbortSignal.timeout(8000)
    });
    if (response.ok) {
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
        const result = await fetch(location.pathname, {
          cache: "no-store", signal: AbortSignal.timeout(8000)
        });
        if (result.ok && !result.redirected) {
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
