for (const button of document.querySelectorAll("[data-copy-diagnostic]")) {
  const actions = button.parentElement;
  const diagnostic = actions.querySelector("[data-diagnostic-text]");
  const status = actions.querySelector("[data-copy-status]");
  button.addEventListener("click", async () => {
    try {
      await navigator.clipboard.writeText(diagnostic.value);
      diagnostic.hidden = true;
      status.textContent = "Diagnostic copied.";
    } catch {
      diagnostic.hidden = false;
      diagnostic.focus();
      diagnostic.select();
      status.textContent = "Clipboard unavailable. Copy the selected diagnostic manually.";
    }
  });
}
