const setup = document.getElementById("youtube-setup");
const prompt = setup.querySelector("p");
const button = setup.querySelector("button");
const status = setup.querySelector('[role="status"]');

button.hidden = false;
button.addEventListener("click", async () => {
  try {
    await navigator.clipboard.writeText(prompt.innerText.trim());
    status.textContent = "Copied. Paste into your AI assistant.";
  } catch {
    prompt.focus();
    window.getSelection().selectAllChildren(prompt);
    status.textContent = "Prompt selected. Copy it manually.";
  }
});
