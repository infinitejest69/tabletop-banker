import { expect, test } from "vitest";
import board from "../../boards/saltmarsh-bay.json";
import { phoneSecret } from "./phone";
import type { Board, Line, Seat } from "./protocol";
import { amountIn, Words } from "./words";

const seat = (id: string, name: string): Seat => ({
  id,
  name,
  mine: false,
  online: true,
  free: false,
  cash: 0,
  releaseCards: 0,
  out: false,
  canKeep: false,
  keeps: false,
});
const settings = { startingCash: 1600, payday: 180, centrePot: true, automaticBank: false, privateBalances: false, minutes: null };
const words = new Words(board as Board, { seats: [seat("p1", "Ann"), seat("p2", "Ben")], settings, pot: 1250 });
const line = (some: Partial<Line>): Line => ({
  id: 1,
  from: { type: "player", id: "p1" },
  to: { type: "player", id: "p2" },
  amount: 1250,
  reason: "OTHER",
  property: null,
  note: "",
  after: null,
  entry: 1,
  undo: "POSSIBLE",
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
  expect(
    words.request({ type: "bank", action: { type: "set-level", streets: ["pebble-row", "netmender-lane"], level: 5 } }),
  ).toBe("Hotel on Pebble Row, Netmender Lane");
  const trade = { type: "trade", with: "p2", give: { cash: 50, properties: ["pebble-row"], releaseCards: 1 } } as const;
  expect(
    words.request({
      ...trade,
      give: { ...trade.give, properties: ["pebble-row"] },
      get: { cash: 0, properties: [], releaseCards: 0 },
    }),
  ).toBe("Pebble Row, £50 and 1 release card for nothing");
  const rent = { type: "money", from: "p1", amount: 8, reason: "RENT", property: "pebble-row", note: "" } as const;
  expect(words.request(rent)).toBe("£8 rent for Pebble Row");
});

test("only whole amounts the bank accepts are read", () => {
  expect(["50", " 1,600 ", "£20", "1000000"].map(amountIn)).toEqual([50, 1600, 20, 1_000_000]);
  expect(["", "0", "-5", "1.5", "ten", "1000001", "1e5"].map(amountIn)).toEqual([0, 0, 0, 0, 0, 0, 0]);
});

test("a phone keeps its secret, and the host's screen uses the one it is given", () => {
  const kept = new Map<string, string>();
  const storage = {
    getItem: (key: string) => kept.get(key) ?? null,
    setItem: (key: string, value: string) => void kept.set(key, value),
  };
  const secret = phoneSecret("", storage);
  expect(secret).toMatch(/^[0-9a-f]{32}$/);
  expect(phoneSecret("", storage)).toBe(secret);
  expect(phoneSecret("#host=abc", storage)).toBe("abc");
  const refuses = {
    getItem: () => {
      throw new Error("blocked");
    },
    setItem: () => undefined,
  };
  expect(phoneSecret("", refuses)).toHaveLength(32);
});
