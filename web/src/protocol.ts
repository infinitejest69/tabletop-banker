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
  | "BANKRUPTCY"
  | "TRADE"
  | "UNDO"
  | "LEFT";

export type BankAction =
  | { type: "collect-payday" }
  | { type: "collect-from-bank"; amount: number; note: string }
  | { type: "collect-pot" }
  | { type: "keep-release-card" }
  | { type: "buy" | "mortgage" | "pay-off-mortgage" | "start-auction"; property: string }
  | { type: "set-level"; streets: string[]; level: number }
  | { type: "leave-game"; player: SeatId; auction: boolean }
  | { type: "end-game" };

/** What a player pays without asking anyone. A player can only go bankrupt over one of these, or a bill. */
export type Payment =
  | { type: "pay"; to: Account[]; amount: number; note: string }
  | { type: "pay-fee"; name: string }
  | { type: "pay-repairs"; perHouse: number; perHotel: number }
  | { type: "pay-rent"; property: string; dice: number | null; card: boolean };

export type Debt = { type: "bill"; request: number } | { type: "payment"; payment: Payment };

/** What one player puts into a trade. */
export interface Side {
  cash: number;
  properties: string[];
  releaseCards: number;
}

export type Action =
  | BankAction
  | Payment
  | { type: "charge-rent"; property: string; from: SeatId; dice: number | null; card: boolean }
  | { type: "use-release-card" }
  | { type: "go-bankrupt"; debt: Debt }
  | { type: "bid"; property: string; amount: number }
  | { type: "offer-trade"; to: SeatId; give: Side; get: Side; answering: number | null }
  | { type: "undo"; entry: number }
  | { type: "hand-over-bank"; to: SeatId }
  | { type: "ask-for-money"; from: SeatId[]; amount: number; note: string }
  | { type: "approve" | "decline" | "withdraw"; request: number };

export type Ask =
  | { type: "bank"; action: BankAction }
  | { type: "money"; from: SeatId; amount: number; reason: Reason; property: string | null; note: string }
  | { type: "trade"; with: SeatId; give: Side; get: Side }
  | {
      type: "undo";
      entry: number;
      waitingFor: SeatId[];
      money: { from: Account; to: Account; amount: number; reason: Reason; property: string | null; note: string }[];
      properties: { property: string; from: SeatId | null; to: SeatId | null }[];
    };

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
  /** The game ends by itself after this long. */
  minutes: number | null;
}

export interface Seat {
  id: SeatId;
  name: string;
  mine: boolean;
  online: boolean;
  free: boolean;
  cash: number | null;
  releaseCards: number;
  out: boolean;
  /** Their phone could keep a copy of the game, because it uses the app. */
  canKeep: boolean;
  keeps: boolean;
}

/** A property someone owns. Level 1 to 4 is houses, and 5 is a hotel. */
export interface Holding {
  owner: SeatId;
  level: number;
  mortgaged: boolean;
}

export type Holdings = Record<string, Holding | undefined>;

/** Everything that happened at once has the same entry, and is undone together. */
export interface Line {
  id: number;
  from: Account;
  to: Account;
  amount: number | null;
  reason: Reason;
  property: string | null;
  note: string;
  after: number | null;
  entry: number;
  undo: "POSSIBLE" | "NEVER" | "DONE";
}

export interface Auction {
  property: string;
  /** Milliseconds left when the host sent this. */
  left: number;
  bid: number;
  bidder: SeatId | null;
}

/** Which game this is, and how often another phone took over. */
export interface GameTag {
  id: string;
  term: number;
  host: string;
}

export interface Statistics {
  /** Best first. */
  standings: { player: SeatId; worth: number; out: boolean }[];
  /** What everyone was worth over time, in the order of the seats. */
  worth: { minute: number; worth: number[] }[];
  earners: { property: string; rent: number }[];
}

export interface Table {
  started: boolean;
  host: boolean;
  banker: SeatId | null;
  settings: Settings;
  seats: Seat[];
  pot: number;
  holdings: Holdings;
  housesLeft: number;
  hotelsLeft: number;
  requests: Request[];
  accounts: Record<SeatId, Line[]>;
  bankLog: Line[];
  auction: Auction | null;
  auctionQueue: string[];
  lastAuction: { property: string; winner: SeatId | null; amount: number } | null;
  winner: SeatId | null;
  statistics: Statistics | null;
  /** Milliseconds until the game ends by itself. */
  endsIn: number | null;
  game: GameTag | null;
  /** Addresses of phones that may take over. */
  keepers: string[];
  /** Another phone runs the game now, at this address. */
  movedTo: string | null;
  /** The boards the host can pick, before the game. */
  boards: string[];
}

export interface Place {
  id: string;
  name: string;
}

export interface StreetSet {
  id: string;
  name: string;
  color: string;
  buildCost: number;
  streets: { id: string; name: string; price: number; rents: number[] }[];
}

export interface Board {
  version: number;
  name: string;
  currency: string;
  startingCash: number;
  payday: number;
  houses: number;
  hotels: number;
  fullSetMultiplier: number;
  releaseCards: number;
  sets: StreetSet[];
  transport: { price: number; rents: number[]; places: Place[] };
  utilities: { price: number; diceMultipliers: number[]; places: Place[] };
  fees: { name: string; amount: number }[];
}

export type Body =
  | { type: "join"; name: string }
  | { type: "remove" | "free" | "claim"; seat: SeatId }
  | { type: "settings"; settings: Settings }
  | { type: "start" | "again" }
  | { type: "keep-copy"; seat: SeatId; keep: boolean }
  | { type: "save-board"; text: string }
  | { type: "use-board" | "delete-board"; name: string }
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
