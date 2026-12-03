const goals = document.querySelector("[data-ticket-goals]");

function newGoal() {
  const template = goals.querySelector("[data-goal-template]");
  const row = template.content.cloneNode(true);
  const input = row.querySelector("textarea");
  template.before(row);
  return input;
}

export function addSuggestedGoal(text) {
  const empty = Array.from(goals.querySelectorAll("[data-goal-row]")).find(row =>
    !row.querySelector("textarea").value.trim() && !row.querySelector("[name=goalIds]").value);
  (empty?.querySelector("textarea") ?? newGoal()).value = text;
}

if (goals) {
  const add = goals.querySelector("[data-add-goal]");
  add.hidden = false;
  for (const remove of goals.querySelectorAll("[data-remove-goal]")) {
    remove.hidden = false;
  }

  add.addEventListener("click", () => newGoal().focus());

  goals.addEventListener("click", event => {
    const remove = event.target.closest("[data-remove-goal]");
    if (remove) {
      remove.closest("[data-goal-row]").remove();
      add.focus();
    }
  });
}
