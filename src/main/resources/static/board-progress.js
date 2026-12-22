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

function progressTitle(bar, now, totalTime, activityTime) {
  const percent = bar.hasAttribute("value") ? bar.value : null;
  const lines = percent === null ? [] : [`Estimated ${percent}%`];
  if (bar.dataset.status) lines.push(bar.dataset.status);
  const start = Number(bar.dataset.stepStartMs);
  if (totalTime) lines.push(`Started ${localTime(start, now)}`, `Running for ${totalTime}`);
  if (activityTime) lines.push(`Current activity ${activityTime}`);
  const elapsed = now - start;
  if (totalTime && elapsed > 0 && percent > 1 && percent < 100) {
    const total = elapsed * 100 / percent;
    lines.push(`Estimated total running time ${duration(total)}`,
      `Expected completion ${localTime(start + total, now)}`);
  }
  return lines.join("\n");
}

export function updateProgressTitles(board, now = Date.now()) {
  for (const bar of board.querySelectorAll("progress[data-step-start-ms]")) {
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
