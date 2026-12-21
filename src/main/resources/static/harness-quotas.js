const usage = document.querySelector(".usage");
const button = usage.querySelector("button");
const harnesses = usage.querySelectorAll("[data-quota-url]");
const pending = new Set();

function quotaDetails(name, {label, tooltip}) {
  if (tooltip === name) return label;
  return tooltip.startsWith(name + "\n") ? tooltip.slice(name.length + 1) : tooltip;
}

async function refresh(harness) {
  if (document.hidden || !harness.isConnected || pending.has(harness)) return;
  pending.add(harness);
  const remaining = harness.querySelector("[data-remaining]");
  const name = harness.querySelector("b").textContent;
  try {
    const response = await fetch(harness.dataset.quotaUrl, {cache: "no-store"});
    if (response.status === 404) {
      harness.remove();
      return;
    }
    if (!response.ok) throw new Error();
    const text = quotaDetails(name, await response.json());
    if (remaining.textContent !== text) remaining.textContent = text;
  } catch {
    remaining.textContent = "Quota unavailable";
  } finally {
    pending.delete(harness);
  }
}

function refreshAll() {
  harnesses.forEach(refresh);
}

const show = () => usage.classList.remove("dismissed");
button.addEventListener("focus", show);
button.addEventListener("click", () => {
  show();
  button.focus();
});
usage.addEventListener("mouseenter", show);
document.addEventListener("keydown", event => {
  if (event.key === "Escape") usage.classList.add("dismissed");
});

if (document.querySelector("main.dashboard")) {
  usage.addEventListener("mouseenter", refreshAll);
  button.addEventListener("focus", refreshAll);
} else if (harnesses.length) {
  refreshAll();
  window.setInterval(refreshAll, 60_000);
  document.addEventListener("visibilitychange", refreshAll);
}
