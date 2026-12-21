import assert from "node:assert/strict";
import test from "node:test";

test("announcement warnings use saved publishing consent and keep destination edits", async t => {
  const status = {};
  const publishBlog = { name: "publishBlog", defaultChecked: false, checked: false };
  const includeBlogDetails = { name: "includeBlogDetails", defaultChecked: false, checked: false };
  const publicUrl = { value: "", defaultValue: "" };
  const delivery = { querySelector: () => ({}) };
  const button = Object.assign(new EventTarget(), { disabled: true });
  const dialog = Object.assign(new EventTarget(), { querySelector: () => new EventTarget() });
  const notice = {};
  const homepage = Object.assign(new EventTarget(), {
    dataset: {},
    querySelector: selector => ({
      "#homepage-create": button, "#homepage-review": button, "#homepage-confirm": dialog,
      "#homepage-enable": {}, "#homepage-status": notice
    })[selector]
  });
  const form = Object.assign(new EventTarget(), {
    elements: { publishBlog, includeBlogDetails, publicUrl }, dataset: {},
    querySelector: selector => selector === "#blog-delivery" ? delivery : status,
    querySelectorAll: () => [publishBlog, includeBlogDetails]
  });
  const saved = {};
  const warning = {};
  const draft = { checked: false };
  const finding = { checked: false };
  const choices = Object.assign(new EventTarget(), {
    querySelector: selector => selector === "input:checked" ? draft.checked : finding.checked
  });
  const level = { checked: true };
  const levels = Object.assign(new EventTarget(), {
    querySelector: () => level.checked ? level : null
  });
  globalThis.document = {
    querySelector: selector => ({
      "#publishing": form, "#homepage": homepage, "#saved-announcements": saved,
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
  form.dispatchEvent(new CustomEvent("canai-saved", {
    detail: new URLSearchParams("publishBlog=true")
  }));
  assert.equal(saved.hidden, true);
  assert.equal(warning.hidden, true);
  assert.equal(draft.checked, true);
  assert.equal(button.disabled, false);

  publishBlog.checked = false;
  form.dispatchEvent(new Event("input"));
  assert.equal(status.textContent, "Unsaved changes");
  publishBlog.checked = true;
  form.dispatchEvent(new Event("input"));
  assert.equal(status.textContent, "");
  publishBlog.checked = false;
  form.dispatchEvent(new CustomEvent("canai-saved", { detail: new URLSearchParams() }));
  assert.equal(button.disabled, true);
  assert.equal(saved.hidden, false);
  assert.equal(warning.hidden, false);
  draft.checked = false;
  choices.dispatchEvent(new Event("change"));
  assert.equal(saved.hidden, false);
  assert.equal(warning.hidden, true);
});
