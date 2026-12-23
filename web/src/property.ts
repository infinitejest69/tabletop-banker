import type { Board, Holdings, SeatId } from "./protocol";

export const HOTEL = 5;

export interface Property {
  id: string;
  name: string;
  kind: "street" | "transport" | "utility";
  price: number;
  /** For streets, by building level. Otherwise by how many of the group the owner holds. */
  rents: number[];
  group: Group;
}

/** Properties that belong together: a set of streets, or all of the transport or utilities. */
export interface Group {
  id: string;
  name: string;
  color: string;
  /** Black or white, whichever reads better on the colour. */
  ink: string;
  buildCost: number;
  properties: Property[];
}

/** Every property on the board, in the order of the board. */
export function groups(board: Board): Group[] {
  const group = (id: string, name: string, color: string, buildCost: number): Group => ({
    id,
    name,
    color,
    ink: inkOn(color),
    buildCost,
    properties: [],
  });
  const sets = board.sets.map((set) => {
    const made = group(set.id, set.name, set.color, set.buildCost);
    made.properties = set.streets.map((street) => ({ ...street, kind: "street" as const, group: made }));
    return made;
  });
  const transport = group("transport", "Transport", "#1D1A3D", 0);
  transport.properties = board.transport.places.map((place) => ({
    ...place,
    kind: "transport" as const,
    price: board.transport.price,
    rents: board.transport.rents,
    group: transport,
  }));
  const utilities = group("utilities", "Utilities", "#5F5B80", 0);
  utilities.properties = board.utilities.places.map((place) => ({
    ...place,
    kind: "utility" as const,
    price: board.utilities.price,
    rents: board.utilities.diceMultipliers,
    group: utilities,
  }));
  return [...sets, transport, utilities];
}

export const mortgageValue = (property: Property): number => Math.floor(property.price / 2);

export const payOffCost = (property: Property): number =>
  mortgageValue(property) + Math.floor((mortgageValue(property) + 9) / 10);

export const saleValue = (group: Group): number => Math.floor(group.buildCost / 2);

export const owned = (group: Group, owner: SeatId, holdings: Holdings): Property[] =>
  group.properties.filter((property) => holdings[property.id]?.owner === owner);

/** The rent to show before paying. The host works it out again, and its answer counts. */
export function rentFor(
  property: Property,
  holdings: Holdings,
  multiplier: number,
  dice: number,
  card: boolean,
): number {
  const holding = holdings[property.id];
  if (!holding || holding.mortgaged) return 0;
  const count = owned(property.group, holding.owner, holdings).length;
  if (property.kind === "street") {
    const rent = property.rents[holding.level]!;
    return holding.level === 0 && count === property.group.properties.length ? rent * multiplier : rent;
  }
  if (property.kind === "transport") return property.rents[count - 1]! * (card ? 2 : 1);
  return dice * (card ? property.rents[property.rents.length - 1]! : property.rents[count - 1]!);
}

export function builtText(level: number): string {
  if (level === 0) return "Nothing built";
  if (level === HOTEL) return "Hotel";
  return level === 1 ? "1 house" : `${level} houses`;
}

function inkOn(color: string): string {
  const [r, g, b] = [1, 3, 5].map((at) => {
    const part = parseInt(color.slice(at, at + 2), 16) / 255;
    return part <= 0.04045 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4);
  }) as [number, number, number];
  return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.18 ? "#000" : "#fff";
}
