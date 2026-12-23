import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { inspect } from "../src/story.ts";
const file = readFileSync(
  new URL("../../example.gwl", import.meta.url),
  "utf8",
);
test("preview text and count without submitting", () =>
  assert.equal(inspect(file).turns.length, 5));
for (const patch of [
  { kind: "save" },
  { cursor: -1 },
  { mode: "other" },
  { turns: [] },
  { script: "bad" },
  { source: { scene: "abc" } },
]) {
  test("reject " + JSON.stringify(patch), () =>
    assert.throws(() =>
      inspect(JSON.stringify({ ...JSON.parse(file), ...patch })),
    ),
  );
}
