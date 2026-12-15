// Відлік до початку на сайті (site/js/live.js): «за 42:15», «за 5 год 12 хв», «почалось».
import { test } from "node:test";
import assert from "node:assert/strict";

globalThis.matchMedia = () => ({ matches: false });
const { until } = await import("../site/js/live.js");

test("until", () => {
  const t = Date.UTC(2026, 11, 15, 18), at = (ms) => new Date(t + ms).toISOString();
  assert.equal(until(at(42 * 6e4 + 15e3), t), "за 42:15");
  assert.equal(until(at(5 * 36e5 + 12 * 6e4), t), "за 5 год 12 хв");
  assert.equal(until(at(-30 * 6e4), t), "почалось");
  assert.equal(until(at(-3 * 36e5), t), "");
  assert.equal(until(at(2 * 864e5), t), "");
  const week = 7 * 864e5;
  assert.equal(until(at(2 * 864e5 + 36e5), t, week), "за 2 дні");
  assert.equal(until(at(5 * 864e5), t, week), "за 5 днів");
  assert.equal(until(at(864e5 + 6e4), t, week), "за 1 день");
  assert.equal(until(at(4 * 36e5), t, 3 * 36e5), "");
  assert.equal(until("not a date", t), "");
});
