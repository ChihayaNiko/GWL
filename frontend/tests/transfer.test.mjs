import test from "node:test";
import assert from "node:assert/strict";
import { submissionKey, markDownload } from "../src/transfer.ts";

test("retries reuse a key while form edits and new submissions get fresh keys", () => {
  const key = submissionKey();
  const initial = key({ file: "original" });
  assert.equal(key({ file: "original" }), initial);
  assert.notEqual(key({ file: "edited" }), initial);
  assert.notEqual(submissionKey()({ file: "original" }), initial);
});

test("each download click retains the selected version with a distinct requestId", () => {
  const currentTarget = { href: "http://127.0.0.1:8766/download/1?version=4" };
  const click = () => {
    markDownload({ currentTarget });
    const query = new URL(currentTarget.href).searchParams;
    assert.equal(query.get("version"), "4");
    assert.equal(query.getAll("requestId").length, 1);
    return query.get("requestId");
  };
  assert.notEqual(click(), click());
});
