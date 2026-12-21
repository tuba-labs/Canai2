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

function progressTitle(bar, now) {
  const percent = bar.hasAttribute("value") ? bar.value : null;
  const lines = percent === null ? [] : [`Estimated ${percent}%`];
  if (bar.dataset.status) lines.push(bar.dataset.status);
  const start = Number(bar.dataset.stepStartMs);
  if (start > 0 && start <= now) {
    const elapsed = now - start;
    lines.push(`Started ${localTime(start, now)}`, `Running for ${duration(elapsed)}`);
    if (elapsed > 0 && percent > 1 && percent < 100) {
      const total = elapsed * 100 / percent;
      lines.push(`Estimated total running time ${duration(total)}`,
        `Expected completion ${localTime(start + total, now)}`);
    }
  }
  return lines.join("\n");
}

export function updateProgressTitles(board, now = Date.now()) {
  for (const label of board.querySelectorAll("[data-activity-start-ms]")) {
    const elapsed = duration(Math.max(0, now - Number(label.dataset.activityStartMs)));
    if (label.textContent !== elapsed) label.textContent = elapsed;
  }
  for (const bar of board.querySelectorAll("progress[data-step-start-ms]")) {
    const title = progressTitle(bar, now);
    if (bar.title !== title) bar.title = title;
  }
}
