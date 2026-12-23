import { useState } from "preact/hooks";
import { Sheet } from "./Sheet";
import { builtText, owned, type Group } from "./property";
import type { Action, Seat, SeatId, Side, Table } from "./protocol";
import { amountIn, type Words } from "./words";

/** Where a trade starts. A counter-offer begins with what the other player offered. */
export interface TradeStart {
  to: SeatId | null;
  give: Side;
  get: Side;
  answering: number | null;
}

const NOTHING: Side = { cash: 0, properties: [], releaseCards: 0 };
export const NEW_TRADE: TradeStart = { to: null, give: NOTHING, get: NOTHING, answering: null };

interface Props {
  table: Table;
  all: Group[];
  words: Words;
  me: Seat;
  start: TradeStart;
  act: (action: Action) => void;
  close: () => void;
}

export function TradeSheet({ table, all, words, me, start, act, close }: Props) {
  const others = table.seats.filter((seat) => seat.id !== me.id && !seat.out);
  const [to, setTo] = useState<SeatId | null>(start.to || (others.length === 1 ? others[0]!.id : null));
  const [give, setGive] = useState(start.give);
  const [get, setGet] = useState(start.get);
  const [cash, setCash] = useState(String(start.give.cash || start.get.cash || ""));
  const [paying, setPaying] = useState(start.get.cash === 0);

  const other = others.filter((seat) => seat.id === to)[0];
  const amount = amountIn(cash);
  const mine: Side = { ...give, cash: paying ? amount : 0 };
  const theirs: Side = { ...get, cash: paying ? 0 : amount };
  const empty = (side: Side) => side.cash === 0 && side.properties.length === 0 && side.releaseCards === 0;
  const short = paying && amount > (me.cash || 0);

  return (
    <Sheet title={start.answering === null ? "Offer a trade" : "Make a counter-offer"} close={close}>
      {start.answering === null && (
        <>
          <h2 class="first">Who with?</h2>
          <div class="chips">
            {others.map((seat) => (
              <button
                key={seat.id}
                type="button"
                aria-pressed={to === seat.id}
                onClick={() => {
                  setTo(seat.id);
                  setGet(NOTHING);
                }}
              >
                {seat.name}
              </button>
            ))}
          </div>
        </>
      )}
      {other && (
        <>
          <Offer title={`${me.name} gives`} seat={me} side={give} change={setGive} table={table} all={all} />
          <Offer title={`${other.name} gives`} seat={other} side={get} change={setGet} table={table} all={all} />
          <h2>Cash</h2>
          <div class="switch" role="group" aria-label="Who pays cash">
            {[true, false].map((one) => (
              <button key={String(one)} type="button" aria-pressed={paying === one} onClick={() => setPaying(one)}>
                {one ? me.name : other.name} pays
              </button>
            ))}
          </div>
          <label for="trade-cash">Amount (optional)</label>
          <input
            id="trade-cash"
            inputMode="numeric"
            autocomplete="off"
            value={cash}
            onInput={(event) => setCash(event.currentTarget.value)}
          />
          {short && (
            <p class="problem" role="status">
              {me.name} only has {words.money(me.cash || 0)}.
            </p>
          )}
          {!(empty(mine) && empty(theirs)) && (
            <p class="strong">
              {me.name} gives {words.side(mine)}, and gets {words.side(theirs)}.
            </p>
          )}
          <button
            type="button"
            class="main wide"
            disabled={short || (empty(mine) && empty(theirs))}
            onClick={() => {
              act({ type: "offer-trade", to: other.id, give: mine, get: theirs, answering: start.answering });
              close();
            }}
          >
            Send to {other.name}
          </button>
        </>
      )}
    </Sheet>
  );
}

interface OfferProps {
  title: string;
  seat: Seat;
  side: Side;
  change: (update: (side: Side) => Side) => void;
  table: Table;
  all: Group[];
}

function Offer({ title, seat, side, change, table, all }: OfferProps) {
  const groups = all.filter((group) => owned(group, seat.id, table.holdings).length > 0);
  const toggle = (id: string) =>
    change((now) => ({
      ...now,
      properties:
        now.properties.indexOf(id) >= 0 ? now.properties.filter((one) => one !== id) : [...now.properties, id],
    }));
  const cards = [];
  for (let count = 0; count <= seat.releaseCards; count++) cards.push(count);
  return (
    <section>
      <h2>{title}</h2>
      {groups.length === 0 && seat.releaseCards === 0 && <p class="first">{seat.name} has nothing but cash.</p>}
      <div class="stack">
        {groups.map((group) =>
          owned(group, seat.id, table.holdings).map((property) => {
            const holding = table.holdings[property.id]!;
            const chosen = side.properties.indexOf(property.id) >= 0;
            return (
              <button
                key={property.id}
                type="button"
                class="split deed"
                aria-pressed={chosen}
                style={{ borderLeftColor: group.color }}
                onClick={() => toggle(property.id)}
              >
                <span>{property.name}</span>
                <span>
                  {holding.mortgaged ? "Mortgaged" : holding.level > 0 ? builtText(holding.level) : group.name}
                </span>
              </button>
            );
          }),
        )}
      </div>
      {seat.releaseCards > 0 && (
        <div class="chips below" role="group" aria-label={`Release cards from ${seat.name}`}>
          {cards.map((count) => (
            <button
              key={count}
              type="button"
              aria-pressed={side.releaseCards === count}
              onClick={() => change((now) => ({ ...now, releaseCards: count }))}
            >
              {count === 0 ? "No cards" : count === 1 ? "1 card" : `${count} cards`}
            </button>
          ))}
        </div>
      )}
    </section>
  );
}
