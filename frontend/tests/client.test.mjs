import test from "node:test";
import assert from "node:assert/strict";
import { gzipSync } from "node:zlib";
import { readFileSync } from "node:fs";
import { readStoryFile, inspect } from "../src/story.ts";
const raw = readFileSync(new URL("../../example.gwl", import.meta.url), "utf8");
const file = data => new File([data], "sample.gwl");
test("read plain and gzip v1 story without changing content", async () => {
  for (const data of [raw, gzipSync(raw)]) assert.equal(await readStoryFile(file(data)),raw);
});
test("bounded decompression and invalid payloads",async()=>{
  for (const bad of [gzipSync("x".repeat(1048577)),gzipSync(raw).slice(0,-1),new Uint8Array([255]),new Uint8Array(4194305)])
    await assert.rejects(readStoryFile(file(bad)));
  const save=await readStoryFile(file(gzipSync(raw.replace('"story"','"save"'))));
  assert.throws(()=>inspect(save));
});
