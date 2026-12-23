import type { Board, Place, StreetSet } from "./protocol";

/** Colours for a new set. Each has a name, because not everyone can tell them apart. */
export const COLORS = [
  { name: "Brown", color: "#7A4A2B" },
  { name: "Light blue", color: "#7CC4E8" },
  { name: "Pink", color: "#C2447E" },
  { name: "Orange", color: "#D9732B" },
  { name: "Red", color: "#C22F33" },
  { name: "Yellow", color: "#E8C52F" },
  { name: "Green", color: "#2E7D46" },
  { name: "Blue", color: "#2D4FA8" },
  { name: "Purple", color: "#6B3FA0" },
  { name: "Grey", color: "#6B7078" },
];

export const colorName = (color: string): string =>
  COLORS.filter((one) => one.color.toLowerCase() === color.toLowerCase())[0]?.name ?? "Own colour";

export const newStreet = () => ({ id: "", name: "", price: 0, rents: [0, 0, 0, 0, 0, 0] });

export function newSet(sets: StreetSet[]): StreetSet {
  const free = COLORS.filter((one) => !sets.some((set) => set.color.toLowerCase() === one.color.toLowerCase()))[0];
  const { name, color } = free ?? COLORS[0]!;
  return { id: "", name, color, buildCost: 0, streets: [newStreet(), newStreet(), newStreet()] };
}

/** Rents by how many places someone owns, with one for every place. */
export const fitted = (rents: number[], places: number): number[] => {
  const kept = rents.slice(0, places);
  while (kept.length < places) kept.push(0);
  return kept;
};

/** Gives everything an id made from its name, because people editing a board only see names. */
export function finished(board: Board): Board {
  const used: Record<string, true> = {};
  const idFor = (name: string, start: string) => {
    const plain = (start + name).toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "property";
    let id = plain;
    for (let count = 2; used[id]; count++) id = `${plain}-${count}`;
    used[id] = true;
    return id;
  };
  const named = <T extends Place>(one: T): T => {
    const name = one.name.trim();
    return { ...one, name, id: idFor(name, "") };
  };
  return {
    ...board,
    version: 1,
    name: board.name.trim(),
    sets: board.sets.map((set) => ({
      ...set,
      name: set.name.trim(),
      id: idFor(set.name, "set-"),
      streets: set.streets.map(named),
    })),
    transport: { ...board.transport, places: board.transport.places.map(named) },
    utilities: { ...board.utilities, places: board.utilities.places.map(named) },
    fees: board.fees.map((fee) => ({ ...fee, name: fee.name.trim() })),
  };
}
