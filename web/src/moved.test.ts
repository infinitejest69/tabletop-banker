import { expect, test } from "vitest";
import { replaces } from "./moved";
import { phoneSecret } from "./phone";

const tag = (term: number, host = "a", id = "game") => ({ id, term, host });

test("only a later version of the same game replaces it", () => {
  expect(replaces(tag(2), tag(1))).toBe(true);
  expect(replaces(tag(1), tag(2))).toBe(false);
  expect(replaces(tag(2, "b"), tag(2, "a"))).toBe(true);
  expect(replaces(tag(2, "a"), tag(2, "b"))).toBe(false);
  expect(replaces(tag(2), tag(2))).toBe(false);
  expect(replaces(tag(9, "a", "other"), tag(1))).toBe(false);
  expect(replaces(tag(9, "a", ""), tag(1, "a", ""))).toBe(false);
});

test("a phone keeps the secret it brings from the old host", () => {
  const kept: Record<string, string> = { phone: "an-older-secret" };
  const storage = {
    getItem: (key: string) => kept[key] ?? null,
    setItem: (key: string, value: string) => void (kept[key] = value),
  };
  expect(phoneSecret("#phone=brought%20along", storage)).toBe("brought along");
  expect(phoneSecret("", storage)).toBe("brought along");
  expect(phoneSecret("#host=the-host", storage)).toBe("the-host");
  expect(phoneSecret("", storage)).toBe("brought along");
});
