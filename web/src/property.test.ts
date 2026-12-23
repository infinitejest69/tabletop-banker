import { expect, test } from "vitest";
import board from "../../boards/saltmarsh-bay.json";
import { groups, payOffCost, rentFor } from "./property";
import type { Board, Holdings } from "./protocol";

const all = groups(board as Board);
const find = (id: string) => {
  for (const group of all) for (const property of group.properties) if (property.id === id) return property;
  throw new Error(id);
};
const ann = (level = 0, mortgaged = false) => ({ owner: "p1", level, mortgaged });
const rent = (id: string, holdings: Holdings, dice = 0, card = false) => rentFor(find(id), holdings, 2, dice, card);

// The same amounts as PaymentTest.kt, so the screens and the host agree.
test("street rent follows the set and what is built", () => {
  expect(rent("pebble-row", {})).toBe(0);
  expect(rent("pebble-row", { "pebble-row": ann() })).toBe(4);
  expect(rent("pebble-row", { "pebble-row": ann(), "netmender-lane": ann() })).toBe(8);
  expect(rent("pebble-row", { "pebble-row": ann(5), "netmender-lane": ann(5) })).toBe(180);
  expect(rent("pebble-row", { "pebble-row": ann(0, true) })).toBe(0);
});

test("transport and utility rent follows how many are owned", () => {
  const one: Holdings = { "north-ferry": ann(), "tidal-power": ann() };
  expect([rent("north-ferry", one), rent("north-ferry", one, 0, true)]).toEqual([30, 60]);
  expect([rent("tidal-power", one, 7), rent("tidal-power", one, 7, true)]).toEqual([35, 77]);
  const two: Holdings = { ...one, "hill-tramway": ann(), "bay-broadband": ann() };
  expect([rent("north-ferry", two), rent("tidal-power", two, 7)]).toEqual([65, 77]);
});

test("paying off a mortgage costs 10% more, rounded up", () => {
  expect(payOffCost(find("pebble-row"))).toBe(30);
});

test("text on a set's colour can be read", () => {
  for (const group of all) expect(["#000", "#fff"]).toContain(group.ink);
});
