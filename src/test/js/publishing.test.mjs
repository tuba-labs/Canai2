import assert from "node:assert/strict";
import test from "node:test";

test("announcement warnings use saved publishing consent and keep destination edits", async t => {
  const status = {};
  const publishBlog = { name: "publishBlog", defaultChecked: false, checked: false };
  const includeBlogDetails = { name: "includeBlogDetails", defaultChecked: false, checked: false };
  const form = Object.assign(new EventTarget(), {
    elements: { publishBlog, includeBlogDetails }, dataset: {}, querySelector: () => status
  });
  const saved = {};
  const warning = {};
  const draft = { checked: false };
  const choices = Object.assign(new EventTarget(), {
    querySelector: selector => selector === "input:checked" && draft.checked ? draft : null
  });
  globalThis.document = {
    querySelector: selector => ({
      "#publishing": form, "#saved-announcements": saved,
      "#announcement-choices": choices, "#announcement-warning": warning
    })[selector]
  };
  t.after(() => { delete globalThis.document; });
  await import("../../main/resources/static/publishing.js");
  assert.equal(saved.hidden, false);
  assert.equal(warning.hidden, true);

  draft.checked = true;
  choices.dispatchEvent(new Event("change"));
  assert.equal(warning.hidden, false);
  publishBlog.checked = true;
  form.dispatchEvent(new Event("change"));
  assert.equal(status.textContent, "Unsaved changes");
  assert.equal(warning.hidden, false);
  form.dispatchEvent(new CustomEvent("canai-saved", {
    detail: new URLSearchParams("publishBlog=true")
  }));
  assert.equal(saved.hidden, true);
  assert.equal(warning.hidden, true);
  assert.equal(draft.checked, true);

  publishBlog.checked = false;
  form.dispatchEvent(new Event("change"));
  assert.equal(status.textContent, "Unsaved changes");
  publishBlog.checked = true;
  form.dispatchEvent(new Event("change"));
  assert.equal(status.textContent, "");
  publishBlog.checked = false;
  form.dispatchEvent(new CustomEvent("canai-saved", { detail: new URLSearchParams() }));
  assert.equal(saved.hidden, false);
  assert.equal(warning.hidden, false);
  draft.checked = false;
  choices.dispatchEvent(new Event("change"));
  assert.equal(saved.hidden, false);
  assert.equal(warning.hidden, true);
});
