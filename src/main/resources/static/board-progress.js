const time = new Intl.DateTimeFormat("en-GB", { timeStyle: "short" });
const dateTime = new Intl.DateTimeFormat("en-GB", { dateStyle: "medium", timeStyle: "short" });

function localTime(timestamp, now) {
  const date = new Date(timestamp);
  const format = date.toDateString() === new Date(now).toDateString() ? time : dateTime;
  return format.format(date);
}

function duration(milliseconds) {
  const seconds = Math.floor(milliseconds / 1000);
  const minutes = Math.floor(seconds / 60);
  const parts = [];
  if (minutes >= 60) parts.push(`${Math.floor(minutes / 60)}h`);
  if (minutes >= 1) parts.push(`${minutes % 60}m`);
  parts.push(`${seconds % 60}s`);
  return parts.join(" ");
}

function elapsedSince(timestamp, now) {
  const start = Number(timestamp);
  return start > 0 && start <= now ? duration(now - start) : "";
}

// The poll replaces entire lanes. Announce only meaningful changes in a stable
// live region outside those lanes, excluding timers, tooltips and percentages.
function activities(root) {
  const messages = new Map();
  for (const panel of root.querySelectorAll(".ticket-card-progress")) {
    const ticket = panel.closest("[data-board-card]");
    const chat = panel.closest(".investigation-card");
    const key = ticket?.dataset.boardCard ?? chat.querySelector("[data-chat]").dataset.chat;
    const label = ticket ? key : chat.querySelector("strong").textContent;
    const stage = ticket?.querySelector(".ticket-card-meta code + span")?.textContent;
    const work = [...panel.querySelectorAll(".resource-wait, .live-activity strong, .activity-status")]
      .map(item => item.textContent);
    messages.set(key, [label, stage || "Working", ...work].join(" · "));
  }
  const phase = root.querySelector("#release-phase");
  if (phase) messages.set("release", "Release · " + phase.textContent.trim());
  return messages;
}

export function announceActivity(board, next) {
  const previous = activities(board);
  const changes = [];
  for (const [key, message] of activities(next)) {
    if (message !== previous.get(key)) changes.push(message);
  }
  if (changes.length) board.querySelector("#board-activity").textContent = changes.join(". ");
}

function forecast(elapsed, value, max, now) {
  const total = elapsed * max / value;
  return {
    running: `Estimated total running time ${duration(total)}`,
    completion: `Expected completion ${localTime(now + (total - elapsed), now)}`
  };
}

function updateImplementation(bar, now) {
  const since = Number(bar.dataset.implementationSinceMs);
  const previous = Number(bar.dataset.previousMs);
  const elapsed = previous + (now - since);
  const total = bar.parentElement.querySelector("[data-implementation-elapsed]");
  const completion = bar.parentElement.querySelector("[data-completion]");
  const valid = since > 0 && since <= now && Number.isFinite(previous) && previous >= 0;
  const label = valid ? `Total ${duration(elapsed)}` : "";
  const estimate = valid && completion && elapsed > 0 && bar.value > 0 && bar.value < bar.max
    ? forecast(elapsed, bar.value, bar.max, now) : null;
  const finish = estimate?.completion || "";
  const title = estimate ? [label, estimate.running, finish].join("\n") : label;
  if (total.textContent !== label) total.textContent = label;
  if (completion && completion.textContent !== finish) completion.textContent = finish;
  if (bar.title !== title) bar.title = title;
}

function progressTitle(bar, now, totalTime, activityTime) {
  const percent = bar.hasAttribute("value") ? bar.value : null;
  const lines = percent === null ? [] : [`Estimated ${percent}%`];
  if (bar.dataset.status) lines.push(bar.dataset.status);
  const start = Number(bar.dataset.stepStartMs);
  if (totalTime) lines.push(`Started ${localTime(start, now)}`, `Running for ${totalTime}`);
  if (activityTime) lines.push(`Current activity ${activityTime}`);
  const elapsed = now - start;
  if (totalTime && elapsed > 0 && percent > 1 && percent < 100) {
    const estimate = forecast(elapsed, percent, 100, now);
    lines.push(estimate.running, estimate.completion);
  }
  return lines.join("\n");
}

export function updateProgressTitles(board, now = Date.now()) {
  const selector = "progress[data-step-start-ms], progress[data-implementation-since-ms]";
  for (const bar of board.querySelectorAll(selector)) {
    if (bar.dataset.implementationSinceMs !== undefined) {
      updateImplementation(bar, now);
      continue;
    }
    const total = bar.parentElement.querySelector("[data-step-elapsed]");
    const activity = bar.parentElement.querySelector("[data-activity-start-ms]");
    const totalTime = elapsedSince(bar.dataset.stepStartMs, now);
    const activityTime = elapsedSince(activity?.dataset.activityStartMs, now);
    const label = totalTime ? `Total ${totalTime}` : "";
    if (total && total.textContent !== label) total.textContent = label;
    if (activity && activity.textContent !== activityTime) activity.textContent = activityTime;
    const title = progressTitle(bar, now, totalTime, activityTime);
    if (bar.title !== title) bar.title = title;
  }
}
