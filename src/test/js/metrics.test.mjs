import assert from "node:assert/strict";
import test from "node:test";
import { setupCharts } from "../../main/resources/static/metrics-charts.js";
import {
  formatUptime, measurement, mergeHistory, position, series, summary, timeWindow
} from "../../main/resources/static/metrics-data.js";

const now = Date.UTC(2026, 11, 19, 12);
const minute = 60_000;

function sample(timestamp, fields = {}) {
  return {
    timestamp, machine: { processors: 8, cores: 3.2, usedGb: 16, totalGb: 32 },
    running: 4, leases: { occupied: 2, capacity: 3, waiting: 1 },
    tokens: { inputTokens: 1000, cachedInputTokens: 400, outputTokens: 200 }, ...fields
  };
}

test("uptime retains full days and pads units after the first", () => {
  assert.equal(formatUptime(undefined), "—");
  assert.equal(formatUptime(0), "0s");
  assert.equal(formatUptime(65), "1m 05s");
  assert.equal(formatUptime(7 * 3600), "7h 00m 00s");
  assert.equal(formatUptime(86400), "1d 00h 00m 00s");
  assert.equal(formatUptime(86 * 3600 + 27 * 60 + 5), "3d 14h 27m 05s");
});

test("current and peak readings use absolute capacity and avoid double counting cached input", () => {
  const range = timeWindow([measurement(sample(now))], now, 60);
  const { current, peak } = summary(range);
  assert.deepEqual(current, {
    processors: "8 logical cores", totalGb: "32 GB",
    cpu: "3.2 cores · 40%", memory: "16 GB · 50%",
    running: "4", leases: "2 / 3", waiting: "1",
    tokens: "1,200", uncached: "600", cached: "400", output: "200"
  });
  assert.deepEqual(peak, current);
});

test("windows expire peaks, retaining the breakdown and lease capacity at each peak", () => {
  const samples = [360, 60, 15, 5, 0].map(age =>
    measurement(sample(now - age * minute, {
      running: age, leases: { occupied: age, capacity: age + 1, waiting: 360 - age },
      machine: { processors: 8, cores: age / 60, totalGb: 32, usedGb: age / 12 },
      tokens: { inputTokens: age * 10, cachedInputTokens: age, outputTokens: 360 - age }
    })));
  for (const [minutes, age] of [[360, 60], [60, 15], [15, 5], [5, 0]]) {
    const range = timeWindow(samples, now, minutes);
    const { current, peak } = summary(range);
    assert.equal(peak.running, String(age));
    assert.equal(peak.waiting, "360");
    assert.equal(peak.leases, `${age} / ${age + 1}`);
    assert.equal(peak.uncached, String(9 * age));
    assert.equal(peak.output, String(360 - age));
    assert.equal(current.cached, "0");
    assert.equal(range.peak.cpu.cpu, age / 60);
    assert.equal(range.peak.memory.memory, age / 12);
    assert.equal(position(range, now - minutes * minute / 2), 0.5);
  }
});

test("unavailable CPU, memory and tokens leave gaps without hiding earlier peaks", () => {
  const missing = measurement(sample(now, { machine: {}, tokens: null }));
  const range = timeWindow([measurement(sample(now - 5000)), missing], now, 5);
  const { current, peak } = summary(range);
  assert.equal(current.cpu, "—");
  assert.equal(current.memory, "—");
  assert.equal(current.tokens, "—");
  assert.equal(peak.tokens, "1,200");
  const unknown = measurement(sample(now, {
    tokens: { inputTokens: 100, outputTokens: 30, cachedInputTokens: null }
  }));
  const limited = summary(timeWindow([unknown], now, 5)).current;
  assert.equal(limited.tokens, "130");
  assert.equal(limited.uncached, "—");
  assert.equal(limited.cached, "—");
  assert.equal(limited.output, "30");
  const empty = timeWindow([], now, 5);
  assert.equal(summary(empty).peak.cpu, "—");
  assert.equal(series(empty, "cpuPercent", 100).trace, "");
});

test("plots share sample positions and break lines at missing measurements or delayed ticks", () => {
  const samples = [30, 25, 20, 15, 5, 0].map(age =>
    measurement(sample(now - age * 1000, age === 20 ? { tokens: null } : {})));
  const range = timeWindow(samples, now, 5);
  const cpu = series(range, "cpuPercent", 100);
  const memory = series(range, "memoryPercent", 100);
  const tokens = series(range, "tokens", 1200);
  for (const plot of [cpu, memory, tokens]) {
    assert.match(plot.trace, /^M900\.00 /);
    assert.match(plot.trace, /L1000\.00 /);
    assert.doesNotMatch(plot.trace + plot.area, /NaN|Infinity/);
  }
  assert.equal(cpu.trace.match(/M/g).length, 2);
  assert.equal(tokens.trace.match(/M/g).length, 3);
});

test("incremental refresh drops expired samples and replaces history on restart", () => {
  const initial = mergeHistory([], { samples: [sample(1), sample(2)], size: 2 });
  const refreshed = mergeHistory(initial, { samples: [sample(3)], size: 2 });
  assert.deepEqual(refreshed.map(s => s.timestamp), [2, 3]);
  const restarted = mergeHistory(refreshed, { samples: [sample(4)], size: 1 });
  assert.deepEqual(restarted.map(s => s.timestamp), [4]);
  assert.deepEqual(mergeHistory(restarted, { samples: [], size: 0 }), []);
});

test("pointer and keyboard inspect the same timestamp across charts and survive refresh", t => {
  const inspection = {};
  globalThis.document = { getElementById: () => inspection };
  t.after(() => { delete globalThis.document; });
  function element() {
    const children = new Map();
    return {
      style: { setProperty() {} },
      setAttribute(key, value) { this[key] = value; },
      toggleAttribute(key, value) { this[key] = value; },
      addEventListener(type, listener) { this[type] = listener; },
      getBoundingClientRect: () => ({ left: 10, width: 600 }),
      querySelector(selector) {
        if (!children.has(selector)) children.set(selector, element());
        return children.get(selector);
      }
    };
  }
  const root = element();
  const charts = [element(), element(), element()];
  const ticks = Array.from({ length: 5 }, element);
  root.querySelectorAll = selector => selector === ".metrics-chart" ? charts : ticks;
  const render = setupCharts(root);
  const samples = [10, 5, 0].map(age => measurement(sample(now - age * 1000, { running: age })));
  render(timeWindow(samples, now, 5));
  root.pointerdown({ clientX: 590 });
  assert.equal(root["aria-valuenow"], 0);
  assert.match(root["aria-valuetext"], /^\d\d:\d\d:50/);
  assert.match(inspection.textContent, /10 agents/);
  assert.equal(new Set(charts.map(c => c.querySelector(".cursor").style.left)).size, 1);
  root.keydown({ key: "ArrowRight", preventDefault() {} });
  assert.match(inspection.textContent, /5 agents/);
  samples.push(measurement(sample(now + 5000)));
  render(timeWindow(samples, now + 5000, 5));
  assert.match(inspection.textContent, /5 agents/);
  root.keydown({ key: "End", preventDefault() {} });
  assert.match(inspection.textContent, /4 agents/);
  assert.match(charts[2].querySelector(".reading").textContent, /600 uncached · 400 cached/);
  render(timeWindow([], now + 6000, 5));
  assert.equal(root["aria-valuetext"], "No samples");
  assert.ok(charts.every(c => c.querySelector(".cursor").hidden));
});
