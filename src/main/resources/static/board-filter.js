function fields(card) {
  const categories = card.querySelectorAll(".ticket-category-labels li");
  const title = card.dataset.filterTitle ?? card.querySelector("h3 a").textContent;
  return [title, card.dataset.filterDescription ?? "",
    ...Array.from(categories, label => label.textContent)];
}

function search(pattern, cards, signal) {
  return new Promise(resolve => {
    const worker = new Worker(new URL("./board-filter-worker.js", import.meta.url));
    const timer = setTimeout(() => finish({
      error: "Search timed out. Simplify the expression."
    }), 1000);
    function finish(result) {
      clearTimeout(timer);
      worker.terminate();
      resolve(result);
    }
    signal.addEventListener("abort", () => finish(null), { once: true });
    worker.onmessage = event => finish(event.data);
    worker.onerror = () => finish({ error: "Search unavailable." });
    worker.postMessage({ pattern, tickets: cards.map(fields) });
  });
}

function showMatches(root, cards, matches) {
  cards.forEach((card, index) => {
    card.hidden = matches ? !matches[index] : false;
  });
  for (const list of root.querySelectorAll("ul.ticket-list")) {
    const heading = list.parentElement.querySelector("h2");
    const total = list.children.length;
    const visible = list.querySelectorAll("[data-board-card]:not([hidden])").length;
    const count = matches ? `${visible} of ${total}` : total;
    heading.textContent = heading.textContent.replace(/\(.*\)$/, `(${count})`);
  }
}

export function setupTicketFilter(board, restoreSelection) {
  const bar = board.querySelector(".board-filter");
  const input = bar.querySelector("input");
  const status = bar.querySelector("#filter-status");
  let pending;

  async function apply(root, current = () => true) {
    if (!root.querySelector(".lanes")) return;
    bar.hidden = false;
    // A new keystroke or board revision supersedes the previous search.
    pending?.abort();
    const cards = Array.from(root.querySelectorAll("[data-board-card]"));
    let result = {};
    if (input.value) {
      pending = new AbortController();
      result = await search(input.value, cards, pending.signal)
        .catch(() => ({ error: "Search unavailable." }));
      if (!result || !current()) return false;
    }
    pending = null;
    const { matches, error } = result;
    input.setAttribute("aria-invalid", String(!!error));
    const message = error ? error + " Showing all tickets." : (matches
      ? `${matches.filter(Boolean).length} of ${cards.length} tickets` : "");
    if (status.textContent !== message) status.textContent = message;
    showMatches(root, cards, matches);
    restoreSelection(root);
    return true;
  }

  input.addEventListener("input", () => apply(board));
  apply(board);
  return apply;
}
