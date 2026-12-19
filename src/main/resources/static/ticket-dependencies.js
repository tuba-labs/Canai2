const search = document.getElementById("dependency-search");
if (search) {
  const field = search.closest("[data-dependencies]");
  const status = field.querySelector("[data-match-count]");
  const targets = [...field.querySelectorAll("[data-targets] > div")].map(row => ({
    row, input: row.querySelector("input"), text: row.textContent.toLowerCase()
  }));
  function filter() {
    const query = search.value.trim().toLowerCase();
    let count = 0;
    for (const { row, input, text } of targets) {
      const matches = query && text.includes(query);
      if (matches) count++;
      row.hidden = !input.checked && (!matches || count > 12);
    }
    status.textContent = !query ? "" : !count ? "No matching tickets"
      : count > 12 ? "Showing the first 12 matches. Refine your search." : "";
  }
  search.addEventListener("input", filter);
  search.addEventListener("keydown", event => {
    if (event.key === "Enter") event.preventDefault();
  });
  field.addEventListener("change", filter);
  filter();
}
