import { element, button, diagrams } from "./investigation-review.js";
import { attachmentId } from "./ticket-attachments.js";
import { onFilePaste } from "./attachment-paste.js";

const byId = id => document.getElementById(id);

export function conversationHistory(history, filesUrl, error, previewImage) {
  function copy(label, source) {
    const control = button(label, async () => {
      try {
        await navigator.clipboard.writeText(source);
        control.textContent = "Copied";
        setTimeout(() => { control.textContent = label; }, 1400);
      } catch { error("Clipboard unavailable. Select the text to copy it."); }
    });
    return control;
  }

  function message(author, raw, metrics = "", human = author === "You") {
    const item = element("article", "", human ? "chat-user" : "chat-answer");
    const header = element("header", "", "message-heading");
    header.append(element("strong", author), element("span", metrics));
    if (raw) header.append(copy("Copy", raw));
    const content = element("div", "", "chat-content");
    item.append(header, content);
    history.append(item);
    return { item, header, content };
  }

  function markdown(content, html) {
    // Only the server's escaped, URL-filtered CommonMark output is inserted as HTML.
    content.innerHTML = html;
    if (previewImage) content.querySelectorAll("img").forEach(previewImage);
    for (const code of content.querySelectorAll("pre > code")) {
      code.parentNode.after(copy("Copy code", code.textContent));
    }
  }

  function reply(author, raw, html, metrics) {
    const { item, content } = message(author, raw, metrics);
    markdown(content, html);
    return item;
  }

  // Keep the selected view through live history refreshes, only for this page.
  const markdownPreviews = new Set();

  function userMessage({ id, attachments }, raw, html, metrics, author = "You") {
    const { item, header, content } = message(author, raw, metrics, true);
    const toggle = button("", () => {
      const formatted = !markdownPreviews.has(id);
      if (formatted) markdownPreviews.add(id);
      else markdownPreviews.delete(id);
      render(formatted);
      if (formatted) diagrams(content);
    });
    function render(formatted) {
      toggle.textContent = formatted ? "Show plain text" : "Markdown preview";
      content.classList.toggle("chat-plain", !formatted);
      if (formatted) markdown(content, html);
      else content.textContent = raw;
    }
    if (html) header.append(toggle);
    render(markdownPreviews.has(id));
    appendFiles(item, attachments);
    return item;
  }

  function appendFiles(message, attachments, label = "") {
    for (const file of attachments) {
      const link = element("a", label + file.name, "file-link");
      link.href = filesUrl + file.id;
      message.append(link);
      if (["image/jpeg", "image/png", "image/gif"].includes(file.mediaType)) {
        const image = new Image();
        image.alt = file.name;
        image.src = link.href + "?inline=true";
        message.append(image);
        previewImage?.(image);
      } else if (label && file.mediaType === "video/webm") {
        const video = document.createElement("video");
        video.controls = true;
        video.playsInline = true;
        video.preload = "metadata";
        video.setAttribute("aria-label", file.name);
        video.src = link.href + "?inline=true";
        message.append(video);
      }
    }
  }
  return { message, reply, userMessage, appendFiles };
}

export function conversationFiles(composer, text, pending, changed,
    field = () => text, removeReference) {
  const picker = byId("picker");
  function pick(files) {
    for (const file of files) {
      const id = attachmentId();
      const token = "${attachment:" + id + "}";
      const row = element("div", "", "chat-actions");
      row.append(button(file.name, () => {
        const target = field();
        if (!target?.isConnected || target.disabled) return;
        target.setRangeText(token, target.selectionStart, target.selectionEnd, "end");
        target.dispatchEvent(new Event("input", { bubbles: true }));
        target.focus();
      }), button("Remove", () => {
        pending.delete(id);
        removeReference?.(token);
        if (text.value.includes(token)) {
          text.value = text.value.replaceAll(token, "");
          text.dispatchEvent(new Event("input", { bubbles: true }));
        }
        row.remove();
        changed();
      }));
      row.firstChild.title = "Insert file reference";
      pending.set(id, { file, row });
      changed();
      byId("files").append(row);
    }
  }

  byId("attach").onclick = () => picker.click();
  picker.onchange = () => { pick(picker.files); picker.value = ""; };
  composer.ondragover = event => { event.preventDefault(); composer.classList.add("drag"); };
  composer.ondragleave = () => composer.classList.remove("drag");
  composer.ondrop = event => {
    event.preventDefault();
    composer.classList.remove("drag");
    pick(event.dataTransfer.files);
  };
  onFilePaste(composer, pick);
}
