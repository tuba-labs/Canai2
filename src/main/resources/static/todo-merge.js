import { disableFor } from "./button-state.js";

const list = document.querySelector("#merge-order");
if (list) {
  const goals = document.querySelector("#merge-goals");
  const text = document.querySelector("#merge-text");
  const id = row => row.querySelector("[name=order]").value;
  const depends = (row, parent) => (row.dataset.parents ?? "").split(" ").includes(id(parent));

  function refresh() {
    const sections = ["Merged tickets:"];
    Array.from(list.children).forEach((row, index) => {
      const number = "#" + (index + 1);
      row.querySelector("[data-number]").textContent = number;
      sections.push(number + "\n" + row.querySelector("template").content.textContent);
      const previous = row.previousElementSibling;
      const next = row.nextElementSibling;
      const reason = "Keep the prerequisite before its dependent.";
      disableFor(row.querySelector('[data-move="-1"]'), !previous
        ? "Already first." : depends(row, previous) && reason);
      disableFor(row.querySelector('[data-move="1"]'), !next
        ? "Already last." : depends(next, row) && reason);
      for (const goal of goals.querySelectorAll(`[data-owner="${id(row)}"]`)) goals.append(goal);
    });
    text.value = sections.join("\n\n");
  }

  list.addEventListener("click", event => {
    const button = event.target.closest("button[data-move]");
    if (!button || button.disabled) return;
    const row = button.closest("li");
    if (button.dataset.move === "-1") row.previousElementSibling.before(row);
    else row.nextElementSibling.after(row);
    refresh();
    (button.disabled ? row.querySelector("button:enabled") : button).focus();
  });
  refresh();
}
