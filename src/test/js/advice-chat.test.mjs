import assert from "node:assert/strict";
import test from "node:test";
import { bindAdvice } from "../../main/resources/static/advice-chat.js";

class Element {
  dataset = {};
  children = [];
  value = "";
  hidden = false;
  append(...items) { this.children.push(...items); }
  replaceChildren(...items) { this.children = items; }
  removeAttribute(name) { delete this[name]; }
  contains(item) { return this.children.includes(item); }
}

function panel(url, write) {
  const fields = Object.fromEntries([
    ".advice-history", "[data-starters]", "textarea", "[data-status]",
    "progress", "[role=alert]", "[data-reload]"
  ].map(key => [key, new Element()]));
  const explain = new Element();
  explain.textContent = "Explain this question";
  const send = new Element();
  fields["[data-starters]"].append(explain);
  const node = {
    dataset: { advice: url },
    querySelector: key => fields[key],
    querySelectorAll: key => key === "[data-ask]" ? [explain, send] : [],
    toggle(open) {
      this.open = open;
      return this.ontoggle();
    }
  };
  bindAdvice(node, write);
  return { node, fields, explain, send, input: fields.textarea, rows: fields[".advice-history"] };
}

const empty = { revision: "empty", running: false, history: [] };
const url = "/r/board/tickets/id/advice/round?question=first";

test("only sends advice fields, resumes polling on reopen and isolates questions", async () => {
  const answer = { value: "Unsaved answer" };
  globalThis.document = { createElement: () => new Element(), querySelector: () => answer };
  const firstTurn = { message: "Explain this question" };
  const pending = { revision: "1", history: [firstTurn], running: true, percent: 0, status: "Reading" };
  const done = { revision: "2", history: [{ ...firstTurn, html: "<p>Advice</p>" }], running: false };
  const requests = [];
  let snapshot = empty;
  globalThis.fetch = async path => Response.json(path === url ? snapshot : empty);
  const write = async (path, options, ai) => {
    requests.push({ path, method: options.method, data: Object.fromEntries(options.body), ai });
    return Response.json(requests.length === 1 ? pending : {
      ...done, revision: "3", history: [...done.history, { message: "Why?", error: "Unavailable" }]
    });
  };
  const first = panel(url, write);
  const second = panel(url + "2", write);
  await first.node.toggle(true);
  first.input.value = "Why?";
  await first.explain.onclick();
  assert.equal(first.fields.progress.value, 0);
  assert.match(first.fields["[data-status]"].textContent, /Reading.*0%/);
  assert.ok(first.send.disabled);
  assert.match(first.send.title, /current reply/);
  await first.node.toggle(false);
  assert.equal(requests.length, 1);
  assert.equal(first.input.value, "Why?");
  snapshot = done;
  await first.node.toggle(true);
  assert.equal(first.rows.children[1].children[1].innerHTML, "<p>Advice</p>");
  await second.node.toggle(true);
  assert.equal(second.rows.children.length, 0);
  assert.ok(!first.send.title);
  await first.send.onclick();
  assert.equal(first.rows.children[3].children[1].textContent, "Unavailable");
  assert.deepEqual(requests, ["Explain this question", "Why?"].map((message, i) => ({
    path: url, method: "POST", ai: true,
    data: { ticketToken: "", message, revision: i === 0 ? "empty" : "2" }
  })));
  assert.equal(first.input.value, "");
  assert.equal(answer.value, "Unsaved answer");
});

test("an uncertain send is never replayed and a superseded blocker disables advice", async () => {
  globalThis.fetch = async () => Response.json(empty);
  let sends = 0;
  const chat = panel(url, async () => { sends++; throw new Error("offline"); });
  await chat.node.toggle(true);
  chat.input.value = "What next?";
  await chat.send.onclick();
  assert.equal(chat.input.value, "What next?");
  assert.match(chat.fields["[role=alert]"].textContent, /unconfirmed/);
  assert.equal(chat.fields["[data-reload]"].hidden, false);
  globalThis.fetch = async () => new Response(null, { status: 410 });
  await chat.fields["[data-reload]"].onclick();
  assert.match(chat.fields["[role=alert]"].textContent, /no longer current/);
  assert.ok(chat.send.disabled);
  assert.match(chat.send.title, /no longer current/);
  await chat.send.onclick();
  assert.equal(sends, 1);
});

test("a late send acknowledgment preserves edits and refreshes only the open chat", async () => {
  globalThis.document = { createElement: () => new Element() };
  const sent = Promise.withResolvers();
  let reads = 0;
  let writes = 0;
  let snapshot = empty;
  globalThis.fetch = async () => {
    reads++;
    return Response.json(snapshot);
  };
  const chat = panel(url, () => { writes++; return sent.promise; });
  await chat.node.toggle(true);
  chat.input.value = "First";
  const pending = chat.send.onclick();
  await chat.send.onclick();
  chat.input.value = "Next";
  await chat.node.toggle(false);
  snapshot = {
    revision: "a-running", history: [{ message: "First" }],
    running: true, status: "Reviewing", percent: 10
  };
  sent.resolve(Response.json(snapshot));
  await pending;
  assert.equal(chat.input.value, "Next");
  assert.equal(writes, 1);
  assert.equal(reads, 1);
  snapshot.percent = 44;
  await chat.node.toggle(true);
  assert.equal(chat.fields.progress.value, 44);
  assert.match(chat.fields["[data-status]"].textContent, /Reviewing.*44%/);
  assert.equal(chat.input.value, "Next");
  assert.equal(chat.rows.children.length, 1);
  await chat.node.toggle(false);
});

test("an unavailable engine keeps the draft and reload never resubmits it", async () => {
  globalThis.fetch = async () => Response.json(empty);
  let sends = 0;
  const chat = panel(url, async () => {
    sends++;
    return new Response("Check your Design engine.", { status: 503 });
  });
  await chat.node.toggle(true);
  chat.input.value = "Explain this error";
  await chat.send.onclick();
  assert.match(chat.fields["[role=alert]"].textContent, /Design engine/);
  assert.equal(chat.send.disabled, true);
  await chat.fields["[data-reload]"].onclick();
  assert.equal(chat.send.disabled, false);
  assert.equal(chat.input.value, "Explain this error");
  assert.equal(sends, 1);
});
