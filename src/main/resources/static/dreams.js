import { mutate } from "./restart.js";

function navigate(run) {
  const select = run.querySelector("[data-category]");
  if (!select) return;
  const groups = [...run.querySelectorAll("[data-group]")];
  const previous = run.querySelector("[data-prev]");
  const next = run.querySelector("[data-next]");
  const key = location.pathname + "/" + run.id;
  let current;
  function remember(id) {
    try {
      localStorage.setItem(key, id);
    } catch {
      // The URL still identifies the selected finding when storage is disabled.
    }
  }

  function show(article, updateHash = false) {
    current = article;
    const group = article.closest("[data-group]");
    const items = [...group.querySelectorAll("article")];
    const index = items.indexOf(article);
    select.value = group.dataset.name || "";
    groups.forEach(row => row.hidden = row !== group);
    items.forEach(row => row.hidden = row !== article);
    previous.disabled = index === 0;
    next.disabled = index === items.length - 1;
    run.querySelector("[data-position]").textContent = (index + 1) + " of " + items.length;
    remember(article.id);
    if (updateHash) history.replaceState(null, "", "#" + article.id);
  }

  function restore() {
    const target = document.getElementById(location.hash.slice(1));
    let saved;
    try {
      saved = document.getElementById(localStorage.getItem(key));
    } catch {
      saved = null;
    }
    const pending = row => row && run.contains(row) && row.closest("[data-group]");
    show(pending(target) ? target : pending(saved) ? saved : groups[0].querySelector("article"));
  }

  run.addEventListener("submit", event => {
    const form = event.target;
    const group = form.closest("[data-group]");
    if (!group) return;
    const choice = event.submitter?.value;
    if (choice === "REJECT_ALL" && !confirm("Reject all " + form.dataset.count
        + " pending suggestions in " + (select.value || "Other") + " for this run?")) {
      event.preventDefault();
      return;
    }
    if (choice === "ACCEPT" || choice === "PUBLISH") {
      const conflict = form.elements.instructions;
      if (conflict && !conflict.checked) {
        event.preventDefault();
        conflict.setCustomValidity("Confirm the replacement or reject this suggestion.");
        conflict.reportValidity();
        conflict.onchange = () => conflict.setCustomValidity("");
        return;
      }
    }
    if (choice === "INVESTIGATE" || choice === "MOVE") return;
    const items = [...group.querySelectorAll("article")];
    const nextItem = items[items.indexOf(current) + 1] || items.find(row => row !== current);
    if (nextItem) remember(nextItem.id);
  });

  select.onchange = () => show(groups[select.selectedIndex].querySelector("article"), true);
  previous.onclick = () => show(current.previousElementSibling, true);
  next.onclick = () => show(current.nextElementSibling, true);
  window.addEventListener("hashchange", restore);
  restore();
}

function reveal() {
  const target = document.getElementById(location.hash.slice(1));
  if (!target?.matches(".dream-run article")) return;
  for (let parent = target.parentElement; parent; parent = parent.parentElement) {
    if (parent.matches("details")) parent.open = true;
  }
  target.scrollIntoView({ block: "nearest" });
}

function rewrite(panel) {
  const form = panel.closest("form");
  const preview = panel.querySelector("[data-preview]");
  const request = panel.querySelector("[data-request]");
  const status = panel.querySelector("[role=status]");
  const fields = form.elements;
  const snapshot = () => JSON.stringify([fields.summary.value, fields.content.value,
    fields.guidance.value]);
  let before;

  function unchanged() {
    if (before === snapshot()) return true;
    preview.hidden = true;
    status.textContent = "The draft changed. Request a new rewrite.";
    return false;
  }

  request.onclick = async () => {
    before = snapshot();
    request.disabled = true;
    preview.hidden = true;
    status.textContent = "Rewriting…";
    try {
      const body = new FormData();
      for (const name of ["settingsToken", "summary", "content", "guidance"]) {
        body.set(name, fields[name].value);
      }
      const response = await mutate(form.action + "/rewrite", {
        method: "POST", body, progress: "Rewriting finding…", trigger: request
      }, true);
      if (!response.ok) throw new Error();
      const draft = await response.json();
      if (!unchanged()) return;
      preview.querySelector("input").value = draft.summary;
      preview.querySelector("textarea").value = draft.content;
      preview.hidden = false;
      status.textContent = "Review the suggestion. Applying it leaves the finding pending.";
    } catch {
      status.textContent = "Rewrite unavailable. Your draft is unchanged.";
    } finally {
      request.disabled = false;
    }
  };
  panel.querySelector("[data-apply]").onclick = () => {
    if (!unchanged()) return;
    fields.summary.value = preview.querySelector("input").value;
    fields.content.value = preview.querySelector("textarea").value;
    preview.hidden = true;
    panel.open = false;
    fields.content.focus();
  };
}

document.querySelectorAll(".dream-run").forEach(navigate);
document.querySelectorAll("[data-rewrite]").forEach(rewrite);
window.addEventListener("hashchange", reveal);
reveal();
