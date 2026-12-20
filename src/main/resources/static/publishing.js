const form = document.querySelector("#publishing");
const status = form.querySelector("#publishing-status");
const saved = document.querySelector("#saved-announcements");
const choices = document.querySelector("#announcement-choices");
const warning = document.querySelector("#announcement-warning");
const options = [form.elements.publishBlog, form.elements.includeBlogDetails];

function updateWarnings() {
  const published = form.elements.publishBlog.defaultChecked;
  if (saved) saved.hidden = published;
  if (warning) warning.hidden = published || !choices.querySelector("input:checked");
}

// Keep the destination draft in the browser, including any unsaved connection fields.
form.dataset.saveInPlace = "";
form.addEventListener("change", () => {
  const changed = options.some(option => option.checked !== option.defaultChecked);
  status.textContent = changed ? "Unsaved changes" : "";
});
form.addEventListener("canai-saved", ({ detail }) => {
  for (const option of options) option.defaultChecked = detail.has(option.name);
  status.textContent = "Publishing settings saved.";
  updateWarnings();
});
choices?.addEventListener("change", updateWarnings);
updateWarnings();
