(() => {
  const key = "canai.theme";
  const root = document.documentElement;

  function restore() {
    try {
      root.dataset.theme = localStorage.getItem(key) === "dark" ? "dark" : "light";
    } catch {
      // Keep the current theme when browser storage is unavailable.
    }
  }

  // Apply the preference before the stylesheet loads.
  restore();
  document.addEventListener("DOMContentLoaded", () => {
    const toggle = document.getElementById("theme-toggle");
    if (!toggle) return;

    function render() {
      const dark = root.dataset.theme === "dark";
      toggle.setAttribute("aria-pressed", String(dark));
      toggle.title = dark ? "Switch to light theme" : "Switch to dark theme";
    }

    function refresh() {
      restore();
      render();
    }

    toggle.addEventListener("click", () => {
      root.dataset.theme = root.dataset.theme === "dark" ? "light" : "dark";
      render();
      try {
        localStorage.setItem(key, root.dataset.theme);
      } catch {
        // The toggle still works for this page.
      }
    });
    window.addEventListener("storage", event => {
      if (event.key === key || event.key === null) refresh();
    });
    window.addEventListener("pageshow", event => {
      if (event.persisted) refresh();
    });
    render();
    toggle.hidden = false;
  });
})();
