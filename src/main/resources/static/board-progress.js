const time = new Intl.DateTimeFormat("en-GB", { timeStyle: "short" });
const dateTime = new Intl.DateTimeFormat("en-GB", { dateStyle: "medium", timeStyle: "short" });

export function updateProgressTitles(board, now = Date.now()) {
  for (const bar of board.querySelectorAll("progress[data-step-start-ms][value]")) {
    const percent = bar.value;
    const start = Number(bar.dataset.stepStartMs);
    let title = `Estimated ${percent}%`;
    if (percent > 0 && percent < 100 && start > 0 && start < now) {
      const finish = new Date(start + (now - start) * 100 / percent);
      const format = finish.toDateString() === new Date(now).toDateString() ? time : dateTime;
      title += ` · Expected completion ${format.format(finish)}`;
    }
    if (bar.title !== title) bar.title = title;
  }
}
