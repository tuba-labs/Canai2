import assert from "node:assert/strict";
import test from "node:test";
import { contextFooter, latestContext } from "../../main/resources/static/investigation-context.js";

globalThis.document = {
  createElement(tag) {
    return { tag, dataset: {}, children: [], classList: { add() {} },
      append(...items) { this.children.push(...items); } };
  }
};

const usage = (tokens, estimated = false) => ({ tokens, capacity: 10000, estimated });
const answer = { status: "COMPLETED", kind: "CHAT", context: usage(9200) };
const compacted = { status: "COMPLETED", kind: "COMPACT", beforeContext: answer.context };
const label = footer => footer.children[0].children[0].textContent;

test("thresholds use the exact ratio and the indicator includes a keyboard disclosure", () => {
  for (const [tokens, tone] of [[6999, "normal"], [7000, "amber"], [8999, "amber"], [9000, "warning"]]) {
    const footer = contextFooter({ ...answer, context: usage(tokens) });
    assert.equal(footer.dataset.tone, tone);
    assert.equal(footer.children[0].tag, "details");
    assert.equal(footer.children[0].children[0].tag, "summary");
    assert.match(footer.children[0].children.at(-1).textContent,
      /instructions, conversation history, repository content and tool results/);
    assert.equal(footer.children.some(item => /compacting context/.test(item.textContent)), tokens >= 9000);
  }
  const context = { tokens: 84200, capacity: 258400, estimated: true };
  assert.equal(label(contextFooter({ ...answer, context })), "Context 84,200 / 258,400 tokens · ~33% used");
});

test("missing telemetry never substitutes an earlier context or an invalid percentage", () => {
  for (const context of [null, {}, usage(-1), usage(10001), { tokens: 20, capacity: 0 }]) {
    assert.equal(label(contextFooter({ ...answer, context })), "Context usage unavailable");
  }
  assert.equal(label(contextFooter(compacted)), "Context compacted · New usage unavailable");
  assert.equal(label(contextFooter({ ...compacted, context: usage(1900, true) })),
    "Context compacted · 92% → ~19% used");
});

test("only the latest completed context gets the action across forks and failed operations", () => {
  const history = [answer, compacted, { kind: "SINGLE", status: "COMPLETED" },
    { kind: "COMPACT", status: "FAILED" }];
  assert.equal(latestContext(history), compacted);
  const action = () => {};
  const buttons = [answer, compacted].flatMap(turn =>
    contextFooter(turn, latestContext(history) === turn ? action : null).children)
    .filter(item => item.tag === "button");
  assert.equal(buttons.length, 1);
  assert.equal(buttons[0].textContent, "Compact context");
  assert.equal(buttons[0].onclick, action);
});
