import test from "node:test";
import assert from "node:assert/strict";
import { mergeLine, validMessage } from "../src/danmaku.ts";
const item = (seq, line = 0) => ({
  seq,
  id: String(seq),
  line,
  text: "重逢",
  user: 1,
  nickname: "陌生人",
});
test("history, live events and send receipts converge without reviving removed messages", () => {
  const live = [item(3), item(2), item(5, 1)];
  const merged = mergeLine(0, live, [item(1), item(3)], new Set(["2"]));
  assert.deepEqual(merged, [item(1), item(3)]);
  assert.deepEqual(mergeLine(1, merged, live, new Set()), [item(5, 1)]);
});
test("retain only the most recent 100 messages", () => {
  const history = Array.from({ length: 130 }, (_, n) => item(n));
  assert.deepEqual(mergeLine(0, history, [], new Set()), history.slice(-100));
});
test("message length counts unicode characters and excludes unsafe content", () => {
  assert.equal(validMessage("🌙".repeat(80)), true);
  for (const text of [
    "🌙".repeat(81),
    "  ",
    "<img>",
    "a\nb",
    "https://example.com",
    "data:text",
  ])
    assert.equal(validMessage(text), false);
});
