const labels = {
  DESIGN: "Designing",
  IMPLEMENTATION: "Implementing",
  IMPLEMENTATION_RESUME: "Implementing",
  MERGE: "Merging",
  MERGE_RESUME: "Merging",
  REVERT: "Reverting",
  REVERT_RESUME: "Reverting"
};

const tickets = Array.from(document.querySelectorAll("[data-progress-ticket]"), element => ({
  element,
  id: element.dataset.progressTicket,
  prefix: element.closest(".ticket-editor-id") ? "Running · " : "",
  stage: element.textContent.trim()
}));

function display(estimates) {
  for (const ticket of tickets) {
    const estimate = estimates[ticket.id];
    const label = labels[estimate?.step];
    const value = estimate?.percent;
    const position = estimate?.queuePosition;
    const waiting = label && Number.isInteger(position) && position > 0;
    const visible = !waiting && label && Number.isInteger(value) && value >= 0 && value < 100;
    if (visible || waiting) ticket.stage = ticket.prefix + label;
    const text = waiting ? ticket.stage + " · Waiting for resources · Position " + position
        : ticket.stage + (visible ? " · ~" + value + "%" : "");
    if (ticket.element.textContent !== text) ticket.element.textContent = text;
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
    display(response.ok ? await response.json() : {});
  } catch {
    display({});
  } finally {
    pending = false;
  }
}

if (tickets.length) {
  refresh();
  document.addEventListener("visibilitychange", refresh);
  setInterval(refresh, 15000);
}
