// Refresh only the review so the draft and unsaved fields stay intact.
const review = document.getElementById("release-review");
const start = document.querySelector("#ticket-editor [name=start]");
let refreshing = false;

async function refresh() {
  if (document.hidden || refreshing) return;
  refreshing = true;
  try {
    const response = await fetch(review.dataset.url, { cache: "no-store", signal: AbortSignal.timeout(10000) });
    if (!response.ok) return;
    const page = new DOMParser().parseFromString(await response.text(), "text/html");
    const next = page.getElementById("release-review");
    if (!next) return;
    if (review.innerHTML !== next.innerHTML) review.replaceChildren(...next.childNodes);
    review.dataset.blocked = next.dataset.blocked;
    if (start) start.disabled = next.dataset.blocked === "true";
  } catch {
    // Keep the last review until the next successful read. Start rechecks on the server.
  } finally {
    refreshing = false;
  }
}

document.addEventListener("visibilitychange", refresh);
setInterval(refresh, 5000);
