import assert from "node:assert/strict";
import test from "node:test";

function group(providers, savedOnly = false) {
  return {
    dataset: { for: providers },
    hasAttribute: name => name === "data-for" ? !!providers : savedOnly
  };
}

function field(...groups) {
  return Object.assign(new EventTarget(), {
    value: "", removeAttribute() {},
    closest: () => groups.find(item => item.hidden)
  });
}

test("switching providers clears access, including shared bot inputs and pending removal", async t => {
  const room = group("Matrix");
  const channel = group("Discord Slack other");
  const saved = group(null, true);
  const matrix = Array.from({ length: 4 }, () => field(room));
  const policy = Object.assign(field(room), {type: "checkbox", name: "trustAllDevices"});
  const address = field(channel);
  const credential = field(channel);
  const clear = Object.assign(field(channel, saved), { type: "checkbox" });
  const inputs = [...matrix, policy, address, credential, clear];
  const form = Object.assign(new EventTarget(), {
    querySelector: selector => ({ "#address": address, "#credential": credential })[selector],
    querySelectorAll: selector => ({
      "[data-for] input": inputs,
      '[data-for="Matrix"] input': [...matrix, policy],
      "[data-for], [data-saved-only]": [room, channel, saved]
    })[selector]
  });
  const provider = Object.assign(new EventTarget(), {
    value: "Slack", dataset: { saved: "Slack" }, form
  });
  globalThis.document = { querySelector: () => provider };
  t.after(() => { delete globalThis.document; });
  await import("../../main/resources/static/notification-settings.js");
  function select(value) {
    provider.value = value;
    provider.dispatchEvent(new Event("change"));
  }

  assert.ok(!clear.disabled && !address.required && !credential.required);
  address.value = "C123";
  credential.value = "unsaved";
  clear.checked = true;
  select("Discord");
  assert.ok(clear.disabled && !clear.checked);
  assert.ok(address.required && credential.required);
  assert.equal(address.value, "");
  assert.equal(credential.value, "");
  credential.value = "replacement";
  select("Matrix");
  assert.ok(address.disabled && credential.disabled && clear.disabled);
  assert.equal(credential.value, "");
  assert.ok(matrix.every(input => !input.disabled && input.required));
  provider.dataset.saved = "Matrix";
  policy.checked = true;
  policy.dispatchEvent(new Event("input"));
  matrix[0].dispatchEvent(new Event("input"));
  assert.ok(matrix.every(input => !input.required));
  provider.dataset.saved = "Slack";
  for (const input of matrix) input.value = "private";
  select("Simulation");
  assert.ok(inputs.every(input => input.disabled && !input.value));
  select("Slack");
  assert.ok(!address.disabled && !credential.disabled && !credential.required);
  assert.ok(matrix.every(input => input.disabled && !input.required));
});
