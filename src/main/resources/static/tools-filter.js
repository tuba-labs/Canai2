const filter = document.getElementById("tool-filter");
const summary = document.getElementById("tool-summary");
const empty = document.getElementById("tool-empty");
const groups = Array.from(document.querySelectorAll("[data-tool-group]"), section => ({
  section,
  rows: Array.from(section.querySelectorAll("[data-tool-name]"))
}));

function filterTools() {
  const query = filter.value.trim().toLowerCase();
  const [available, missing] = groups.map(({ section, rows }) => {
    let visible = 0;
    for (const row of rows) {
      const matches = row.dataset.toolName.toLowerCase().includes(query);
      row.hidden = !matches;
      visible += Number(matches);
    }
    section.hidden = visible === 0;
    return visible;
  });
  summary.textContent = `${available} available · ${missing} missing`;
  empty.hidden = available + missing > 0;
}

filter.addEventListener("input", filterTools);
filterTools();
