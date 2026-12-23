const dialog = document.getElementById("template-values");
const editor = document.getElementById("ticket-editor");
const fields = editor.querySelectorAll("#ticket-title, #ticket-description, textarea[name=goals]");
const pattern = /\$\{([^{}\s:]+)\}/gu;
const inputs = new Map();
const row = dialog.querySelector("template");

for (const field of fields) {
  for (const [, name] of field.value.matchAll(pattern)) {
    if (inputs.has(name)) continue;
    const copy = row.content.cloneNode(true);
    copy.querySelector(".settings-label").textContent = name;
    inputs.set(name, copy.querySelector("input"));
    row.before(copy);
  }
}

if (inputs.size) {
  editor.hidden = true;
  dialog.addEventListener("cancel", event => {
    event.preventDefault();
    location.assign(dialog.querySelector("a").href);
  });
  dialog.querySelector("form").addEventListener("submit", event => {
    event.preventDefault();
    for (const field of fields) {
      field.value = field.value.replace(pattern, (_, name) => inputs.get(name).value);
      field.dispatchEvent(new Event("input", { bubbles: true }));
    }
    dialog.close();
    editor.hidden = false;
    document.getElementById("ticket-title").focus();
  });
  dialog.showModal();
}
