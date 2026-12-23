/** The messages between phones and the host. Protocol.kt has the same shapes. */

export type SeatId = string;
export type Account = { type: "bank" } | { type: "pot" } | { type: "player"; id: SeatId };

export type Reason =
  | "START"
  | "PAYDAY"
  | "FROM_BANK"
  | "POT"
  | "PURCHASE"
  | "RENT"
  | "BUILDING"
  | "SALE"
  | "MORTGAGE"
  | "MORTGAGE_PAID_OFF"
  | "FEE"
  | "REPAIRS"
  | "OTHER"
  | "BANKRUPTCY";

export type BankAction =
  | { type: "collect-payday" }
  | { type: "collect-from-bank"; amount: number; note: string }
  | { type: "collect-pot" }
  // The screens for these come in milestone 3.
  | { type: "keep-release-card" | "buy" | "set-level" | "mortgage" | "pay-off-mortgage" };

export type Action =
  | BankAction
  | { type: "pay"; to: Account[]; amount: number; note: string }
  | { type: "pay-fee"; name: string }
  | { type: "ask-for-money"; from: SeatId[]; amount: number; note: string }
  | { type: "approve" | "decline" | "withdraw"; request: number };

export type Ask =
  | { type: "bank"; action: BankAction }
  | { type: "money"; from: SeatId; amount: number; reason: Reason; property: string | null; note: string };

export interface Request {
  id: number;
  by: SeatId;
  ask: Ask;
  warnings: string[];
}

export interface Settings {
  startingCash: number;
  payday: number;
  centrePot: boolean;
  automaticBank: boolean;
  privateBalances: boolean;
}

export interface Seat {
  id: SeatId;
  name: string;
  mine: boolean;
  online: boolean;
  free: boolean;
  cash: number | null;
  out: boolean;
}

export interface Line {
  id: number;
  from: Account;
  to: Account;
  amount: number | null;
  reason: Reason;
  property: string | null;
  note: string;
  after: number | null;
}

export interface Table {
  started: boolean;
  host: boolean;
  banker: SeatId | null;
  settings: Settings;
  seats: Seat[];
  pot: number;
  requests: Request[];
  accounts: Record<SeatId, Line[]>;
  bankLog: Line[];
  winner: SeatId | null;
}

/** The parts of a board that these screens need. */
export interface Board {
  name: string;
  currency: string;
  fees: { name: string; amount: number }[];
}

export type Body =
  | { type: "join"; name: string }
  | { type: "remove" | "free" | "claim"; seat: SeatId }
  | { type: "settings"; settings: Settings }
  | { type: "start" }
  | { type: "play"; seat: SeatId; action: Action; override?: boolean };

export interface Message {
  id: string;
  body: Body;
}

export type Result =
  | { type: "done" }
  | { type: "refused"; reason: string }
  | { type: "warned"; warnings: string[] }
  | { type: "cannot-pay"; owed: number; cash: number; couldRaise: number };

export type Update =
  | { type: "board"; board: Board }
  | { type: "beat"; address: string | null }
  | { type: "reply"; id: string; result: Result }
  | ({ type: "table" } & Table);
