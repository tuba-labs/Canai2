import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { runInNewContext } from "node:vm";
import { clearFieldError } from "../../main/resources/static/field-errors.js";

function openEditor(provider) {
  const script = new URL("../../main/resources/static/notification-settings.js", import.meta.url);
  // Exercise the list path here. The browser fixture exercises the segmented controls.
  provider.matches = selector => selector === "select";
  runInNewContext(readFileSync(script, "utf8").replace(/^import .*;$/gm, ""), {
    document: { querySelector: () => provider }, renderAdaptiveChoice: list => list, clearFieldError
  });
}

function group(providers, savedOnly = false) {
  return {
    dataset: { for: providers },
    hasAttribute: name => name === "data-for" ? !!providers : savedOnly
  };
}

function field(...groups) {
  return Object.assign(new EventTarget(), {
    value: "", matches: selector => selector === "select",
    closest: () => groups.find(item => item.hidden)
  });
}

test("switching providers clears access, including shared bot inputs and pending removal", () => {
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
  openEditor(provider);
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

test("saved bots replace inline credentials and only matching providers can be submitted", () => {
  const channel = group("Discord Slack other");
  const row = group();
  const address = field(channel);
  const credential = field(channel, row);
  const clear = Object.assign(field(channel, row), { type: "checkbox" });
  const bot = Object.assign(field(channel), {
    dataset: { saved: "release" }, value: "release",
    options: [{ value: "" }, { value: "release", dataset: { provider: "Discord" } },
      { value: "alerts", dataset: { provider: "Slack" } }]
  });
  const form = Object.assign(new EventTarget(), {
    querySelector: selector => ({
      "#address": address, "#credential": credential, "#credential-row": row,
      "#bot-connection": bot, "[name=clear]": clear
    })[selector],
    querySelectorAll: selector => ({
      "[data-for] input": [address, credential, clear],
      '[data-for="Matrix"] input': [],
      "[data-for], [data-saved-only]": [channel],
      "#credential-row input": [credential, clear]
    })[selector]
  });
  const provider = Object.assign(new EventTarget(), {
    value: "Discord", dataset: { saved: "Discord" }, form
  });
  openEditor(provider);
  assert.ok(!bot.disabled && credential.disabled && !address.required);
  assert.ok(!bot.options[1].disabled && bot.options[2].disabled);
  bot.value = "";
  bot.dispatchEvent(new Event("change"));
  assert.ok(!credential.disabled && credential.required);
  credential.value = "changed";
  provider.value = "Slack";
  provider.dispatchEvent(new Event("change"));
  assert.equal(credential.value, "");
  assert.ok(address.required && credential.required);
  assert.ok(bot.options[1].disabled && !bot.options[2].disabled);
  bot.value = "alerts";
  bot.dispatchEvent(new Event("change"));
  assert.ok(address.required && credential.disabled && !credential.required);
  provider.value = "Simulation";
  provider.dispatchEvent(new Event("change"));
  assert.ok(bot.disabled && !bot.value);
  provider.value = "Discord";
  provider.dispatchEvent(new Event("change"));
  assert.equal(bot.value, "release");
  assert.ok(!bot.disabled && credential.disabled);
});
