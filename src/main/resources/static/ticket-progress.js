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

let pending = false;
async function refresh() {
  if (document.hidden || pending) return;
  pending = true;
  try {
    const response = await fetch(tickets[0].element.dataset.progressUrl, {
      cache: "no-store",
      signal: AbortSignal.timeout(8000)
    });
    if (response.ok) display(await response.json());
  } catch {
    // Keep the last confirmed progress until the next successful poll.
  } finally {
    pending = false;
  }
}

if (tickets.length) {
  refresh();
  document.addEventListener("visibilitychange", refresh);
  setInterval(refresh, 15000);
}

// Pending repairs have read-only details. Never replay the POST or replace an open history tab.
const repair = document.querySelector("[data-repair-pending]");
async function refreshRepair() {
  if (!document.hidden && !repair.closest("[hidden]")) {
    try {
      const result = await fetch(location.pathname, {
        cache: "no-store", signal: AbortSignal.timeout(8000)
      });
      if (result.ok && !result.redirected) {
        const page = new DOMParser().parseFromString(await result.text(), "text/html");
        const current = page.getElementById("ticket-repair");
        if (current && current.dataset.repairPending !== repair.dataset.repairPending
            && !document.querySelector("dialog:modal")) {
          location.reload();
          return;
        }
        if (current) {
          repair.querySelector("[role=status]").textContent =
              current.querySelector("[role=status]").textContent;
        }
      }
    } catch {
      // Keep the last confirmed state while reconnecting.
    }
  }
  setTimeout(refreshRepair, 5000);
}

if (repair) setTimeout(refreshRepair, 5000);
