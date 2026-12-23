import { useEffect, useState } from "preact/hooks";
import type { Action, SeatId, Table } from "./protocol";
import { Sheet } from "./Sheet";
import type { Words } from "./words";

/** How long a timed game still has. */
export function TimeLeft({ left }: { left: number }) {
  const [, redraw] = useState(0);
  const [endsAt, setEndsAt] = useState(() => Date.now() + left);
  useEffect(() => setEndsAt(Date.now() + left), [left]);
  useEffect(() => {
    const timer = setInterval(() => redraw((count) => count + 1), 5_000);
    return () => clearInterval(timer);
  }, []);
  const minutes = Math.ceil((endsAt - Date.now()) / 60_000);
  return <p>{minutes > 0 ? `The game ends in ${lengthText(minutes)}` : "The game is about to end"}</p>;
}

/** Such as "1 hour 30 minutes". */
export function lengthText(minutes: number): string {
  const count = (many: number, one: string) => (many === 0 ? "" : many === 1 ? `1 ${one}` : `${many} ${one}s`);
  return [count(Math.floor(minutes / 60), "hour"), count(minutes % 60, "minute")].filter(Boolean).join(" ");
}

interface Props {
  table: Table;
  words: Words;
  act: (seat: SeatId, action: Action) => void;
}

/** Things that change who plays, or end the game. */
export function Ending(props: Props) {
  const { table } = props;
  const [open, setOpen] = useState<"bank" | "leave" | "end" | null>(null);
  const runsBank = table.seats.some((seat) => seat.mine && seat.id === table.banker);
  const mine = table.seats.filter((seat) => seat.mine && !seat.out);
  if (table.winner || (!runsBank && mine.length === 0)) return null;
  const close = () => setOpen(null);
  return (
    <section>
      <h2>Change or end the game</h2>
      <div class="stack">
        {runsBank && (
          <button type="button" onClick={() => setOpen("bank")}>
            Make someone else the banker
          </button>
        )}
        <button type="button" onClick={() => setOpen("leave")}>
          {runsBank ? "Take a player out" : "Leave the game"}
        </button>
        <button type="button" onClick={() => setOpen("end")}>
          End the game now
        </button>
      </div>
      {open === "bank" && <HandOver {...props} close={close} />}
      {open === "leave" && <Leave {...props} runsBank={runsBank} close={close} />}
      {open === "end" && <End {...props} runsBank={runsBank} close={close} />}
    </section>
  );
}

function HandOver({ table, act, close }: Props & { close: () => void }) {
  return (
    <Sheet title="Who runs the bank now?" close={close}>
      <p>They approve what players ask of the bank. The game stays on the same phone.</p>
      <div class="stack options">
        {table.seats
          .filter((seat) => seat.id !== table.banker && !seat.out)
          .map((seat) => (
            <button
              key={seat.id}
              type="button"
              onClick={() => {
                act(table.banker!, { type: "hand-over-bank", to: seat.id });
                close();
              }}
            >
              {seat.name}
            </button>
          ))}
      </div>
    </Sheet>
  );
}

function Leave({ table, words, act, runsBank, close }: Props & { runsBank: boolean; close: () => void }) {
  const choices = table.seats.filter((seat) => !seat.out && (runsBank || seat.mine));
  const [picked, setPicked] = useState<SeatId | null>(choices.length === 1 ? choices[0]!.id : null);
  const leave = (auction: boolean) => {
    const seat = table.seats.filter((one) => one.id === picked)[0]!;
    act(seat.mine ? seat.id : table.banker!, { type: "leave-game", player: seat.id, auction });
    close();
  };
  return (
    <Sheet title={runsBank ? "Take a player out" : "Leave the game"} close={close}>
      {choices.length > 1 && (
        <div class="chips" role="group" aria-label="Who is leaving?">
          {choices.map((seat) => (
            <button
              key={seat.id}
              type="button"
              aria-pressed={seat.id === picked}
              onClick={() => setPicked(seat.id)}
            >
              {seat.name}
            </button>
          ))}
        </div>
      )}
      <p>
        {picked ? `${words.name(picked)}’s` : "Their"} cash and buildings go back to the bank. This cannot be undone.
        What should happen to the property?
      </p>
      {picked === table.banker && <p>To let someone else approve requests, make them the banker as well.</p>}
      <div class="stack options">
        <button type="button" class="main" disabled={!picked} onClick={() => leave(true)}>
          Auction it now
        </button>
        <button type="button" disabled={!picked} onClick={() => leave(false)}>
          Return it to the bank
        </button>
      </div>
    </Sheet>
  );
}

function End({ table, act, runsBank, close }: Props & { runsBank: boolean; close: () => void }) {
  const by = runsBank ? table.banker! : table.seats.filter((seat) => seat.mine && !seat.out)[0]!.id;
  return (
    <Sheet title="End the game now?" close={close}>
      <p>
        Whoever is worth the most wins. That is cash, property at its price less any mortgage, and buildings at what
        they cost.
      </p>
      {!runsBank && <p>The banker has to agree.</p>}
      <button
        type="button"
        class="main wide"
        onClick={() => {
          act(by, { type: "end-game" });
          close();
        }}
      >
        {runsBank ? "End the game" : "Ask to end the game"}
      </button>
    </Sheet>
  );
}
