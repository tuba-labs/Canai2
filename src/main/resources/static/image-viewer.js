import { openDialog } from "./dialogs.js";

function showImage(opener, src, alt, fallback) {
  // Keep the original URL and dialog independent of the live transcript.
  const dialog = document.createElement("dialog");
  dialog.className = "image-viewer";
  dialog.innerHTML = `
    <header>
      <h2>Image preview</h2>
      <a class="secondary-action" target="_blank" rel="noopener">Open in new tab</a>
      <a class="secondary-action" download>Download</a>
      <button class="primary-action" type="button" autofocus>Close</button>
    </header>
    <img>
    <p role="alert" hidden>Unable to display this image.</p>`;
  const image = dialog.querySelector("img");
  image.alt = alt;
  image.onerror = () => {
    image.hidden = true;
    dialog.querySelector("p").hidden = false;
  };
  image.src = src;
  for (const link of dialog.querySelectorAll("a")) link.href = src;
  dialog.querySelector("button").onclick = () => dialog.close();
  dialog.onclick = event => {
    if (event.target !== dialog) return;
    const rect = dialog.getBoundingClientRect();
    if (event.clientX < rect.left || event.clientX > rect.right ||
        event.clientY < rect.top || event.clientY > rect.bottom) dialog.close();
  };
  dialog.onclose = () => dialog.remove();
  document.body.append(dialog);
  openDialog(dialog, { opener, fallback });
}

export function investigationImage(image) {
  const preview = document.createElement("button");
  preview.type = "button";
  preview.className = "image-preview";
  preview.setAttribute("aria-haspopup", "dialog");
  preview.setAttribute("aria-label", image.alt ? "View image: " + image.alt : "View image");
  image.replaceWith(preview);
  preview.append(image);
  preview.onclick = event => {
    event.preventDefault();
    // The same file may occur inline and below a message, or in several replies.
    const matches = () => [...document.querySelectorAll(".image-preview img")]
      .filter(other => other.src === image.src);
    const index = matches().indexOf(image);
    showImage(preview, image.src, image.alt,
      () => matches()[index]?.parentElement ?? document.getElementById("transcript"));
  };
}

for (const link of document.querySelectorAll(".ticket-report-images a")) {
  link.onclick = event => {
    event.preventDefault();
    showImage(link, link.href, link.querySelector("img").alt);
  };
}
