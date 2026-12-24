// A confirmed scan continues on the server. Only refresh this section while it runs.
const panel = document.querySelector("#ticket-problems[data-results]");
if (panel) setTimeout(refresh, 1500);

async function refresh() {
  try {
    const response = await fetch(panel.dataset.results, {
      cache: "no-store", redirect: "error", signal: AbortSignal.timeout(4500)
    });
    if (response.status === 204) return setTimeout(refresh, 2000);
    if (!response.ok) throw new Error();
    const page = new DOMParser().parseFromString(await response.text(), "text/html");
    const next = page.getElementById("ticket-problems");
    if (!next) throw new Error();
    if (next.dataset.results) return setTimeout(refresh, 2000);
    const focused = panel.contains(document.activeElement);
    panel.replaceWith(next);
    if (focused) next.querySelector("a").focus({ preventScroll: true });
  } catch {
    const status = panel.querySelector('[role="status"]');
    status.textContent = "Could not confirm the result. ";
    const link = document.createElement("a");
    link.href = location.pathname;
    link.textContent = "Refresh results";
    status.append(link);
  }
}
