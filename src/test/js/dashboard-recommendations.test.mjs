import assert from "node:assert/strict";
import test from "node:test";
import { comparison } from "../../main/resources/static/dashboard-recommendations.js";

test("only comparable decisions contribute to the rates", () => {
  assert.deepEqual(comparison({agreed: 3, disagreed: 1, skipped: 2, alternatives: 1}),
      {comparable: 4, approval: "75%", disagreement: "25%"});
  assert.deepEqual(comparison({agreed: 1, disagreed: 2}),
      {comparable: 3, approval: "33.3%", disagreement: "66.7%"});
});

test("no comparisons, zero approvals and rare approvals are distinct", () => {
  assert.deepEqual(comparison({agreed: 0, disagreed: 0, skipped: 2}),
      {comparable: 0, approval: null, disagreement: null});
  assert.deepEqual(comparison({agreed: 0, disagreed: 1}),
      {comparable: 1, approval: "0%", disagreement: "100%"});
  assert.deepEqual(comparison({agreed: 1, disagreed: 9999}),
      {comparable: 10000, approval: "<0.1%", disagreement: ">99.9%"});
});
