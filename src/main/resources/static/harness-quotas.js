const harnesses = document.querySelectorAll("[data-quota-url]");
const pending = new Set();

async function refresh(harness) {
  if (document.hidden || !harness.isConnected || pending.has(harness)) return;
  pending.add(harness);
  const remaining = harness.querySelector("[data-remaining]");
  try {
    const response = await fetch(harness.dataset.quotaUrl, {cache: "no-store"});
    if (response.status === 404) {
      harness.remove();
      return;
    }
    if (!response.ok) throw new Error();
    const label = await response.text();
    if (remaining.textContent !== label) remaining.textContent = label;
  } catch {
    remaining.textContent = "Quota unavailable";
  } finally {
    pending.delete(harness);
  }
}

function refreshAll() {
  harnesses.forEach(refresh);
}

refreshAll();
window.setInterval(refreshAll, 60_000);
document.addEventListener("visibilitychange", refreshAll);
