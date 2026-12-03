const input = document.getElementById("ticket-branch-name");

function normalize(value) {
  return value.toLowerCase().replaceAll(" ", "_").replace(/[^a-z0-9_]/g, "");
}

function normalizeInput() {
  const value = input.value;
  const normalized = normalize(value);
  if (value !== normalized) {
    const start = normalize(value.slice(0, input.selectionStart)).length;
    const end = normalize(value.slice(0, input.selectionEnd)).length;
    const direction = input.selectionDirection;
    input.value = normalized;
    input.setSelectionRange(start, end, direction);
  }
}

input.addEventListener("input", event => {
  if (!event.isComposing) {
    normalizeInput();
  }
});
input.addEventListener("compositionend", normalizeInput);
