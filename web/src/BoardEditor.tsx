import type { ComponentChildren } from "preact";
import { useEffect, useRef, useState } from "preact/hooks";
import { COLORS, colorName, finished, fitted, newSet, newStreet } from "./board";
import type { Board, Body, Place, StreetSet } from "./protocol";
import { Sheet } from "./Sheet";
import { amountIn } from "./words";

const DRAFT = "board-draft";

/** A board someone was typing in when the page closed. */
export function keptDraft(): Board | null {
  try {
    const kept = localStorage.getItem(DRAFT);
    return kept ? (JSON.parse(kept) as Board) : null;
  } catch {
    return null;
  }
}

function keepDraft(board: Board | null): void {
  try {
    if (board) localStorage.setItem(DRAFT, JSON.stringify(board));
    else localStorage.removeItem(DRAFT);
  } catch {
    // Without storage, the board is only lost if the page closes.
  }
}

interface Props {
  start: Board;
  busy: boolean;
  /** Whether the host said what is wrong with the board. */
  failed: boolean;
  send: (body: Body) => void;
  close: () => void;
}

/** Lets people enter the board from the box they own. */
export function BoardEditor({ start, busy, failed, send, close }: Props) {
  const [board, setBoard] = useState(start);
  const [saving, setSaving] = useState(false);
  const [discarding, setDiscarding] = useState(false);
  const change = (some: Partial<Board>) => {
    const next = { ...board, ...some };
    setBoard(next);
    keepDraft(next);
  };
  useEffect(() => {
    if (!saving || busy) return;
    setSaving(false);
    if (failed) return;
    keepDraft(null);
    close();
  }, [saving, busy, failed]);
  useEffect(() => window.scrollTo(0, 0), []);

  const setAt = (at: number, set: StreetSet | null) => change({ sets: swapped(board.sets, at, set) });

  return (
    <main class="editor">
      <h1>Your board</h1>
      <p>This starts as {start.name || "the board that comes with the app"}. Change the names and numbers to match the cards in
        your box. What you type is kept on this phone until you save.</p>
      <Text label="Name of the board" value={board.name} set={(name) => change({ name })} />
      <div class="halves">
        <Text label="Currency sign" value={board.currency} longest={3} set={(currency) => change({ currency })} />
        <Amount label="Starting cash" value={board.startingCash} set={(startingCash) => change({ startingCash })} />
        <Amount label="Payday" value={board.payday} set={(payday) => change({ payday })} />
        <Amount
          label="Full set rent, times"
          value={board.fullSetMultiplier}
          set={(fullSetMultiplier) => change({ fullSetMultiplier })}
        />
        <Amount label="Houses in the box" value={board.houses} set={(houses) => change({ houses })} />
        <Amount label="Hotels in the box" value={board.hotels} set={(hotels) => change({ hotels })} />
        <Amount label="Release cards" value={board.releaseCards} set={(releaseCards) => change({ releaseCards })} />
      </div>

      <h2>Sets of streets</h2>
      {board.sets.map((set, at) => (
        <Part key={at} title={set.name || "New set"} detail={`${set.streets.length} streets`} color={set.color}>
          <Text label="Name of the set" value={set.name} set={(name) => setAt(at, { ...set, name })} />
          <p class="label">Colour: {colorName(set.color)}</p>
          <div class="colors" role="group" aria-label="Colour">
            {COLORS.map(({ name, color }) => (
              <button
                key={color}
                type="button"
                style={{ background: color }}
                aria-label={name}
                aria-pressed={color.toLowerCase() === set.color.toLowerCase()}
                onClick={() => setAt(at, { ...set, color })}
              />
            ))}
          </div>
          <Amount
            label="Cost of a house"
            value={set.buildCost}
            set={(buildCost) => setAt(at, { ...set, buildCost })}
          />
          {set.streets.map((street, index) => {
            const setStreet = (some: Partial<typeof street>) =>
              setAt(at, { ...set, streets: swapped(set.streets, index, { ...street, ...some }) });
            return (
              <fieldset key={index}>
                <legend>{street.name || `Street ${index + 1}`}</legend>
                <Text label="Name" value={street.name} set={(name) => setStreet({ name })} />
                <Amount label="Price" value={street.price} set={(price) => setStreet({ price })} />
                <div class="halves">
                  {RENTS.map((label, level) => (
                    <Amount
                      key={label}
                      label={label}
                      value={street.rents[level] || 0}
                      set={(rent) => setStreet({ rents: swapped(street.rents, level, rent) })}
                    />
                  ))}
                </div>
                <button
                  type="button"
                  class="small"
                  onClick={() => setAt(at, { ...set, streets: swapped(set.streets, index, null) })}
                >
                  Remove {street.name || `street ${index + 1}`}
                </button>
              </fieldset>
            );
          })}
          <div class="stack options">
            <button type="button" onClick={() => setAt(at, { ...set, streets: [...set.streets, newStreet()] })}>
              Add a street
            </button>
            <button type="button" onClick={() => setAt(at, null)}>
              Remove this set
            </button>
          </div>
        </Part>
      ))}
      <button type="button" class="wide" onClick={() => change({ sets: [...board.sets, newSet(board.sets)] })}>
        Add a set
      </button>

      <h2>Transport and utilities</h2>
      <Places
        title="Transport"
        price={board.transport.price}
        rents={board.transport.rents}
        places={board.transport.places}
        rentLabel={(count) => `Rent with ${count}`}
        set={(price, rents, places) => change({ transport: { price, rents, places } })}
      />
      <Places
        title="Utilities"
        price={board.utilities.price}
        rents={board.utilities.diceMultipliers}
        places={board.utilities.places}
        rentLabel={(count) => `Times the dice with ${count}`}
        set={(price, diceMultipliers, places) => change({ utilities: { price, diceMultipliers, places } })}
      />

      <h2>Fees</h2>
      <Part title="Fees and taxes" detail={`${board.fees.length} fees`}>
        {board.fees.map((fee, at) => (
          <fieldset key={at}>
            <legend>{fee.name || `Fee ${at + 1}`}</legend>
            <Text label="Name" value={fee.name} set={(name) => change({ fees: swapped(board.fees, at, { ...fee, name }) })} />
            <Amount
              label="Amount"
              value={fee.amount}
              set={(amount) => change({ fees: swapped(board.fees, at, { ...fee, amount }) })}
            />
            <button type="button" class="small" onClick={() => change({ fees: swapped(board.fees, at, null) })}>
              Remove {fee.name || `fee ${at + 1}`}
            </button>
          </fieldset>
        ))}
        <button type="button" class="wide" onClick={() => change({ fees: [...board.fees, { name: "", amount: 0 }] })}>
          Add a fee
        </button>
      </Part>

      <button
        type="button"
        class="main wide"
        disabled={busy}
        onClick={() => {
          setSaving(true);
          send({ type: "save-board", text: JSON.stringify(finished(board)) });
        }}
      >
        Save and use this board
      </button>
      <button type="button" class="wide" onClick={() => setDiscarding(true)}>
        Close without saving
      </button>
      {discarding && (
        <Sheet title="Close without saving?" close={() => setDiscarding(false)}>
          <p>What you changed will be lost.</p>
          <button
            type="button"
            class="danger wide"
            onClick={() => {
              keepDraft(null);
              close();
            }}
          >
            Lose the changes
          </button>
        </Sheet>
      )}
    </main>
  );
}

const RENTS = ["Rent", "1 house", "2 houses", "3 houses", "4 houses", "Hotel"];

/** The list with one thing changed, or taken out if it is null. */
const swapped = <T,>(list: T[], at: number, value: T | null): T[] =>
  value === null ? list.filter((_, index) => index !== at) : list.map((old, index) => (index === at ? value : old));

function Places(props: {
  title: string;
  price: number;
  rents: number[];
  places: Place[];
  rentLabel: (count: number) => string;
  set: (price: number, rents: number[], places: Place[]) => void;
}) {
  const { title, price, rents, places, rentLabel, set } = props;
  const resize = (next: Place[]) => set(price, fitted(rents, next.length), next);
  return (
    <Part title={title} detail={`${places.length} places`}>
      <Amount label="Price of each" value={price} set={(next) => set(next, rents, places)} />
      <div class="halves">
        {rents.map((rent, at) => (
          <Amount
            key={at}
            label={rentLabel(at + 1)}
            value={rent}
            set={(next) => set(price, swapped(rents, at, next), places)}
          />
        ))}
      </div>
      {places.map((place, at) => (
        <fieldset key={at}>
          <legend>{place.name || `Place ${at + 1}`}</legend>
          <Text label="Name" value={place.name} set={(name) => set(price, rents, swapped(places, at, { ...place, name }))} />
          <button type="button" class="small" onClick={() => resize(swapped(places, at, null))}>
            Remove {place.name || `place ${at + 1}`}
          </button>
        </fieldset>
      ))}
      <button type="button" class="wide" onClick={() => resize([...places, { id: "", name: "" }])}>
        Add a place
      </button>
    </Part>
  );
}

/** Folded away, because a board has a lot of numbers. */
function Part(props: { title: string; detail: string; color?: string; children: ComponentChildren }) {
  return (
    <details class="part" style={props.color ? { borderLeftColor: props.color } : undefined}>
      <summary>
        <strong>{props.title}</strong> <span class="quiet">{props.detail}</span>
      </summary>
      <div>{props.children}</div>
    </details>
  );
}

function Text(props: { label: string; value: string; longest?: number; set: (value: string) => void }) {
  return (
    <label>
      {props.label}
      <input
        value={props.value}
        maxLength={props.longest || 40}
        autocomplete="off"
        onInput={(event) => props.set(event.currentTarget.value)}
      />
    </label>
  );
}

/** Empty until there is an amount, so nobody has to delete a 0 first. */
function Amount(props: { label: string; value: number; set: (value: number) => void }) {
  return (
    <label>
      {props.label}
      <input
        inputMode="numeric"
        value={props.value === 0 ? "" : String(props.value)}
        placeholder="0"
        autocomplete="off"
        onInput={(event) => props.set(amountIn(event.currentTarget.value))}
      />
    </label>
  );
}

/** Shows a board as text, so it can go to another phone in any chat or email. */
export function ShareBoard({ board, close }: { board: Board; close: () => void }) {
  const text = useRef<HTMLTextAreaElement>(null);
  const [result, setResult] = useState("");
  const [fits, setFits] = useState(true);
  const copy = () => {
    text.current!.focus();
    text.current!.setSelectionRange(0, text.current!.value.length);
    // The newer way to copy only works on https pages.
    setResult(document.execCommand("copy") ? "Copied" : "This phone did not allow that. Hold the text to copy it.");
  };
  return (
    <Sheet title={`Share ${board.name}`} close={close}>
      {fits ? (
        <>
          <p>On the other phone, open the app, tap Host a game, then Scan a board.</p>
          <img
            class="board-code"
            src="/board.svg"
            alt={`Code for ${board.name}`}
            onError={() => setFits(false)}
          />
          <p>Or send this text, and pick Add a board from text there.</p>
        </>
      ) : (
        <p>This board is too big for a code. Send this text to another phone. There, the host picks Add a board from text.</p>
      )}
      <label for="board-text">The board</label>
      <textarea id="board-text" ref={text} readOnly rows={6} value={JSON.stringify(board)} />
      <button type="button" class="main wide" onClick={copy}>
        Copy the text
      </button>
      <p role="status">{result}</p>
    </Sheet>
  );
}

export function AddBoard({ send, close }: { send: (body: Body) => void; close: () => void }) {
  const [text, setText] = useState("");
  return (
    <Sheet title="Add a board from text" close={close}>
      <label for="board-text">Paste the text of the board</label>
      <textarea id="board-text" rows={6} value={text} onInput={(event) => setText(event.currentTarget.value)} />
      <button
        type="button"
        class="main wide"
        disabled={!text.trim()}
        onClick={() => {
          send({ type: "save-board", text: text.trim() });
          close();
        }}
      >
        Add and use this board
      </button>
    </Sheet>
  );
}
