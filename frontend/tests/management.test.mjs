import test from "node:test";
import assert from "node:assert/strict";
import {
  validReason,
  canReview,
  canReadVersion,
  readerPosition,
} from "../src/management.ts";
test("require a non-blank reason, limited to 300 code points", () => {
  assert.equal(validReason("   "), false);
  assert.equal(validReason("🌙".repeat(300)), true);
  assert.equal(validReason("中".repeat(301)), false);
});
test("copyright queue includes pending claims only", () => {
  assert.ok(canReview({ reason: "版权侵权", status: "pending" }, "claims"));
  assert.ok(!canReview({ reason: "其他", status: "pending" }, "claims"));
  assert.ok(!canReview({ reason: "版权侵权", status: "remove" }, "claims"));
});
test("do not roll back seen versions or read inactive subscriptions", () => {
  const sub = { active: true, version: 3, seenVersion: 1 };
  assert.ok(canReadVersion(sub, 2));
  for (const n of [0, 1, 4]) assert.ok(!canReadVersion(sub, n));
  assert.ok(!canReadVersion({ ...sub, active: false }, 2));
});
test("bound position to available dialogue", () => {
  assert.equal(readerPosition(-1, 5), 0);
  assert.equal(readerPosition(3, 5), 3);
  assert.equal(readerPosition(5, 5), 4);
});
