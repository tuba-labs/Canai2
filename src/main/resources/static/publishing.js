import { disableFor } from "./button-state.js";
import { clearFieldError } from "./field-errors.js";
import { openDialog } from "./dialogs.js";
import { beginModal } from "./modal-progress.js";
import { saveAttachment } from "./restart-forms.js";

const form = document.querySelector("#publishing");
const status = form.querySelector("#publishing-status");
const saved = document.querySelector("#saved-announcements");
const choices = document.querySelector("#announcement-choices");
const levels = document.querySelector("#announcement-levels");
const warning = document.querySelector("#announcement-warning");
const repository = form.elements.repositoryUrl;
const destination = form.elements.blogDestination;
const download = document.querySelector("#homepage-download");
const url = form.elements.publicUrl;
const homepage = document.querySelector("#homepage");
const delivery = form.querySelector("#blog-delivery");

function updateWarnings() {
  const published = form.elements.publishBlog.defaultChecked;
  if (saved) saved.hidden = published;
  if (warning) {
    const findings = choices.querySelector('input[name="dreamFinding"]:checked');
    warning.hidden = published || (!findings &&
      (!choices.querySelector("[data-subscription]:checked") || !levels.querySelector("input:checked")));
  }
}

// Keep the destination draft in the browser, including any unsaved connection fields.
form.dataset.saveInPlace = "";
function showField(field, visible) {
  field.closest(".settings-row").hidden = !visible;
  field.disabled = !visible;
  if (!visible) clearFieldError(field);
}

function values() {
  const data = new FormData(form);
  data.delete("settingsToken");
  return new URLSearchParams(data).toString();
}

function updateFields() {
  showField(repository, destination.value === "SEPARATE");
  showField(form.elements.otherUrl, form.elements.homepageLink.value === "OTHER");
  const migration = form.elements.integrate;
  if (migration) {
    const switching = destination.value !== savedDestination ||
      (!repository.disabled && repository.value !== savedRepository);
    showField(migration, !switching);
    if (switching) migration.checked = false;
    showField(url, migration.checked);
  }
}

let savedDestination = destination.value;
let savedRepository = repository.value;
updateFields();
let baseline = values();
function edited() {
  updateFields();
  updateHomepage();
  status.textContent = values() !== baseline ? "Unsaved changes" : "";
}
form.addEventListener("input", edited);
form.addEventListener("reset", () => queueMicrotask(edited));
// Keep the single in-place confirmation beside the button used to save.
form.addEventListener("submit", event => event.submitter?.before(status));
form.addEventListener("canai-saved", ({ detail }) => {
  form.elements.publishBlog.defaultChecked = detail.has("publishBlog");
  savedDestination = destination.value;
  savedRepository = repository.value;
  if (detail.has("integrate")) {
    form.querySelector("#integration-choice").remove();
    form.querySelector("#standalone-help").hidden = true;
    form.querySelector("#integrated-help").hidden = false;
  }
  updateFields();
  baseline = values();
  notice.textContent = "";
  const enabled = detail.has("publishBlog");
  updateHomepage();
  delivery.hidden = !enabled;
  delivery.querySelector("p").textContent = "Refresh to check publishing status.";
  status.textContent = "Publishing settings saved.";
  updateWarnings();
});
const create = homepage.querySelector("#homepage-create");
const review = homepage.querySelector("#homepage-review");
const dialog = homepage.querySelector("#homepage-confirm");
const notice = homepage.querySelector("#homepage-status");
let busy = false;
let confirmation;

function updateHomepage() {
  const available = form.elements.publishBlog.defaultChecked && !form.elements.integrate;
  const changed = values() !== baseline;
  const reason = busy ? "Homepage setup is in progress."
    : !available ? "Enable integrated publishing and save the settings first."
    : changed && "Save publishing settings first.";
  disableFor(create, reason);
  disableFor(review, reason);
  download.hidden = changed;
  homepage.querySelector("#homepage-save").hidden = !changed;
  homepage.querySelector("#homepage-enable").hidden = available;
}

function showReview(result) {
  const { repository, branch, revision, files } = result.review;
  dialog.querySelector("#homepage-repository").textContent = repository;
  dialog.querySelector("#homepage-branch").textContent = branch;
  dialog.querySelector("#homepage-revision").textContent = revision.slice(0, 12);
  const labels = { CREATE: "Create", OVERWRITE: "Overwrite", IDENTICAL: "Identical" };
  dialog.querySelector("#homepage-files").replaceChildren(...files.map(file => {
    const item = document.createElement("li");
    const label = document.createElement("span");
    const path = document.createElement("code");
    label.textContent = labels[file.change];
    path.textContent = file.path;
    item.append(label, path);
    return item;
  }));
  notice.textContent = "";
  confirmation = result.key;
  openDialog(dialog, { focus: dialog.querySelector("#homepage-cancel"), opener: review });
}

async function setup(path, progress, key) {
  if (busy) return;
  const { finish } = beginModal(progress, path === "" ? create : review);
  busy = true;
  updateHomepage();
  notice.classList.remove("board-form-error");
  notice.textContent = progress;
  const body = new URLSearchParams(new FormData(homepage));
  if (key) body.set("confirmation", key);
  try {
    const { mutate } = await import("./restart.js");
    const response = await mutate(homepage.action + path, { method: "POST", body, localProgress: true });
    const result = response.ok ? await response.json() : await response.json().catch(() => ({}));
    if (!response.ok) {
      notice.classList.add("board-form-error");
      notice.textContent = response.status === 403 ? "Session changed. Review setup again."
        : result.message || "Setup rejected. Refresh the page and try again.";
    } else if (path === "/review") {
      finish();
      showReview(result);
    } else {
      notice.textContent = result.message;
      if (result.commitUrl) {
        const link = document.createElement("a");
        link.href = result.commitUrl;
        link.textContent = "View commit";
        notice.append(" ", link);
      }
    }
  } catch {
    notice.classList.add("board-form-error");
    notice.textContent = "Could not confirm setup. Check GitHub history before retrying.";
  } finally {
    finish();
    busy = false;
    updateHomepage();
  }
}

download.addEventListener("click", async event => {
  event.preventDefault();
  if (busy || download.hidden) return;
  busy = true;
  const { finish } = beginModal("Preparing setup files…", download);
  notice.textContent = "";
  try {
    await saveAttachment(await fetch(download.href, { cache: "no-store", redirect: "error" }));
  } catch {
    notice.classList.add("board-form-error");
    notice.textContent = "Could not download setup files. Check your connection and try again.";
  } finally {
    busy = false;
    finish();
  }
});

create.addEventListener("click", () => setup("", "Creating homepage…"));
review.addEventListener("click", () => setup("/review", "Checking the default branch…"));
dialog.querySelector("#homepage-cancel").addEventListener("click", () => dialog.close());
dialog.addEventListener("close", () => {
  if (confirmation) notice.textContent = "Replacement cancelled. No changes made.";
  confirmation = null;
});
dialog.querySelector("#homepage-overwrite").addEventListener("click", () => {
  const key = confirmation;
  confirmation = null;
  dialog.close();
  if (key) setup("/replace", "Replacing homepage and pushing to GitHub…", key);
});
choices?.addEventListener("change", updateWarnings);
levels?.addEventListener("change", updateWarnings);
updateWarnings();
