import { useState } from "preact/hooks";
import { Sheet } from "./Sheet";
import { HOTEL } from "./property";
import type { Account, Action, Board, Seat, Table } from "./protocol";
import { amountIn, type Words } from "./words";

const QUICK = [1, 5, 10, 20, 50, 100, 500];

export type Direction = "pay" | "collect";

interface Props {
  table: Table;
  board: Board;
  words: Words;
  me: Seat;
  start: { direction: Direction; pot?: boolean };
  act: (action: Action) => void;
  close: () => void;
}

/** Pays or collects one amount, with any mix of the bank, the centre pot and other players. */
export function PaySheet({ table, board, words, me, start, act, close }: Props) {
  const [direction, setDirection] = useState(start.direction);
  const [chosen, setChosen] = useState<string[]>(start.pot ? ["pot"] : []);
  const [typed, setTyped] = useState("");
  const [note, setNote] = useState("");

  const paying = direction === "pay";
  const others = table.seats.filter((seat) => seat.id !== me.id && !seat.out);
  const choices = [
    { key: "bank", name: "Bank" },
    ...(paying && table.settings.centrePot ? [{ key: "pot", name: "Centre pot" }] : []),
    ...others.map((seat) => ({ key: seat.id, name: seat.name })),
  ];
  const picked = choices.filter((choice) => chosen.indexOf(choice.key) >= 0).map((choice) => choice.key);
  const amount = amountIn(typed);
  const total = amount * picked.length;
  const short = paying && me.cash !== null && total > me.cash;
  const ready = picked.length > 0 && amount > 0 && !short;

  const toggle = (key: string) =>
    setChosen((now) => (now.indexOf(key) >= 0 ? now.filter((one) => one !== key) : [...now, key]));

  const submit = (event: Event) => {
    event.preventDefault();
    if (!ready) return;
    if (paying) act({ type: "pay", to: picked.map(asAccount), amount, note });
    else {
      const from = picked.filter((key) => key !== "bank");
      if (picked.length > from.length) act({ type: "collect-from-bank", amount, note });
      if (from.length > 0) act({ type: "ask-for-money", from, amount, note });
    }
    close();
  };

  return (
    <Sheet title={paying ? "Pay" : "Collect"} close={close}>
      <form onSubmit={submit}>
        <div class="switch" role="group" aria-label="Pay or collect">
          {(["pay", "collect"] as const).map((one) => (
            <button key={one} type="button" aria-pressed={direction === one} onClick={() => setDirection(one)}>
              {one === "pay" ? "Pay" : "Collect"}
            </button>
          ))}
        </div>

        <h2>{paying ? "Who are you paying?" : "Who pays you?"}</h2>
        <div class="chips">
          {choices.map((choice) => (
            <button
              key={choice.key}
              type="button"
              aria-pressed={picked.indexOf(choice.key) >= 0}
              onClick={() => toggle(choice.key)}
            >
              {choice.name}
            </button>
          ))}
        </div>

        <label for="amount">{picked.length > 1 ? "Amount each" : "Amount"}</label>
        <div class="row">
          <input
            id="amount"
            class="amount"
            inputMode="numeric"
            autocomplete="off"
            value={typed}
            onInput={(event) => setTyped(event.currentTarget.value)}
          />
          <button type="button" onClick={() => setTyped("")} disabled={!typed}>
            Clear
          </button>
        </div>
        <div class="chips quick" role="group" aria-label="Add to the amount">
          {QUICK.map((more) => (
            <button key={more} type="button" onClick={() => setTyped((now) => String(amountIn(now) + more))}>
              +{more}
            </button>
          ))}
        </div>

        <label for="note">What for? (optional)</label>
        <input
          id="note"
          value={note}
          maxLength={60}
          autocomplete="off"
          onInput={(event) => setNote(event.currentTarget.value)}
        />

        {short && me.cash !== null && (
          <p class="problem" role="status">
            That is {words.money(total)} in all, and {me.name} has {words.money(me.cash)}.
          </p>
        )}
        <button type="submit" class="main wide" disabled={!ready}>
          {total > 0 ? `${paying ? "Pay" : "Ask for"} ${words.money(total)}` : paying ? "Pay" : "Ask"}
        </button>
      </form>

      {paying && <Repairs table={table} words={words} me={me} act={act} close={close} />}
      {paying && board.fees.length > 0 && (
        <section>
          <h2>Fees on the board</h2>
          <div class="stack">
            {board.fees.map((fee) => (
              <button
                key={fee.name}
                type="button"
                class="split"
                onClick={() => {
                  act({ type: "pay-fee", name: fee.name });
                  close();
                }}
              >
                <span>Pay {fee.name}</span>
                <strong>{words.money(fee.amount)}</strong>
              </button>
            ))}
          </div>
        </section>
      )}
    </Sheet>
  );
}

/** A card that charges for every building. The host counts them again. */
function Repairs({ table, words, me, act, close }: Pick<Props, "table" | "words" | "me" | "act" | "close">) {
  const [house, setHouse] = useState("");
  const [hotel, setHotel] = useState("");
  let houses = 0;
  let hotels = 0;
  for (const id of Object.keys(table.holdings)) {
    const holding = table.holdings[id]!;
    if (holding.owner !== me.id) continue;
    if (holding.level === HOTEL) hotels++;
    else houses += holding.level;
  }
  if (houses + hotels === 0) return null;
  const total = houses * amountIn(house) + hotels * amountIn(hotel);
  const field = (id: string, label: string, value: string, set: (value: string) => void) => (
    <div>
      <label for={id}>{label}</label>
      <input id={id} inputMode="numeric" autocomplete="off" value={value} onInput={(event) => set(event.currentTarget.value)} />
    </div>
  );
  return (
    <section>
      <h2>Repairs card</h2>
      <p>
        {me.name} has {houses} {houses === 1 ? "house" : "houses"} and {hotels} {hotels === 1 ? "hotel" : "hotels"}.
      </p>
      <div class="halves">
        {field("per-house", "For each house", house, setHouse)}
        {field("per-hotel", "For each hotel", hotel, setHotel)}
      </div>
      <button
        type="button"
        class="wide"
        disabled={total === 0}
        onClick={() => {
          act({ type: "pay-repairs", perHouse: amountIn(house), perHotel: amountIn(hotel) });
          close();
        }}
      >
        Pay repairs {total > 0 && words.money(total)}
      </button>
    </section>
  );
}

const asAccount = (key: string): Account =>
  key === "bank" || key === "pot" ? { type: key } : { type: "player", id: key };
