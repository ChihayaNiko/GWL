import { test } from "node:test";
import assert from "node:assert/strict";
import { tagsText, threads } from "../src/community.ts";
test("normalize separators and spaces", () =>
  assert.equal(tagsText(" 星海， 剧情 , 灯塔 "), "星海,剧情,灯塔"));
test("reject too many tags and long tags", () => {
  assert.throws(() => tagsText("1,2,3,4,5,6,7"));
  assert.throws(() => tagsText("A".repeat(17)));
});
test("group replies under the right top-level comment in chronological order", () => {
  const list = [
    { id: 1, parentId: null },
    { id: 2, parentId: null },
    { id: 3, parentId: 1 },
    { id: 4, parentId: 1 },
  ];
  assert.deepEqual(threads(list), [[list[0], list[2], list[3]], [list[1]]]);
});
