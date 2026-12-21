const source = document.querySelector("[data-source]");
if (source) {
  const select = source.querySelector("select");
  function updateBranches() {
    let creating = false;
    for (const row of document.querySelectorAll("[data-branch]")) {
      const create = !row.querySelector("select").value;
      const input = row.querySelector("input");
      input.hidden = input.disabled = !create;
      input.required = create;
      creating ||= create;
    }
    source.hidden = select.disabled = !creating;
    source.querySelector("[data-commit-display]").textContent = select.selectedOptions[0].dataset.commit;
  }
  source.closest("form").addEventListener("change", updateBranches);
  window.addEventListener("pageshow", updateBranches);
  updateBranches();
}

const empty = document.querySelector('form[data-empty="true"]');
if (empty) {
  const categories = empty.querySelector("#CATEGORY");
  const others = empty.querySelectorAll('input[name="choices"]:not(#CATEGORY)');
  empty.addEventListener("change", event => {
    if (event.target === categories && !categories.checked) {
      others.forEach(input => input.checked = false);
    } else if ([...others].some(input => input.checked)) {
      categories.checked = true;
    }
  });
}
