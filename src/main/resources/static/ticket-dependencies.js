import { clearFieldError } from "./field-errors.js";
import { proposalOrder } from "./proposal-order.js";

function registrationPreview(field, preview) {
  const choices = JSON.parse(field.closest("form").elements.reviewOptions.value);
  const items = new Map([...preview.querySelectorAll("[data-proposal]")]
    .map(item => [Number(item.dataset.proposal), item]));
  const options = new Map(choices.filter(choice => items.has(choice.number))
    .map(choice => [choice.number, choice]));
  function update() {
    const selected = [...field.querySelectorAll("[name=prerequisites]:checked")]
      .map(input => Number(input.value));
    const required = proposalOrder(selected, options);
    for (const [number, item] of items) item.hidden = !required.includes(number);
    preview.hidden = !required.length;
  }
  field.addEventListener("change", update);
  update();
}

for (const search of document.querySelectorAll("[data-dependencies] input[type=search]")) {
  const field = search.closest("[data-dependencies]");
  const preview = field.querySelector("[data-registration-preview]");
  if (preview) registrationPreview(field, preview);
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
  field.addEventListener("change", () => clearFieldError(search));
  filter();
}
