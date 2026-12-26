import { beginModal } from "./modal-progress.js";
import { saveAttachment } from "./restart-forms.js";

const search = document.querySelector("#reader-search");
const reader = document.querySelector("#knowledge-reader");
const create = document.querySelector("#reader-new-entry");
const sections = Array.from(reader.querySelectorAll("[data-section]"), section => ({
  section,
  name: section.querySelector("h2").textContent.toLowerCase(),
  hasInstructions: !!section.querySelector("details"),
  entries: Array.from(section.querySelectorAll("article"), article => ({
    article,
    text: ["h3", "p"].map(tag => article.querySelector(tag)?.textContent ?? "")
      .join(" ").toLowerCase()
  }))
}));

function filter() {
  const category = reader.querySelector("button[aria-current]").value;
  if (create) {
    const url = sections[category]?.section.dataset.newEntry;
    create.hidden = !url;
    if (url) create.href = url;
    else create.removeAttribute("href");
  }
  const query = search.value.trim().toLowerCase();
  let count = 0;
  for (const { section, name, hasInstructions, entries } of sections) {
    if (category && section.dataset.section !== category) {
      section.hidden = true;
      continue;
    }
    const matchesName = name.includes(query);
    let matches = 0;
    for (const { article, text } of entries) {
      article.hidden = !matchesName && !text.includes(query);
      if (!article.hidden) matches++;
    }
    count += matches;
    section.hidden = !matches && !(matchesName && (category || hasInstructions || query));
  }
  const empty = document.querySelector("#reader-empty");
  empty.hidden = count > 0 || !!reader.querySelector("[data-section]:not([hidden]) details");
  empty.textContent = query ? "No entries match this search." : "No entries yet.";
  document.querySelector("#reader-count").textContent = count === 1 ? "1 entry" : count + " entries";
}

for (const button of reader.querySelectorAll("button")) {
  button.addEventListener("click", () => {
    reader.querySelector("[aria-current]").removeAttribute("aria-current");
    button.setAttribute("aria-current", "true");
    filter();
    if (reader.getBoundingClientRect().top < 0) reader.scrollIntoView();
  });
}
search.addEventListener("input", filter);
filter();

const download = document.querySelector("#export-handbook");
const error = document.querySelector("#handbook-error");
download.addEventListener("click", async event => {
  event.preventDefault();
  const { finish } = beginModal("Preparing knowledge handbook…", download);
  error.hidden = true;
  try {
    await saveAttachment(await fetch(download.href, { cache: "no-store", redirect: "error" }));
  } catch {
    error.textContent = "Could not download the handbook. Check your connection and try again.";
    error.hidden = false;
  } finally {
    finish();
  }
});
