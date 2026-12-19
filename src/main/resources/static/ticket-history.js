import "./settings-tabs.js";
import { enableMessages } from "./exchange-messages.js";

const panel = document.getElementById("ai-history");
const tab = document.getElementById("history-tab");
const url = panel.dataset.url;
const status = panel.querySelector("[data-history-status]");
const retry = panel.querySelector("[data-history-retry]");
const content = panel.querySelector("[data-history-content]");
let loading = false;

async function refresh() {
  if (loading || panel.hidden) return;
  loading = true;
  retry.hidden = true;
  status.textContent = "Loading AI history…";
  try {
    const response = await fetch(url, {cache: "no-store"});
    if (!response.ok) throw new Error();
    const page = new DOMParser().parseFromString(await response.text(), "text/html");
    const rows = page.querySelector("[data-history-count]");
    if (!rows) throw new Error();
    tab.textContent = "AI history (" + rows.dataset.historyCount + ")";
    content.replaceChildren(rows);
    enableMessages(content, url);
    status.textContent = "";
  } catch {
    status.textContent = "Could not refresh AI history.";
    retry.hidden = false;
  } finally {
    loading = false;
  }
}

enableMessages(document.getElementById("ticket-panel"), url);
retry.addEventListener("click", refresh);
new MutationObserver(refresh).observe(panel, {attributes: true, attributeFilter: ["hidden"]});
refresh();
