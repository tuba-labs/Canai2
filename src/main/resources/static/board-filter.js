import { withProgress } from "./request-progress.js";

function searchData(card) {
  const id = card.dataset.boardCard;
  if (!id) return { fields: [card.querySelector("strong").textContent] };
  const categories = card.querySelectorAll(".ticket-category-labels li");
  const title = card.dataset.filterTitle ?? card.querySelector("h3 a").textContent;
  const fields = [title, card.dataset.filterDescription ?? "",
    ...Array.from(categories, label => label.textContent)];
  const dependencies = card.dataset.filterDependencies;
  return { id, fields, dependencies: dependencies ? dependencies.split(" ") : [] };
}

export function searchCards(pattern, cards, signal) {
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
    worker.postMessage({ pattern, cards });
  });
}

const manualLane = '[data-stage="MANUAL_TEST"]';
const nextFilter = { All: "RC", RC: "Non-RC", "Non-RC": "All" };

function showCandidateFilter(root, filter) {
  const button = root.querySelector("#candidate-filter");
  if (!button) return;
  button.hidden = false;
  button.textContent = filter;
  button.title = "Filter Ready for RC by release candidate · " + filter
    + " · Show " + nextFilter[filter] + " next";
  button.setAttribute("aria-label", button.title);
}

function showMatches(root, cards, matches, filter) {
  cards.forEach((card, index) => {
    card.hidden = matches?.[index] === false;
    if (!card.hidden && filter !== "All" && card.closest(manualLane)) {
      const included = card.querySelector(".candidate-badge") !== null;
      card.hidden = included !== (filter === "RC");
    }
  });
  for (const list of root.querySelectorAll(".ticket-list")) {
    const heading = list.parentElement.querySelector("h2");
    const total = list.children.length;
    const visible = list.querySelectorAll(":scope > :not([hidden])").length;
    const filtered = matches || (filter !== "All" && list.closest(manualLane));
    const count = filtered ? `${visible} of ${total}` : total;
    heading.textContent = heading.textContent.replace(/\(.*\)$/, `(${count})`);
  }
}

export function setupTicketFilter(board, restoreSelection) {
  const bar = board.querySelector(".board-filter");
  const input = bar.querySelector("input");
  const status = bar.querySelector("#filter-status");
  let filter = "All";
  let pending;

  async function apply(root, current = () => true) {
    if (!root.querySelector(".lanes")) return;
    bar.hidden = false;
    // A new keystroke or board revision supersedes the previous search.
    pending?.abort();
    const cards = Array.from(root.querySelectorAll(".ticket-list > *"));
    let result = {};
    if (input.value) {
      pending = new AbortController();
      result = await searchCards(input.value, cards.map(searchData), pending.signal)
        .catch(() => ({ error: "Search unavailable." }));
      if (!result || !current()) return false;
    }
    pending = null;
    const { matches, error } = result;
    input.setAttribute("aria-invalid", String(!!error));
    showCandidateFilter(root, filter);
    showMatches(root, cards, matches, filter);
    const message = error ? error + " Search ignored." : (matches || filter !== "All"
      ? `${cards.filter(card => !card.hidden).length} of ${cards.length} items` : "");
    if (status.textContent !== message) status.textContent = message;
    restoreSelection(root);
    return true;
  }

  input.addEventListener("input", () => withProgress(apply(board)));
  board.addEventListener("click", event => {
    if (!event.target.closest("#candidate-filter")) return;
    filter = nextFilter[filter];
    withProgress(apply(board));
  });
  apply(board);
  return apply;
}
