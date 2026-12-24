import assert from "node:assert/strict";

// Counts application fetches. Browser transport retries are outside this fixture.
export class BrowserTransport {
  #steps = [];
  #timers = new Map();
  #sequence = 0;
  #unexpected = [];
  now = 0;
  calls = [];
  accepted = [];

  install(t) {
    t.mock.method(globalThis, "fetch", this.fetch);
    t.mock.method(globalThis, "setTimeout", this.setTimeout);
    t.mock.method(globalThis, "clearTimeout", this.clearTimeout);
    t.mock.method(Date, "now", () => this.now);
    t.after(() => this.verify());
  }

  expect(method, url, respond) {
    this.#steps.push({ method, url, respond });
  }

  defer(method, url) {
    const pending = Promise.withResolvers();
    this.expect(method, url, () => pending.promise);
    return pending;
  }

  disconnect(url) {
    this.expect("GET", url, () => { throw new TypeError("Disconnected"); });
  }

  loseAcknowledgement(url) {
    this.expect("POST", url, call => {
      this.accepted.push(call);
      return new Response(new ReadableStream({
        start(controller) { controller.error(new TypeError("Interrupted response body")); }
      }));
    });
  }

  fetch = async (url, options = {}) => {
    const call = { method: options.method ?? "GET", url: String(url) };
    this.calls.push(call);
    const next = this.#steps[0];
    if (!next || next.method !== call.method || next.url !== call.url) {
      // Production recovery may catch fetch errors. Fail at teardown as well.
      const message = `Unexpected fetch ${call.method} ${call.url}`;
      this.#unexpected.push(message);
      throw new Error(message);
    }
    this.#steps.shift();
    return next.respond(call, options);
  };

  verify() {
    assert.deepEqual(this.#unexpected, []);
    assert.equal(this.#steps.length, 0, "Unused fetch responses");
  }

  setTimeout = (callback, delay = 0, ...args) => {
    const id = ++this.#sequence;
    this.#timers.set(id, { at: this.now + delay, run: () => callback(...args) });
    return id;
  };

  clearTimeout = id => this.#timers.delete(id);

  async nextTimer() {
    const [next] = [...this.#timers].sort(([, a], [, b]) => a.at - b.at);
    assert.ok(next, "Expected a pending timer");
    const [id, timer] = next;
    this.#timers.delete(id);
    this.now = timer.at;
    await timer.run();
  }
}
