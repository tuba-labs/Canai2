const engines = document.querySelector("[data-board-engines]");

if (engines) {
  const key = "canai.ticket.engines." + engines.dataset.boardEngines;
  let open = false;

  try {
    open = localStorage.getItem(key) === "open";
  } catch {
    // The choices remain usable if browser storage is unavailable.
  }

  engines.open = engines.open || open || !!engines.querySelector("[aria-invalid=true]")
    || Array.from(engines.querySelectorAll("select[required]")).some(select => !select.value);
  let current = engines.open;

  engines.addEventListener("toggle", () => {
    if (engines.open === current) return;
    current = engines.open;
    try {
      localStorage.setItem(key, current ? "open" : "closed");
    } catch {
      // The current page still follows the user's choice.
    }
  });

  engines.addEventListener("invalid", () => {
    engines.open = true;
    current = true;
  }, true);
}
