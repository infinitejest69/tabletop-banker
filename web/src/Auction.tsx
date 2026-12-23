import { useEffect, useState } from "preact/hooks";
import type { Group } from "./property";
import type { Action, Seat, Table } from "./protocol";
import { amountIn, type Words } from "./words";

const QUICK = [1, 5, 10, 20, 50, 100, 500];

interface Props {
  table: Table;
  all: Group[];
  words: Words;
  /** Who bids from this phone, if anyone still can. */
  me: Seat | undefined;
  /** Why the last bid was refused. It shows here, because a panel over the page would cost time. */
  problem: string | null;
  act: (action: Action) => void;
}

/** The running auction, on every phone. The host's clock decides, and this one only follows it. */
export function AuctionPanel({ table, all, words, me, problem, act }: Props) {
  const auction = table.auction!;
  const left = useSecondsLeft(table);
  const [typed, setTyped] = useState("");
  const group = all.filter((one) => one.properties.some((property) => property.id === auction.property))[0]!;
  const property = group.properties.filter((one) => one.id === auction.property)[0]!;
  const leading = me !== undefined && auction.bidder === me.id;
  const canBid = (amount: number) => !!me && !leading && left > 0 && amount > auction.bid && amount <= (me.cash || 0);
  const bid = (amount: number) => {
    act({ type: "bid", property: auction.property, amount });
    setTyped("");
  };
  const own = amountIn(typed);

  return (
    <section class="auction" aria-label="Auction" style={{ borderTopColor: group.color }}>
      <div class="auction-top">
        <div>
          <h2>Auction: {property.name}</h2>
          <p>
            {group.name}. The usual price is {words.money(property.price)}.
          </p>
        </div>
        <strong class={left <= 5 ? "clock soon" : "clock"} role="timer" aria-label={`${left} seconds left`}>
          {left}
        </strong>
      </div>
      <p class="bid" aria-live="polite">
        {auction.bidder
          ? leading
            ? `${me!.name} has the highest bid: ${words.money(auction.bid)}`
            : `Highest bid: ${words.money(auction.bid)} from ${words.name(auction.bidder)}`
          : "No bids yet"}
      </p>
      {me && (
        <>
          <div class="chips quick" role="group" aria-label="Raise the bid by">
            {QUICK.map((more) => (
              <button
                key={more}
                type="button"
                aria-label={`Bid ${words.money(auction.bid + more)}`}
                disabled={!canBid(auction.bid + more)}
                onClick={() => bid(auction.bid + more)}
              >
                +{more}
              </button>
            ))}
          </div>
          <form
            class="row"
            onSubmit={(event) => {
              event.preventDefault();
              if (canBid(own)) bid(own);
            }}
          >
            <input
              aria-label={`Your own bid for ${me.name}`}
              placeholder="Your own bid"
              inputMode="numeric"
              autocomplete="off"
              value={typed}
              onInput={(event) => setTyped(event.currentTarget.value)}
            />
            <button type="submit" class="main" disabled={!canBid(own)}>
              Bid{own > 0 && ` ${words.money(own)}`}
            </button>
          </form>
          <p>
            Bidding as {me.name}, who has {words.money(me.cash || 0)}.
          </p>
        </>
      )}
      {problem && !leading && (
        <p class="problem" role="status">
          {problem}
        </p>
      )}
      {table.auctionQueue.length > 0 && <p>Next: {words.names(table.auctionQueue.map((id) => words.property(id)))}.</p>}
    </section>
  );
}

function useSecondsLeft(table: Table): number {
  const [now, setNow] = useState(Date.now());
  const [clock, setClock] = useState({ table, ends: Date.now() + table.auction!.left });
  // Every message from the host says again how long is left.
  if (clock.table !== table) setClock({ table, ends: Date.now() + table.auction!.left });
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 200);
    return () => clearInterval(timer);
  }, []);
  return Math.max(0, Math.ceil((clock.ends - now) / 1000));
}

/** How the last auction ended, until the player has seen it. */
export function AuctionResult({ table, words }: { table: Table; words: Words }) {
  const last = table.lastAuction;
  const key = last ? `${last.property} ${last.winner} ${last.amount}` : "";
  const [seen, setSeen] = useState(key);
  if (!last || key === seen) return null;
  return (
    <section class="auction result" role="status">
      <p>
        <strong>
          {last.winner
            ? `${words.name(last.winner)} won ${words.property(last.property)} for ${words.money(last.amount)}.`
            : `Nobody bid for ${words.property(last.property)}, so the bank keeps it.`}
        </strong>
      </p>
      <button type="button" class="small" onClick={() => setSeen(key)}>
        OK
      </button>
    </section>
  );
}
