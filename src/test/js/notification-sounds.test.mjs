import assert from "node:assert/strict";
import test from "node:test";
import { notificationSounds } from "../../main/resources/static/notification-sounds.js";
import { boardPreferences } from "../../main/resources/static/sound-preferences.js";
import { boardNotifications, conversationNotifications } from "../../main/resources/static/notification-events.js";

const answer = "investigation_answer";
const input = "ticket_goes_need_input";
const manual = "ticket_goes_manual_test";
const deploy = "deploy_now";
const event = ["board", answer, "chat", "turn"];
const history = "canai.sounds.history";

function profile() {
  const values = new Map();
  const listeners = [];
  const played = [];
  const storage = {
    getItem: key => values.get(key) ?? null,
    setItem(key, value) {
      values.set(key, value);
      for (const listener of listeners) listener({ key });
    }
  };
  let tail = Promise.resolve();
  const locks = {
    request(name, callback) {
      assert.equal(name, history);
      const result = tail.then(callback);
      tail = result.catch(() => {});
      return result;
    }
  };
  function tab({ play = async type => played.push(type), prepare = async () => {},
      navigator = { locks }, localStorage = storage } = {}) {
    const browser = {
      localStorage, navigator, AudioContext: class {}, hidden: true,
      addEventListener(name, listener) {
        if (name === "storage") listeners.push(listener);
      }
    };
    const ui = {};
    const sounds = notificationSounds(browser, { prepare, play }, (current, message, disabled) => {
      Object.assign(ui, { current, message, disabled });
    });
    return { ...sounds, ui };
  }
  async function enable() {
    await tab().change("enabled", true);
    played.length = 0;
  }
  return { tab, enable, played, storage, values, records: () => JSON.parse(values.get(history) ?? "[]") };
}

test("ten background tabs hold the lock through playback, including a delayed board refresh", async () => {
  const { tab, enable, played, records, values } = profile();
  await enable();
  const seen = "canai.board.board.investigations.chat.seen";
  values.set(seen, "old");
  const started = Promise.withResolvers();
  const complete = Promise.withResolvers();
  const deliveries = [];
  const play = async type => {
    played.push(type);
    started.resolve();
    await complete.promise;
  };
  const tabs = Array.from({ length: 10 }, () => {
    const { notify } = tab({ play });
    return (...args) => deliveries.push(notify(...args));
  });
  const board = answers => ({
    dataset: { boardId: "board" },
    querySelector: selector => selector === ".lanes",
    querySelectorAll: selector => selector === "[data-chat]" ? [{ dataset: { chat: "chat", answers } }] : []
  });
  const refresh = boardNotifications(board(""), tabs.pop());
  for (const notify of tabs) {
    const update = conversationNotifications("board", "chat", notify);
    update({ history: [] });
    update({ history: [{ kind: "CHAT", status: "COMPLETED", id: "turn", answer: "Hi" }] });
  }
  await started.promise;
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(played, [answer]);
  assert.ok(!records().some(entry => entry.played));
  complete.resolve();
  await Promise.all(deliveries);
  refresh(board("turn"));
  await Promise.all(deliveries);
  assert.equal(deliveries.length, 10);
  assert.deepEqual(played, [answer]);
  assert.deepEqual(records(), [{ id: JSON.stringify(event), played: true }]);
  assert.equal(values.get(seen), "old");
});

test("off by default, enable previews locally, changes sync and survive reloads", async () => {
  const { tab, played, records } = profile();
  const first = tab();
  const other = tab();
  assert.equal(other.ui.current.enabled, false);
  await first.notify(...event);
  assert.deepEqual(played, []);
  await first.change("enabled", true);
  assert.deepEqual(played, [answer]);
  assert.deepEqual(records(), []);
  assert.equal(other.ui.current.enabled, true);
  for (const type of [answer, input, manual, deploy]) {
    await other.change(type, false);
    assert.equal(first.ui.current[type], false);
    await tab().notify("board", type, "item", "id");
    assert.equal(records().length, 0);
    await first.change(type, true);
  }
  const next = tab();
  const batch = [input, manual, answer].map(type => next.notify("board", type, "item", "id"));
  await Promise.all(batch);
  assert.deepEqual(played, [answer, input, manual, answer]);
  await other.change("enabled", false);
  assert.equal(next.ui.current.enabled, false);
  assert.equal(tab().ui.current.enabled, false);
});

test("board overrides preserve event identities and respect both browser and board mutes", async () => {
  const { tab, enable, played, storage, records } = profile();
  const prefix = boardPreferences("board");
  storage.setItem(prefix + deploy, input);
  const first = tab();
  const second = tab();
  const completion = ["board", deploy, "deployment", "id"];
  await first.notify(...completion);
  assert.deepEqual(played, []);
  await enable();
  await Promise.all([first.notify(...completion), second.notify(...completion)]);
  await tab().notify("other", deploy, "deployment", "id");
  assert.deepEqual(played, [input, deploy]);
  assert.equal(records()[0].id, JSON.stringify(completion));
  await second.change(deploy, false);
  await first.notify("board", deploy, "deployment", "another");
  storage.setItem(prefix + input, "off");
  await second.notify("board", input, "ticket", "1");
  storage.setItem(prefix + "muted", "true");
  await first.notify(...event);
  await second.notify("board", manual, "ticket", "2");
  assert.deepEqual(played, [input, deploy]);
  assert.equal(first.ui.current.enabled, true);
  storage.setItem(prefix + "muted", "false");
  const custom = { name: "chime.mp3", audio: "AQI=" };
  storage.setItem(prefix + answer, JSON.stringify(custom));
  await tab().notify(...event);
  await first.notify("other", answer, "chat", "turn");
  assert.deepEqual(played, [input, deploy, custom, answer]);
});

test("muting or replacing a board clip during preparation leaves the old sound unplayed", async () => {
  const { tab, enable, played, storage, records } = profile();
  await enable();
  const key = boardPreferences("board") + answer;
  for (const replacement of ["off", manual, JSON.stringify({ name: "new", audio: "Ag==" })]) {
    storage.setItem(key, JSON.stringify({ name: "old", audio: "AQ==" }));
    const first = tab({ prepare: async () => storage.setItem(key, replacement) });
    await first.notify(...event);
  }
  assert.deepEqual(played, []);
  assert.deepEqual(records(), []);
});

test("a delayed board delivery in a restricted tab skips audio setup", async () => {
  const { tab, enable, played } = profile();
  await enable();
  await tab().notify(...event);
  let attempted = false;
  const late = tab({ prepare: async () => { attempted = true; throw new Error("blocked"); } });
  await late.notify(...event);
  assert.equal(attempted, false);
  assert.equal(late.ui.message, "");
  assert.deepEqual(played, [answer]);
});

test("an autoplay prompt cannot stall a permitted tab or report a missed sound", async () => {
  const { tab, enable, played, records } = profile();
  await enable();
  const resume = Promise.withResolvers();
  const restricted = tab({ prepare: () => resume.promise });
  const waiting = restricted.notify(...event);
  await tab().notify(...event);
  assert.deepEqual(played, [answer]);
  resume.reject(new Error("blocked"));
  await waiting;
  assert.equal(restricted.ui.message, "");
  assert.deepEqual(records(), [{ id: JSON.stringify(event), played: true }]);
});

test("preview can recover from a blocked enable without consuming any event", async () => {
  const { tab, played, records } = profile();
  let permitted = false;
  const first = tab({ prepare: async () => {
    if (!permitted) throw new Error("blocked");
  } });
  await first.change("enabled", true);
  assert.match(first.ui.message, /Preview/);
  assert.deepEqual(played, []);
  permitted = true;
  await first.preview(manual);
  assert.equal(first.ui.message, "");
  assert.deepEqual(played, [manual]);
  assert.deepEqual(records(), []);
  await first.notify(...event);
  assert.deepEqual(played, [manual, answer]);
});

test("recheck eligibility when the lock arrives", async () => {
  const { tab, played, enable } = profile();
  await enable();
  const finished = Promise.withResolvers();
  const first = tab({ play: () => finished.promise });
  const second = tab();
  const one = first.notify(...event);
  const two = second.notify("board", manual, "CA-1", "2");
  await new Promise(resolve => setImmediate(resolve));
  second.change(manual, false);
  finished.resolve();
  await Promise.all([one, two]);
  assert.deepEqual(played, []);
});

test("failed or blocked playback leaves the event available to another tab", async () => {
  const { tab, enable, records, played } = profile();
  await enable();
  const reject = async () => { throw new Error("blocked"); };
  for (const failed of [tab({ prepare: reject }), tab({ play: reject })]) {
    await failed.notify(...event);
    assert.match(failed.ui.message, /audio/);
    assert.deepEqual(records(), []);
  }
  await Promise.all([tab({ play: reject }).notify(...event), tab().notify(...event)]);
  assert.deepEqual(played, [answer]);
  assert.equal(records().length, 1);
});

test("missing locks, denied requests or storage failures never bypass coordination", async () => {
  const { tab, enable, played, storage } = profile();
  await enable();
  const fail = () => { throw new Error("denied"); };
  for (const failed of [tab({ navigator: {} }), tab({ navigator: { locks: { request: fail } } }),
      tab({ localStorage: { getItem: fail } }), tab({ localStorage: { ...storage, setItem: fail } })]) {
    await failed.notify(...event);
    assert.equal(failed.ui.disabled, true);
    assert.match(failed.ui.message, /unavailable/);
  }
  assert.deepEqual(played, []);
});

test("corrupt history stays intact and prevents uncoordinated playback", async () => {
  const { tab, enable, played, values } = profile();
  await enable();
  for (const damaged of ["invalid", "{}", "[{}]"]) {
    values.set(history, damaged);
    const { notify, ui } = tab();
    await notify(...event);
    assert.equal(ui.disabled, true);
    assert.equal(values.get(history), damaged);
  }
  assert.deepEqual(played, []);
});

test("a history write failure after playback cannot cause a second sound", async () => {
  const { tab, enable, played, records, storage } = profile();
  await enable();
  const first = tab({ localStorage: { ...storage, setItem(key, value) {
    if (JSON.parse(value)[0].played) throw new Error("quota");
    storage.setItem(key, value);
  } } });
  await first.notify(...event);
  await tab().notify(...event);
  assert.deepEqual(played, [answer]);
  assert.equal(first.ui.disabled, true);
  assert.ok(!records().some(entry => entry.played));
});

test("history distinguishes boards, chats and turns, retains only the latest 512 entries", async () => {
  const { tab, enable, played, records, values } = profile();
  await enable();
  values.set(history, JSON.stringify(Array.from({ length: 512 },
    (_, id) => ({ id: String(id), played: true }))));
  const { notify } = tab();
  await notify(...event);
  await notify("other", answer, "chat", "turn");
  await notify("board", answer, "other", "turn");
  await notify("board", answer, "chat", "other");
  await notify(...event);
  assert.equal(played.length, 4);
  assert.equal(records().length, 512);
  assert.equal(records()[0].id, "4");
});
