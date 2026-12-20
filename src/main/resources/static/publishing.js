const form = document.querySelector("#publishing");
const status = form.querySelector("#publishing-status");
const saved = document.querySelector("#saved-announcements");
const choices = document.querySelector("#announcement-choices");
const warning = document.querySelector("#announcement-warning");
const options = () => form.querySelectorAll('input[type="checkbox"]');
const url = form.elements.publicUrl;
const homepage = document.querySelector("#homepage");
const delivery = form.querySelector("#blog-delivery");

function updateWarnings() {
  const published = form.elements.publishBlog.defaultChecked;
  if (saved) saved.hidden = published;
  if (warning) warning.hidden = published || !choices.querySelector("input:checked");
}

// Keep the destination draft in the browser, including any unsaved connection fields.
form.dataset.saveInPlace = "";
form.addEventListener("input", () => {
  const changed = url.value !== url.defaultValue ||
    [...options()].some(option => option.checked !== option.defaultChecked);
  if (form.elements.integrate) {
    form.querySelector("#blog-location").hidden = !form.elements.integrate.checked;
    url.disabled = !form.elements.integrate.checked;
  }
  status.textContent = changed ? "Unsaved changes" : "";
});
form.addEventListener("canai-saved", ({ detail }) => {
  for (const option of options()) option.defaultChecked = detail.has(option.name);
  if (detail.has("publicUrl")) url.defaultValue = detail.get("publicUrl");
  if (detail.has("integrate")) {
    form.querySelector("#integration-choice").remove();
    form.querySelector("#standalone-help").hidden = true;
    form.querySelector("#integrated-help").hidden = false;
    homepage.hidden = false;
  }
  const enabled = detail.has("publishBlog");
  homepage.querySelector("button").disabled = !enabled;
  homepage.querySelector("#homepage-enable").hidden = enabled;
  delivery.hidden = !enabled;
  delivery.querySelector("p").textContent = "Refresh to check publication and build requests.";
  status.textContent = "Publishing settings saved.";
  updateWarnings();
});
homepage.dataset.saveInPlace = "";
homepage.addEventListener("submit", () => {
  homepage.querySelector("#homepage-status").textContent = "";
});
homepage.addEventListener("canai-saved", async () => {
  const notice = homepage.querySelector("#homepage-status");
  notice.textContent = "Setup checked. See GitHub Actions for deployment.";
  try {
    const response = await fetch(location.pathname, { cache: "no-store" });
    const page = new DOMParser().parseFromString(await response.text(), "text/html");
    const message = page.querySelector("#homepage-status")?.textContent;
    if (message) notice.textContent = message;
  } catch {
    // Keep the confirmation even when the detailed receipt cannot be loaded.
  }
});
choices?.addEventListener("change", updateWarnings);
updateWarnings();
