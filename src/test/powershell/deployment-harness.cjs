// Offline process behind the real Codex adapter. One exec per disposable workspace.
const assert = require("node:assert/strict");
const { existsSync, readFileSync, writeFileSync } = require("node:fs");
const { setTimeout: delay } = require("node:timers/promises");

async function call(endpoint, name, args) {
  const response = await fetch(endpoint, {
    method: "POST",
    headers: {
      Authorization: "Bearer " + process.env.CANAI_MCP_TOKEN,
      Accept: "application/json, text/event-stream",
      "Content-Type": "application/json"
    },
    body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/call",
      params: { name, arguments: args } })
  });
  assert.equal(response.status, 200);
  const body = await response.text();
  return JSON.parse(body.match(/^data:\s*(.*)$/m)?.[1] ?? body).result;
}

async function execute() {
  assert.equal(readFileSync(0, "utf8"), "Offline handover");
  const endpoint = process.argv.join(" ").match(/url='([^']+)'/)[1];
  const grant = await call(endpoint, "acquire_resource_lease", { reason: "fixture" });
  const { granted, leaseId } = grant.structuredContent;
  assert.equal(granted, true);
  writeFileSync("blocked", String(process.pid), { flag: "wx" });
  while (!existsSync("finish")) await delay(100);
  const read = await call(endpoint, "list_categories", { revision: "b".repeat(40) });
  assert.match(read.content[0].text, /REVISION_UNAVAILABLE/);
  const release = await call(endpoint, "release_resource_lease", { leaseId });
  assert.equal(release.structuredContent.released, true);
  console.log(JSON.stringify({ type: "turn.completed",
    usage: { input_tokens: 9, cached_input_tokens: 4, output_tokens: 2 } }));
  writeFileSync(process.argv[process.argv.indexOf("--output-last-message") + 1], String(process.pid));
}

execute().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
