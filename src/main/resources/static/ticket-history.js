import "./settings-tabs.js";
import { enableMessages } from "./exchange-messages.js";
import { beginRequest } from "./request-progress.js";

function historyPanel(panel, label, loaded) {
  const url = panel.dataset.url;
  const status = panel.querySelector("[data-history-status]");
  const retry = panel.querySelector("[data-history-retry]");
  const content = panel.querySelector("[data-history-content]");
  let loading = false;

  async function refresh() {
    if (loading || panel.hidden) return;
    loading = true;
    retry.hidden = true;
    status.textContent = "Loading " + label + "…";
    const finish = beginRequest();
    try {
      const response = await fetch(url, {cache: "no-store"});
      if (!response.ok) throw new Error();
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      const rows = page.querySelector("[data-history-count]");
      if (!rows) throw new Error();
      content.replaceChildren(rows);
      loaded(content, url, rows.dataset.historyCount);
      status.textContent = "";
    } catch {
      status.textContent = "Could not refresh " + label + ".";
      retry.hidden = false;
    } finally {
      finish();
      loading = false;
    }
  }

  retry.addEventListener("click", refresh);
  new MutationObserver(refresh).observe(panel, {attributes: true, attributeFilter: ["hidden"]});
  refresh();
}

const ai = document.getElementById("ai-history");
enableMessages(document.getElementById("ticket-panel"), ai.dataset.url);
historyPanel(ai, "AI history", (content, url, count) => {
  document.getElementById("history-tab").textContent = "AI history (" + count + ")";
  enableMessages(content, url);
});
historyPanel(document.getElementById("publications"), "publication log", () => {});
