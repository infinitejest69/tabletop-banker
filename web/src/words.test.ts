import { expect, test } from "vitest";
import { phoneSecret } from "./phone";
import type { Line, Seat } from "./protocol";
import { amountIn, Words } from "./words";

const seat = (id: string, name: string): Seat => ({ id, name, mine: false, online: true, free: false, cash: 0, out: false });
const words = new Words("£", [seat("p1", "Ann"), seat("p2", "Ben")], 180, 1250);
const line = (some: Partial<Line>): Line => ({
  id: 1,
  from: { type: "player", id: "p1" },
  to: { type: "player", id: "p2" },
  amount: 1250,
  reason: "OTHER",
  property: null,
  note: "",
  after: null,
  ...some,
});

test("a payment reads from each side", () => {
  expect(words.own(line({}), "p1")).toMatchObject({ title: "Paid Ben", amount: "−£1,250", incoming: false });
  expect(words.own(line({}), "p2")).toMatchObject({ title: "From Ann", amount: "+£1,250", incoming: true });
  expect(words.own(line({ note: "Birthday" }), "p2")).toMatchObject({ title: "Birthday", detail: "From Ann" });
});

test("the bank's list names the player, and hides private amounts", () => {
  expect(words.bank(line({ to: { type: "pot" }, reason: "FEE", note: "Harbour dues", amount: null }))).toEqual({
    title: "Ann",
    detail: "Harbour dues. To the centre pot",
    amount: "Private",
  });
});

test("requests say what they are for", () => {
  expect(words.request({ type: "bank", action: { type: "collect-payday" } })).toBe("Payday, £180");
  expect(words.request({ type: "bank", action: { type: "collect-pot" } })).toBe("The centre pot, £1,250");
});

test("only whole amounts the bank accepts are read", () => {
  expect(["50", " 1,600 ", "£20", "1000000"].map(amountIn)).toEqual([50, 1600, 20, 1_000_000]);
  expect(["", "0", "-5", "1.5", "ten", "1000001", "1e5"].map(amountIn)).toEqual([0, 0, 0, 0, 0, 0, 0]);
});

test("a phone keeps its secret, and the host's screen uses the one it is given", () => {
  const kept = new Map<string, string>();
  const storage = { getItem: (key: string) => kept.get(key) ?? null, setItem: (key: string, value: string) => void kept.set(key, value) };
  const secret = phoneSecret("", storage);
  expect(secret).toMatch(/^[0-9a-f]{32}$/);
  expect(phoneSecret("", storage)).toBe(secret);
  expect(phoneSecret("#host=abc", storage)).toBe("abc");
  const refuses = { getItem: () => { throw new Error("blocked"); }, setItem: () => undefined };
  expect(phoneSecret("", refuses)).toHaveLength(32);
});
