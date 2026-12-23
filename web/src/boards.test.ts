import Ajv2020 from "ajv/dist/2020";
import { expect, test } from "vitest";
import schema from "../../boards/board.schema.json";

const boards = import.meta.glob(["../../boards/*.json", "!../../boards/board.schema.json"], {
  eager: true,
  import: "default",
});
const validate = new Ajv2020({ allErrors: true }).compile(schema);

test.each(Object.entries(boards))("%s matches the schema", (_file, board) => {
  validate(board);
  expect(validate.errors).toBeNull();
});

test("there is at least one board", () => {
  expect(Object.keys(boards).length).toBeGreaterThan(0);
});
