import { button, element } from "./investigation-review.js";

const numbers = new Intl.NumberFormat("en-US");

function measurement(context) {
  if (!context) return;
  const { tokens, capacity, estimated } = context;
  if (!Number.isSafeInteger(tokens) || !Number.isSafeInteger(capacity)
      || tokens < 0 || capacity <= 0 || tokens > capacity) return;
  const used = 100 * tokens / capacity;
  const tone = used >= 90 ? "warning" : used >= 70 ? "amber" : "normal";
  // Keep rounding from crossing a warning boundary.
  const ceiling = used < 70 ? 69 : used < 90 ? 89 : used < 100 ? 99 : 100;
  const percent = (estimated ? "~" : "") + Math.min(Math.round(used), ceiling) + "%";
  const counts = numbers.format(tokens) + " / " + numbers.format(capacity) + " tokens";
  return { tone, percent, counts, estimated };
}

export function latestContext(history) {
  return history.findLast(turn => turn.status === "COMPLETED"
    && (turn.kind === "CHAT" || turn.kind === "COMPACT"));
}

export function contextFooter(turn, compact) {
  const event = turn.kind === "COMPACT";
  const before = measurement(turn.beforeContext);
  const current = measurement(turn.context);
  const footer = element(event ? "div" : "footer", "", "context-usage");
  if (event) footer.classList.add("context-event");
  footer.dataset.tone = current?.tone || "normal";
  const details = element("details");
  let label = current ? "Context " + current.counts + " · " + current.percent + " used"
    : "Context usage unavailable";
  if (event) {
    label = "Context compacted · " + (current
      ? (before ? before.percent + " → " : "") + current.percent + " used"
      : "New usage unavailable");
  }
  details.append(element("summary", label));
  if (event && before) details.append(element("p", "Before · " + before.counts));
  if (event && current) details.append(element("p", "After · " + current.counts));
  if (current?.estimated || before?.estimated) {
    details.append(element("p", "The ~ symbol marks estimated token counts and percentages."));
  }
  details.append(element("p", "Context can include instructions, conversation history, "
    + "repository content and tool results. Compaction keeps the visible conversation here."));
  footer.append(details);
  if (current?.tone === "warning") {
    footer.append(element("strong", "Nearly full. Consider compacting context."));
  }
  if (compact) {
    const control = button("Compact context", compact);
    control.id = "compact-context";
    footer.append(control);
  }
  return footer;
}
