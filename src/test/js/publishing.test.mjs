import assert from "node:assert/strict";
import test from "node:test";

test("announcement warnings use saved publishing consent and keep destination edits", async t => {
  const status = {};
  const publishBlog = { name: "publishBlog", defaultChecked: false, checked: false };
  const includeBlogDetails = { name: "includeBlogDetails", defaultChecked: false, checked: false };
  const publicUrl = { value: "", defaultValue: "" };
  const field = value => ({ value, closest: () => ({}) });
  const delivery = { querySelector: () => ({}) };
  const button = Object.assign(new EventTarget(), { disabled: true, dataset: {}, removeAttribute(name) { delete this[name]; } });
  const dialog = Object.assign(new EventTarget(), { querySelector: () => new EventTarget() });
  const notice = {};
  const homepage = Object.assign(new EventTarget(), {
    dataset: {},
    querySelector: selector => ({
      "#homepage-create": button, "#homepage-review": button, "#homepage-confirm": dialog,
      "#homepage-enable": {}, "#homepage-save": {}, "#homepage-status": notice
    })[selector]
  });
  const form = Object.assign(new EventTarget(), {
    elements: { publishBlog, includeBlogDetails, publicUrl, repositoryUrl: field(""),
      blogDestination: field("SEPARATE"), homepageLink: field("DEFAULT"), otherUrl: field("") },
    dataset: {},
    querySelector: selector => selector === "#blog-delivery" ? delivery : status,
    querySelectorAll: () => [publishBlog, includeBlogDetails]
  });
  const FormData = globalThis.FormData;
  globalThis.FormData = class extends FormData {
    constructor(source) {
      super();
      for (const [name, field] of Object.entries(source.elements)) {
        if (!field.disabled && field.checked !== false) this.set(name, field.value ?? "true");
      }
    }
  };
  t.after(() => { globalThis.FormData = FormData; });
  const saved = {};
  const warning = {};
  const draft = { checked: false };
  const finding = { checked: false };
  const choices = Object.assign(new EventTarget(), {
    querySelector: selector => ({
      "[data-subscription]:checked": draft.checked || finding.checked,
      'input[name="dreamFinding"]:checked': finding.checked
    })[selector]
  });
  const level = { checked: true };
  const levels = Object.assign(new EventTarget(), {
    querySelector: () => level.checked ? level : null
  });
  globalThis.document = {
    querySelector: selector => ({
      "#publishing": form, "#homepage": homepage, "#homepage-download": new EventTarget(),
      "#saved-announcements": saved,
      "#announcement-choices": choices, "#announcement-warning": warning, "#announcement-levels": levels
    })[selector]
  };
  t.after(() => { delete globalThis.document; });
  await import("../../main/resources/static/publishing.js");
  assert.equal(saved.hidden, false);
  assert.equal(warning.hidden, true);

  draft.checked = true;
  choices.dispatchEvent(new Event("change"));
  assert.equal(warning.hidden, false);
  level.checked = false;
  levels.dispatchEvent(new Event("change"));
  assert.equal(warning.hidden, true);
  finding.checked = true;
  choices.dispatchEvent(new Event("change"));
  assert.equal(warning.hidden, false);
  finding.checked = false;
  level.checked = true;
  levels.dispatchEvent(new Event("change"));
  assert.equal(warning.hidden, false);
  publishBlog.checked = true;
  form.dispatchEvent(new Event("input"));
  assert.equal(status.textContent, "Unsaved changes");
  assert.equal(warning.hidden, false);
  const top = { before(message) { this.message = message; } };
  form.dispatchEvent(Object.assign(new Event("submit"), { submitter: top }));
  form.dispatchEvent(new CustomEvent("canai-saved", {
    detail: new URLSearchParams("publishBlog=true")
  }));
  assert.equal(top.message, status);
  assert.equal(top.message.textContent, "Publishing settings saved.");
  assert.equal(saved.hidden, true);
  assert.equal(warning.hidden, true);
  assert.equal(draft.checked, true);
  assert.equal(button.disabled, false);
  assert.ok(!button.title);

  publishBlog.checked = false;
  form.dispatchEvent(new Event("input"));
  assert.match(button.title, /Save publishing settings/);
  assert.equal(status.textContent, "Unsaved changes");
  publishBlog.checked = true;
  form.dispatchEvent(new Event("input"));
  assert.equal(status.textContent, "");
  publishBlog.checked = false;
  form.dispatchEvent(new CustomEvent("canai-saved", { detail: new URLSearchParams() }));
  assert.equal(button.disabled, true);
  assert.match(button.title, /Enable integrated publishing/);
  assert.equal(saved.hidden, false);
  assert.equal(warning.hidden, false);
  draft.checked = false;
  choices.dispatchEvent(new Event("change"));
  assert.equal(saved.hidden, false);
  assert.equal(warning.hidden, true);
});
