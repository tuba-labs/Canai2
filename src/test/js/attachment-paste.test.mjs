import assert from "node:assert/strict";
import test from "node:test";
import { onFilePaste } from "../../main/resources/static/attachment-paste.js";

function editor() {
  const form = { addEventListener(type, listener) { this[type] = listener; } };
  const field = { form, matches: () => true, closest: () => null };
  const uploads = [];
  onFilePaste(form, (files, target) => {
    assert.equal(target, field);
    uploads.push(...files);
  });
  function paste(clipboardData) {
    let prevented = false;
    form.paste({ target: field, clipboardData, preventDefault() { prevented = true; } });
    return prevented;
  }
  return { field, uploads, paste };
}

const image = new File(["pixels"], "image.png", { type: "image/png" });
const note = new File(["notes"], "notes.txt");
const item = file => ({ kind: "file", getAsFile: () => file });

test("pasting multiple files keeps their order without duplicating clipboard items", () => {
  const { paste, uploads } = editor();
  assert.equal(paste({ files: [image, note], items: [item(image), item(note)] }), true);
  assert.deepEqual(uploads, [image, note]);
});

test("accepts clipboard images exposed only as items and skips unreadable items", () => {
  const { paste, uploads } = editor();
  assert.equal(paste({ files: [], items: [{ kind: "string" }, item(null), item(image)] }), true);
  assert.deepEqual(uploads, [image]);
});

test("leaves text, missing data and non-editable targets alone", () => {
  const { field, paste, uploads } = editor();
  assert.equal(paste(null), false);
  assert.equal(paste({ files: [], items: [{ kind: "string" }, item(null)] }), false);
  field.closest = () => field;
  assert.equal(paste({ files: [image] }), false);
  field.closest = () => null;
  field.matches = () => false;
  assert.equal(paste({ files: [image] }), false);
  assert.deepEqual(uploads, []);
});
