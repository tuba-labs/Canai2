import { highlight } from "./proposal-rewrite.js";

function element(tag, text, className = "") {
  const node = document.createElement(tag);
  node.textContent = text;
  node.className = className;
  return node;
}

const characters = count => count + (count === 1 ? " character" : " characters");

export function renderReview(find, rows, refresh) {
  const container = find("#summary-groups");
  const all = find("#summary-all");
  container.replaceChildren();
  all.replaceChildren();
  const groups = new Map();
  for (const row of rows) {
    const name = row.entry.category;
    if (!groups.has(name)) groups.set(name, []);
    groups.get(name).push(row);
  }

  function actions(items, suffix) {
    const bar = element("div", "", "summary-actions");
    const choices = items.filter(row => row.suggestion && row.suggestion !== row.entry.summary);
    if (!refresh || !choices.length) return bar;
    for (const choice of ["Accept", "Reject"]) {
      const button = element("button", choice + suffix, "secondary-action");
      button.dataset.choice = choice;
      if (!suffix) button.setAttribute("aria-pressed", "false");
      button.onclick = () => {
        for (const row of choices) {
          row.decision = !suffix && row.decision === choice ? "" : choice;
          row.showDecision();
        }
        refresh();
      };
      bar.append(button);
    }
    return bar;
  }

  if (rows.length > 1) all.append(actions(rows, " all"));
  for (const [name, items] of groups) {
    const header = element("header", "", "summary-tools");
    header.append(element("h3", name));
    if (groups.size > 1) header.append(actions(items, " category"));
    container.append(header);
    for (const row of items) {
      const article = element("article", "", "summary-comparison");
      const { entry, suggestion } = row;
      const before = element("p", entry.summary);
      const after = element("p", suggestion || row.failure, row.failure ? "proposal-error" : "");
      const original = element("div");
      const proposed = element("div");
      const length = Array.from(entry.summary).length;
      const size = suggestion ? Array.from(suggestion).length : 0;
      const kind = entry.kind === "LESSON" ? "Lesson" : "Product";
      original.append(element("strong", kind + " · Original · " + characters(length)), before);
      const difference = size === length ? "No reduction" : (length - size) + " fewer";
      proposed.append(element("strong", suggestion
        ? "Suggested · " + characters(size) + " · " + difference : "Suggestion failed"), after);
      article.append(original, proposed);
      if (suggestion && suggestion !== entry.summary) {
        highlight(before, after, entry.summary, suggestion);
        if (refresh) {
          const buttons = actions([row], "");
          row.showDecision = () => {
            for (const button of buttons.children) {
              const choice = button.dataset.choice;
              const active = row.decision === choice;
              button.setAttribute("aria-pressed", String(active));
              button.textContent = active ? choice + "ed" : choice;
            }
          };
          row.showDecision();
          article.append(buttons);
        } else {
          article.append(element("strong", row.saveError || (row.saved ? "Saved"
            : row.decision === "Reject" ? "Rejected" : "Not saved"),
            row.saveError ? "proposal-error" : ""));
        }
      } else if (suggestion) {
        article.append(element("strong", "Unchanged"));
      }
      container.append(article);
    }
  }
}
