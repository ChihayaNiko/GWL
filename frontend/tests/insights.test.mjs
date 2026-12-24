import test from "node:test";
import assert from "node:assert/strict";
import { connectWorks, series } from "../src/insights.ts";
test("retain API ranking order and scores, ignore unavailable works", () => {
  const works = [{ id: 1 }, { id: 2 }];
  assert.deepEqual(
    connectWorks(
      [
        { id: 2, score: 8 },
        { id: 3, score: 7 },
        { id: 1, score: 1 },
      ],
      works,
    ),
    [
      { id: 2, score: 8, work: works[1] },
      { id: 1, score: 1, work: works[0] },
    ],
  );
});
test("daily chart retains zero days and scales by selected metric", () => {
  assert.deepEqual(
    series([{ downloads: 0 }, { downloads: 2 }, { downloads: 4 }], "downloads"),
    { peak: 4, total: 6, heights: [0, 50, 100] },
  );
  assert.deepEqual(series([{ downloads: 0 }], "downloads"), {
    peak: 0,
    total: 0,
    heights: [0],
  });
});
