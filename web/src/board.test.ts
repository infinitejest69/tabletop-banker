import Ajv2020 from "ajv/dist/2020";
import { expect, test } from "vitest";
import schema from "../../boards/board.schema.json";
import bundled from "../../boards/saltmarsh-bay.json";
import { finished, fitted, newSet } from "./board";
import type { Board } from "./protocol";
import { scale } from "./Results";

const board = bundled as unknown as Board;

test("an edited board gets ids that are all different, and matches the schema", () => {
  const twin = { ...board.sets[0]!, name: " Slate ", streets: board.sets[0]!.streets.map((one) => ({ ...one, name: "Ёлка" })) };
  const made = finished({ ...board, name: " Home ", sets: [...board.sets, twin] });
  expect(made.name).toBe("Home");
  const ids = made.sets.map((set) => set.id).concat(...made.sets.map((set) => set.streets.map((one) => one.id)));
  expect(new Set(ids).size).toBe(ids.length);
  const validate = new Ajv2020({ allErrors: true }).compile(schema);
  validate(made);
  expect(validate.errors).toBeNull();
});

test("a new set takes a colour that is still free", () => {
  const first = newSet([]);
  expect(newSet([first]).color).not.toBe(first.color);
});

test("there is one rent for every place", () => {
  expect(fitted([25, 50], 4)).toEqual([25, 50, 0, 0]);
  expect(fitted([25, 50], 1)).toEqual([25]);
});

test("the chart has round numbers that cover every value", () => {
  expect(scale(2900)).toEqual([0, 1000, 2000, 3000]);
  expect(scale(3100)).toEqual([0, 2000, 4000]);
  expect(scale(0)).toEqual([0, 1]);
});
