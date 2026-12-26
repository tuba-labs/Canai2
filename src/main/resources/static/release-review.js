import { disableFor } from "./button-state.js";
import { watchView } from "./live-view.js";
import { displayRead } from "./board-updates.js";

// Refresh only the review so the draft and unsaved fields stay intact.
const review = document.getElementById("release-review");
const start = document.querySelector("#ticket-editor [name=start]");
let refreshing = false;

function updateStart(panel) {
  if (start) disableFor(start, panel.dataset.blocked === "true" &&
    (panel.dataset.activeRelease === "true" ? "A release is already active."
      : "Resolve the blocking tickets before releasing."));
}

updateStart(review);

const url = new URL(review.dataset.url, location.href);
const board = url.pathname.split("/r/").pop().split("/")[0];
const candidate = url.searchParams.get("candidate");
const live = watchView("review:" + board + (candidate ? ":" + candidate : ""), display);

function display(html) {
  const page = new DOMParser().parseFromString(html, "text/html");
  const next = page.getElementById("release-review");
  if (!next) throw new Error("Missing release review");
  if (review.innerHTML !== next.innerHTML) {
    const focus = review.contains(document.activeElement) && document.activeElement.href;
    review.replaceChildren(...next.childNodes);
    if (focus) Array.from(review.querySelectorAll("a")).find(a => a.href === focus)?.focus();
  }
  review.dataset.blocked = next.dataset.blocked;
  review.dataset.activeRelease = next.dataset.activeRelease;
  updateStart(review);
}

async function refresh() {
  if (!live.polling() || document.hidden || refreshing) return;
  const current = live.fallback();
  refreshing = true;
  try {
    const response = await displayRead(review.dataset.url, 10000);
    if (!response) return;
    const html = await response.text();
    if (current()) display(html);
  } catch {
    // Keep the last review until the next successful read. Start rechecks on the server.
  } finally {
    refreshing = false;
  }
}

document.addEventListener("visibilitychange", refresh);
window.addEventListener("canai-board-resumed", refresh);
setInterval(refresh, 5000);
