const harnesses = document.querySelectorAll("[data-quota-url]");
const pending = new Set();

async function refresh(harness) {
  if (document.hidden || !harness.isConnected || pending.has(harness)) return;
  pending.add(harness);
  const remaining = harness.querySelector("[data-remaining]");
  const tooltip = harness.querySelector('[role="tooltip"]');
  try {
    const response = await fetch(harness.dataset.quotaUrl, {cache: "no-store"});
    if (response.status === 404) {
      harness.remove();
      return;
    }
    if (!response.ok) throw new Error();
    const {label, tooltip: details} = await response.json();
    if (remaining.textContent !== label) remaining.textContent = label;
    if (tooltip.textContent !== details) tooltip.textContent = details;
  } catch {
    remaining.textContent = "Quota unavailable";
    tooltip.textContent = harness.getAttribute("aria-label");
  } finally {
    pending.delete(harness);
  }
}

function refreshAll() {
  harnesses.forEach(refresh);
}

for (const harness of harnesses) {
  const show = () => harness.classList.remove("dismissed");
  harness.addEventListener("focus", show);
  harness.addEventListener("mouseenter", show);
}
document.addEventListener("keydown", event => {
  if (event.key === "Escape") harnesses.forEach(harness => harness.classList.add("dismissed"));
});

refreshAll();
window.setInterval(refreshAll, 60_000);
document.addEventListener("visibilitychange", refreshAll);
