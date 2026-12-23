import { element, button } from "./investigation-review.js";
import { filterContext } from "./investigation-filter.js";
import { withProgress } from "./request-progress.js";

const kinds = { ticket: "Ticket", product: "Product knowledge", lesson: "Lesson",
  category: "Category", investigation: "Investigation" };
const key = row => row.kind + ":" + row.id;

function label(row) {
  return (row.kind === "ticket" ? row.id : kinds[row.kind]) + " · " + row.title;
}

function description(row) {
  return [row.kind === "ticket" ? row.id : kinds[row.kind], row.status,
    row.kind !== "category" && row.categories.join(", "), row.created,
    row.archived && "Archived"].filter(Boolean).join(" · ");
}

async function prepare() {
  const response = await fetch(location.pathname + "/context-index", { cache: "no-store" });
  if (!response.ok) throw new Error();
  return response.json();
}

export function contextPicker(page, text) {
  const dialog = document.getElementById("context-picker");
  if (!dialog) return;
  const open = document.getElementById("add-context");
  const labels = document.getElementById("context-labels");
  const results = document.getElementById("context-results");
  const count = document.getElementById("context-count");
  const status = dialog.querySelector("[role=status]");
  const form = dialog.querySelector("form");
  let selected = new Map();
  let pending;
  let search;
  let rows = [];
  let notice = "Preparing context…";
  let timer;

  // Start independently of opening the picker. Filtering never retries an incomplete load.
  prepare().then(snapshot => {
    if (!dialog.isConnected) return;
    rows = snapshot.rows;
    notice = snapshot.partial ? "Some records are not cached." : "";
    for (const row of rows.filter(item => item.kind === "category")) {
      form.elements.category.add(new Option(row.title, row.keys[0]));
    }
    for (const option of form.elements.source.options) {
      option.disabled = !!option.value && !rows.some(row => row.kind === option.value);
    }
    if (dialog.open) refresh();
  }).catch(() => {
    notice = "Context unavailable. Reload the draft to try again.";
    if (dialog.open) refresh();
  });

  function updateCount() {
    count.textContent = pending.size + " selected";
  }

  function renderLabels() {
    labels.hidden = !selected.size;
    labels.replaceChildren();
    for (const [id, row] of selected) {
      const chip = element("li", "", "ticket-category-chip");
      const remove = button("×", () => {
        selected.delete(id);
        renderLabels();
        open.focus();
      });
      remove.setAttribute("aria-label", "Remove " + label(row));
      chip.title = label(row);
      chip.append(element("span", label(row)), remove);
      labels.append(chip);
    }
  }

  function result(row) {
    const item = element("label");
    const check = element("input");
    check.type = "checkbox";
    check.checked = pending.has(key(row));
    check.onchange = () => {
      if (check.checked) pending.set(key(row), row);
      else pending.delete(key(row));
      updateCount();
    };
    const title = element("span", row.title);
    title.append(element("small", description(row)));
    item.append(check, title);
    return item;
  }

  async function refresh() {
    search?.abort();
    search = new AbortController();
    const { signal } = search;
    const filters = Object.fromEntries(new FormData(form));
    const match = await withProgress(filterContext(rows, filters, signal))
      .catch(() => ({ error: "Search unavailable." }));
    if (signal.aborted || !match) return;
    const found = match.rows ?? [];
    status.textContent = match.error || [found.length ? found.length + " matches" : "No matches",
      notice].filter(Boolean).join(" · ");
    results.replaceChildren(...found.map(result));
    results.scrollTop = 0;
  }

  function show() {
    if (dialog.open || page.dataset.yolo === "true") return;
    pending = new Map(selected);
    updateCount();
    dialog.showModal();
    form.elements.query.select();
    refresh();
  }

  function command(event) {
    if (event.isComposing || text.readOnly || page.dataset.yolo === "true") return;
    const end = text.selectionStart;
    if (!/(?:^|\s)\/addContext$/.test(text.value.slice(0, end))) return;
    text.setRangeText("", end - "/addContext".length, end, "end");
    text.dispatchEvent(new Event("input", { bubbles: true }));
    show();
  }

  open.onclick = show;
  text.addEventListener("input", command);
  form.oninput = event => {
    if (!event.target.name || event.isComposing) return;
    search?.abort();
    clearTimeout(timer);
    timer = setTimeout(refresh, event.target.type === "search" ? 120 : 0);
  };
  form.onreset = () => {
    clearTimeout(timer);
    timer = setTimeout(refresh);
  };
  form.onsubmit = () => {
    selected = pending;
    renderLabels();
  };
  document.getElementById("context-cancel").onclick = () => dialog.close();
  dialog.onclose = () => {
    search?.abort();
    clearTimeout(timer);
    text.focus();
  };

  return {
    submit(data) {
      if (selected.size && !data.has("yolo")) {
        data.set("context", JSON.stringify([...selected.keys()]));
      }
    },
    busy(value) {
      open.disabled = value;
      labels.inert = value;
    },
    finish() {
      text.removeEventListener("input", command);
      selected.clear();
      rows = [];
      results.replaceChildren();
      dialog.remove();
      labels.remove();
      open.remove();
    }
  };
}
