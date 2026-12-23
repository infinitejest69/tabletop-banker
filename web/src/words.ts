import { builtText, groups, mortgageValue, payOffCost, type Property } from "./property";
import type { Account, Ask, BankAction, Board, Line, Reason, Request, Seat, SeatId, Side, Table } from "./protocol";

/** Turns amounts and payments into the words on screen. */
export class Words {
  private readonly currency: string;
  private readonly seats: Seat[];
  private readonly payday: number;
  private readonly pot: number;
  private readonly properties: Record<string, Property> = {};

  constructor(board: Board | null, table: Pick<Table, "seats" | "settings" | "pot"> | null) {
    this.currency = board ? board.currency : "";
    this.seats = table ? table.seats : [];
    this.payday = table ? table.settings.payday : 0;
    this.pot = table ? table.pot : 0;
    if (board) for (const group of groups(board)) for (const one of group.properties) this.properties[one.id] = one;
  }

  property(id: string): string {
    const property = this.properties[id];
    return property ? property.name : id;
  }

  private priced(id: string, price: (property: Property) => number): string {
    const property = this.properties[id];
    return property ? `${property.name}, ${this.money(price(property))}` : id;
  }

  money(amount: number): string {
    return (amount < 0 ? "−" : "") + this.currency + Math.abs(amount).toLocaleString("en-GB");
  }

  name(id: SeatId | null): string {
    const seat = this.seats.filter((one) => one.id === id)[0];
    return seat ? seat.name : "Someone";
  }

  account(account: Account): string {
    if (account.type === "bank") return "the bank";
    return account.type === "pot" ? "the centre pot" : this.name(account.id);
  }

  /** A line in a player's own list. */
  own(line: Line, seat: SeatId): { title: string; detail: string; amount: string; incoming: boolean } {
    const incoming = line.to.type === "player" && line.to.id === seat;
    const other = this.account(incoming ? line.from : line.to);
    const amount = !line.amount ? "" : (incoming ? "+" : "−") + this.money(line.amount);
    const plain = line.reason === "OTHER" || line.reason === "FROM_BANK";
    const title = plain ? line.note || (incoming ? `From ${other}` : `Paid ${other}`) : this.reason(line);
    const detail = plain && !line.note ? "" : incoming ? `From ${other}` : `To ${other}`;
    return { title, detail, amount, incoming };
  }

  /** A line in the bank's list. */
  bank(line: Line): { title: string; detail: string; amount: string } {
    const player = line.from.type === "player" ? line.from : line.to;
    const detail = line.from.type === "player" ? `To ${this.account(line.to)}` : `From ${this.account(line.from)}`;
    const about = line.reason === "OTHER" || line.reason === "FROM_BANK" ? line.note : this.reason(line);
    return {
      title: player.type === "player" ? this.name(player.id) : "Bank",
      detail: about ? `${about}. ${detail}` : detail,
      amount: line.amount === null ? "Private" : this.money(line.amount),
    };
  }

  /** What a request is for, such as "Payday, £180". */
  request(ask: Ask): string {
    if (ask.type === "bank") return this.bankAction(ask.action);
    if (ask.type === "trade") return `${this.side(ask.give)} for ${this.side(ask.get)}`;
    if (ask.type === "undo") {
      const money = ask.money.map(
        (one) => `${this.money(one.amount)} from ${this.account(one.from)} to ${this.account(one.to)}`,
      );
      const sold = ask.properties.map(
        (one) => `${this.property(one.property)} to ${one.to ? this.name(one.to) : "the bank"}`,
      );
      return `Undo ${[...sold, ...money].join(", ")}`;
    }
    if (ask.reason === "RENT" && ask.property)
      return `${this.money(ask.amount)} rent for ${this.property(ask.property)}`;
    return ask.note ? `${this.money(ask.amount)} for ${ask.note}` : this.money(ask.amount);
  }

  /** One side of a trade, such as "Pebble Row, £50 and 1 release card". */
  side(side: Side): string {
    const parts = side.properties.map((id) => this.property(id));
    if (side.cash > 0) parts.push(this.money(side.cash));
    if (side.releaseCards > 0)
      parts.push(side.releaseCards === 1 ? "1 release card" : `${side.releaseCards} release cards`);
    return this.names(parts) || "nothing";
  }

  names(parts: string[]): string {
    return parts.length < 2 ? parts.join("") : `${parts.slice(0, -1).join(", ")} and ${parts[parts.length - 1]}`;
  }

  /** Who has to answer a request. */
  answerers({ ask }: Request, banker: SeatId | null): SeatId[] {
    if (ask.type === "undo") return ask.waitingFor;
    const one = ask.type === "bank" ? banker : ask.type === "trade" ? ask.with : ask.from;
    return one ? [one] : [];
  }

  private bankAction(action: BankAction): string {
    switch (action.type) {
      case "collect-payday":
        return `Payday, ${this.money(this.payday)}`;
      case "collect-from-bank":
        return `${this.money(action.amount)} from the bank${action.note ? ` for ${action.note}` : ""}`;
      case "collect-pot":
        return `The centre pot, ${this.money(this.pot)}`;
      case "keep-release-card":
        return "Keep a release card";
      case "buy":
        return `Buy ${this.priced(action.property, (one) => one.price)}`;
      case "set-level":
        return `${action.level === 0 ? "Sell all buildings" : builtText(action.level)} on ${action.streets.map((id) => this.property(id)).join(", ")}`;
      case "leave-game":
        return `${this.name(action.player)} leaves the game. ${action.auction ? "Their property is auctioned" : "Their property goes back to the bank"}`;
      case "end-game":
        return "End the game now. Whoever is worth the most wins";
      case "start-auction":
        return `Auction ${this.property(action.property)}`;
      case "mortgage":
        return `Mortgage ${this.priced(action.property, mortgageValue)}`;
      case "pay-off-mortgage":
        return `Pay off the mortgage on ${this.priced(action.property, payOffCost)}`;
    }
  }

  private reason(line: Line): string {
    if (line.reason === "FEE" && line.note) return line.note;
    const title = REASONS[line.reason];
    const about = line.property || line.note;
    return about ? `${title}: ${about}` : title;
  }
}

const REASONS: Record<Reason, string> = {
  START: "Starting cash",
  PAYDAY: "Payday",
  FROM_BANK: "From the bank",
  POT: "Centre pot",
  PURCHASE: "Bought",
  RENT: "Rent",
  BUILDING: "Building",
  SALE: "Sold buildings",
  MORTGAGE: "Mortgage",
  MORTGAGE_PAID_OFF: "Paid off mortgage",
  FEE: "Fee",
  REPAIRS: "Repairs",
  OTHER: "Payment",
  BANKRUPTCY: "Bankruptcy",
  TRADE: "Trade",
  UNDO: "Undone",
  LEFT: "Left the game",
};

/** Reads a typed amount. Returns 0 when it is not a whole number the bank accepts. */
export function amountIn(typed: string): number {
  const digits = typed.replace(/[\s,£$€]/g, "");
  const amount = /^\d{1,7}$/.test(digits) ? Number(digits) : 0;
  return amount <= 1_000_000 ? amount : 0;
}
