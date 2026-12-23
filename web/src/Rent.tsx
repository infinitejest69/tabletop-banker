import { useState } from "preact/hooks";
import { builtText, rentFor, type Group, type Property } from "./property";
import type { Action, Board, Seat, SeatId, Table } from "./protocol";
import type { Words } from "./words";

interface Props {
  table: Table;
  board: Board;
  all: Group[];
  words: Words;
  me: Seat;
  act: (action: Action) => void;
}

/** Rent works both ways: pay it yourself, or send a bill to whoever landed on your property. */
export function Rent({ table, board, all, words, me, act }: Props) {
  const [charging, setCharging] = useState(false);
  const [picked, setPicked] = useState<string | null>(null);
  const [dice, setDice] = useState<number | null>(null);
  const [card, setCard] = useState(false);
  const [payer, setPayer] = useState<SeatId | null>(null);

  const others = table.seats.filter((seat) => seat.id !== me.id && !seat.out);
  const choices: Property[] = [];
  for (const group of all) {
    for (const property of group.properties) {
      const holding = table.holdings[property.id];
      if (holding && (holding.owner === me.id) === charging) choices.push(property);
    }
  }
  const property = choices.filter((one) => one.id === picked)[0];
  const rent = (one: Property, some = { dice, card }) =>
    rentFor(one, table.holdings, board.fullSetMultiplier, some.dice || 0, some.card && one.kind !== "street");

  const clear = () => {
    setPicked(null);
    setDice(null);
    setCard(false);
    setPayer(null);
  };
  const send = () => {
    if (!property) return;
    const visit = {
      property: property.id,
      dice: property.kind === "utility" ? dice : null,
      card: card && property.kind !== "street",
    };
    if (charging) act({ type: "charge-rent", from: payer!, ...visit });
    else act({ type: "pay-rent", ...visit });
    clear();
  };

  return (
    <main class="game">
      <div class="switch" role="group" aria-label="Pay or charge rent">
        {[false, true].map((one) => (
          <button
            key={String(one)}
            type="button"
            aria-pressed={charging === one}
            onClick={() => {
              setCharging(one);
              clear();
            }}
          >
            {one ? "Charge rent" : "Pay rent"}
          </button>
        ))}
      </div>

      {!property && (
        <>
          <h2>{charging ? "Which of your properties?" : "Where did you land?"}</h2>
          {choices.length === 0 && (
            <p>{charging ? `${me.name} has no property yet.` : "Nobody else owns property yet."}</p>
          )}
          <div class="tiles">
            {choices.map((one) => {
              const holding = table.holdings[one.id]!;
              return (
                <button
                  key={one.id}
                  type="button"
                  disabled={holding.mortgaged}
                  style={{ borderTopColor: one.group.color }}
                  onClick={() => setPicked(one.id)}
                >
                  <strong>{one.name}</strong>
                  <span>{charging ? one.group.name : words.name(holding.owner)}</span>
                  <strong>
                    {holding.mortgaged
                      ? "Mortgaged"
                      : one.kind === "utility"
                        ? "Needs the dice"
                        : words.money(rent(one, { dice, card: false }))}
                  </strong>
                </button>
              );
            })}
          </div>
        </>
      )}

      {property && (
        <>
          <div class="picked" style={{ background: property.group.color, color: property.group.ink }}>
            <span>
              <strong>{property.name}</strong>
              <br />
              {property.kind === "street" ? builtText(table.holdings[property.id]!.level) : property.group.name}
            </span>
            <button type="button" class="small" onClick={clear}>
              Change
            </button>
          </div>
          {property.kind === "utility" && (
            <>
              <h2>Dice total</h2>
              <div class="chips quick" role="group" aria-label="Dice total">
                {[2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12].map((total) => (
                  <button key={total} type="button" aria-pressed={dice === total} onClick={() => setDice(total)}>
                    {total}
                  </button>
                ))}
              </div>
            </>
          )}
          {property.kind !== "street" && (
            <label class="tick">
              <input type="checkbox" checked={card} onChange={(event) => setCard(event.currentTarget.checked)} />
              <span>
                <strong>A card sent {charging ? "them" : "me"} here</strong>
                <br />
                {property.kind === "transport" ? "The rent is double." : "The highest rate applies."}
              </span>
            </label>
          )}
          {charging && (
            <>
              <h2>Who landed there?</h2>
              <div class="chips">
                {others.map((seat) => (
                  <button
                    key={seat.id}
                    type="button"
                    aria-pressed={payer === seat.id}
                    onClick={() => setPayer(seat.id)}
                  >
                    {seat.name}
                  </button>
                ))}
              </div>
            </>
          )}
          <button type="button" class="main wide" disabled={(charging && payer === null) || (property.kind === "utility" && dice === null)} onClick={send}>
            {property.kind === "utility" && dice === null
              ? "Choose the dice total"
              : charging
                ? `Send a bill for ${words.money(rent(property))}`
                : `Pay ${words.name(table.holdings[property.id]!.owner)} ${words.money(rent(property))}`}
          </button>
        </>
      )}
    </main>
  );
}
