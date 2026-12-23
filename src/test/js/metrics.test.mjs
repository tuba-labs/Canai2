import assert from "node:assert/strict";
import test from "node:test";
import { coverage, intervals, readings } from "../../main/resources/static/metrics-data.js";

const hour = 3_600_000;
const zero = {samples: 1, input: 0, output: 0, cached: 0, knownCache: 1};
const partial = {samples: 2, input: 1000, output: 100, cached: 400, knownCache: 1};

test("intervals clip UTC boundaries and preserve measured zeros, gaps and missing reports", () => {
  const trend = {0: partial, [2 * hour]: zero, [3 * hour]: {samples: 0, missingTokens: 1}};
  const bars = intervals({from: 60000, to: 3 * hour + 60000, tokens: {trend, intervalMs: hour}});
  assert.deepEqual(bars.map(bar => bar.total), [1100, null, 0, null]);
  assert.match(bars[0].label, /00:01:00 .*01:00:00 UTC/);
  assert.match(bars[0].label, /Cached input 400 .partial./);
  assert.match(bars[1].label, /No measurements/);
  assert.match(bars[2].label, /Total tokens 0/);
  assert.match(bars[3].label, /03:01:00 UTC.*\nNo measurements .*Missing reports/);
});

test("unknown cache and missing reports do not become measured zeros", () => {
  assert.equal(readings({...zero, knownCache: 0})["Cached input"], "Unavailable");
  assert.equal(readings({...zero, samples: 0, knownCache: 0}).Input, "Unavailable");
  assert.match(coverage({started: 10, totals: {samples: 0}}, 11), /No token measurements/);
  assert.match(coverage({started: 10, totals: zero}, 9), /Partial history/);
  assert.match(coverage({started: null, incomplete: true, totals: {}}, 1), /unavailable/);
  assert.match(coverage({started: 10, totals: {...partial, missingTokens: 1}}, 11),
      /Partial history .*1 attempt without token measurements/);
});
