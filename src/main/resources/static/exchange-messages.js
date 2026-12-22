import { beginRequest } from "./request-progress.js";

async function copy(text, body, status) {
  try {
    await navigator.clipboard.writeText(text);
    status.textContent = "Copied.";
  } catch {
    const selection = window.getSelection();
    body.focus();
    selection.selectAllChildren(body);
    status.textContent = "Text selected. Copy manually.";
  }
}

function download(text, filename) {
  const link = document.createElement("a");
  link.href = URL.createObjectURL(new Blob([text], {type: "text/plain;charset=utf-8"}));
  link.download = filename;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}

function message(id, label, text) {
  const block = document.getElementById("exchange-message").content.firstElementChild.cloneNode(true);
  block.querySelector("h3").textContent = label;
  const body = block.querySelector("pre");
  body.textContent = text;
  const status = block.querySelector('[role="status"]');
  const [copyButton, downloadButton] = block.querySelectorAll("button");
  copyButton.setAttribute("aria-label", "Copy " + label.toLowerCase());
  downloadButton.setAttribute("aria-label", "Download " + label.toLowerCase());
  copyButton.addEventListener("click", () => copy(text, body, status));
  downloadButton.addEventListener("click", () => download(text, id + "-" + label.toLowerCase() + ".txt"));
  return block;
}

export function enableMessages(container, url) {
  for (const target of container.querySelectorAll("[data-exchange]")) {
    const details = target.closest("details");
    const status = target.querySelector('[role="status"]');
    const retry = target.querySelector("button");
    const id = target.dataset.exchange;
    let loading = false;

    async function load() {
      if (!details.open || loading) return;
      loading = true;
      retry.hidden = true;
      status.textContent = "Loading messages…";
      const finish = beginRequest();
      try {
        const result = await fetch(url + "/" + id, {cache: "no-store"});
        if (!result.ok) throw new Error();
        const {request, response} = await result.json();
        const prompt = message(id, "Request", request);
        if (response == null) {
          status.textContent = details.dataset?.running === "true" ? "In progress" : "No response recorded.";
          target.replaceChildren(prompt, status);
        } else {
          target.replaceChildren(prompt, message(id, "Response", response));
        }
        details.removeEventListener("toggle", load);
      } catch {
        status.textContent = "Could not load these messages.";
        retry.hidden = false;
      } finally {
        finish();
        loading = false;
      }
    }

    retry.addEventListener("click", load);
    details.addEventListener("toggle", load);
    if (details.open) load();
  }
}
