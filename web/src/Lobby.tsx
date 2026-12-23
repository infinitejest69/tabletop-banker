import { useEffect, useState } from "preact/hooks";
import { AddBoard, BoardEditor, keptDraft, ShareBoard } from "./BoardEditor";
import { lengthText } from "./Ending";
import type { Board, Body, Settings, Table } from "./protocol";
import { Sheet } from "./Sheet";
import { amountIn, type Words } from "./words";

const INSTALL_URL = "https://github.com/infinitejest69/tabletop-banker/releases/latest/download/tabletop-banker.apk";

interface Props {
  table: Table;
  board: Board;
  /** Whether a problem is on screen. */
  failed: boolean;
  words: Words;
  address: string | null;
  busy: boolean;
  send: (body: Body) => void;
}

/** Before the game: players add themselves, and the host picks the settings. */
export function Lobby({ table, board, failed, words, address, busy, send }: Props) {
  const [editing, setEditing] = useState<Board | null>(null);
  const mine = table.seats.filter((seat) => seat.mine);
  if (editing && table.host)
    return <BoardEditor start={editing} busy={busy} failed={failed} send={send} close={() => setEditing(null)} />;
  return (
    <main class="lobby">
      <h1>{table.host ? "New game" : mine.length ? "You’re in" : "Join the game"}</h1>
      {!table.host && mine.length > 0 && <p>The host starts the game when everyone is here.</p>}

      <AddPlayer first={mine.length === 0} busy={busy} send={send} />

      <section>
        <h2>{table.seats.length ? `Players: ${table.seats.length}` : "No players yet"}</h2>
        <ul class="list">
          {table.seats.map((seat) => (
            <li key={seat.id}>
              <span>
                <strong>{seat.name}</strong>
                {seat.mine ? " (this phone)" : seat.online ? "" : " (not connected)"}
                {table.host && <Backup seat={seat} send={send} />}
              </span>
              {(seat.mine || table.host) && (
                <button
                  type="button"
                  class="small"
                  aria-label={`Remove ${seat.name}`}
                  onClick={() => send({ type: "remove", seat: seat.id })}
                >
                  Remove
                </button>
              )}
            </li>
          ))}
        </ul>
      </section>

      {table.host ? (
        <>
          <Invite address={address} />
          <Boards table={table} board={board} send={send} edit={setEditing} />
          <Choices settings={table.settings} send={send} />
          <button
            type="button"
            class="main wide"
            disabled={busy || mine.length === 0 || table.seats.length < 2}
            onClick={() => send({ type: "start" })}
          >
            Start the game
          </button>
          {mine.length === 0 && <p>Add yourself first. The host plays too, and runs the bank.</p>}
          {mine.length > 0 && table.seats.length < 2 && <p>You need at least two players.</p>}
        </>
      ) : (
        <Rules board={board} settings={table.settings} words={words} />
      )}
      {canInstall() && (
        <p>
          You can play here in your browser. To host a game yourself, <a href={INSTALL_URL}>get the Android app</a>.
        </p>
      )}
    </main>
  );
}

/** The app shows this page too, and Android marks that with "wv". */
const canInstall = () => /Android/.test(navigator.userAgent) && !/; wv\)/.test(navigator.userAgent);

const LENGTHS = [30, 60, 90, 120, 180, 240];

/** Lets the host put a copy of the game on another phone. Not offered for browsers, which cannot host. */
export function Backup({ seat, send }: { seat: Table["seats"][number]; send: (body: Body) => void }) {
  if (!seat.canKeep && !seat.keeps) return null;
  return (
    <label class="tick">
      <input
        type="checkbox"
        checked={seat.keeps}
        onChange={(event) => send({ type: "keep-copy", seat: seat.id, keep: event.currentTarget.checked })}
      />
      <span>Backup phone. It can take over if this one is lost.</span>
    </label>
  );
}

/** Only the app opens the page this way. It has the camera, which browsers keep from pages on the local network. */
const IN_HOST_APP = /^#host=/.test(location.hash);
/** The app sends this with the text of the code. */
const SCANNED = "board-scanned";

function Boards(props: { table: Table; board: Board; send: (body: Body) => void; edit: (board: Board) => void }) {
  const { table, board, send, edit } = props;
  const [open, setOpen] = useState<"share" | "add" | "delete" | null>(null);
  const draft = keptDraft();
  // The first board comes with the app.
  const own = table.boards.indexOf(board.name) > 0;
  const close = () => setOpen(null);
  useEffect(() => {
    const add = (event: Event) => send({ type: "save-board", text: (event as CustomEvent<string>).detail });
    window.addEventListener(SCANNED, add);
    return () => window.removeEventListener(SCANNED, add);
  });
  return (
    <section>
      <h2>Board</h2>
      <div class="chips wide-chips" role="group" aria-label="Board">
        {table.boards.map((name) => (
          <button
            key={name}
            type="button"
            aria-pressed={name === board.name}
            onClick={() => name !== board.name && send({ type: "use-board", name })}
          >
            {name}
          </button>
        ))}
      </div>
      <div class="stack options">
        {draft && (
          <button type="button" onClick={() => edit(draft)}>
            Finish the board you were making
          </button>
        )}
        <button type="button" onClick={() => edit(own ? board : { ...board, name: "" })}>
          {own ? `Change ${board.name}` : "Make your own board"}
        </button>
        {IN_HOST_APP && (
          <button type="button" onClick={() => location.assign("tabletopbanker:scan")}>
            Scan a board
          </button>
        )}
        <button type="button" onClick={() => setOpen("add")}>
          Add a board from text
        </button>
        {own && (
          <div class="halves">
            <button type="button" onClick={() => setOpen("share")}>
              Share
            </button>
            <button type="button" onClick={() => setOpen("delete")}>
              Delete
            </button>
          </div>
        )}
      </div>
      {open === "share" && <ShareBoard board={board} close={close} />}
      {open === "add" && <AddBoard send={send} close={close} />}
      {open === "delete" && (
        <Sheet title={`Delete ${board.name}?`} close={close}>
          <p>The board is only on this phone, so you would have to enter it again.</p>
          <button
            type="button"
            class="danger wide"
            onClick={() => {
              send({ type: "delete-board", name: board.name });
              close();
            }}
          >
            Delete the board
          </button>
        </Sheet>
      )}
    </section>
  );
}

function AddPlayer({ first, busy, send }: { first: boolean; busy: boolean; send: (body: Body) => void }) {
  const [name, setName] = useState("");
  const add = (event: Event) => {
    event.preventDefault();
    if (!name.trim()) return;
    send({ type: "join", name });
    setName("");
  };
  return (
    <form class="add" onSubmit={add}>
      <label for="name">{first ? "Your name" : "Add another player on this phone"}</label>
      <div class="row">
        <input
          id="name"
          value={name}
          maxLength={20}
          autocomplete="off"
          onInput={(event) => setName(event.currentTarget.value)}
        />
        <button type="submit" class="main" disabled={busy || !name.trim()}>
          {first ? "Join" : "Add"}
        </button>
      </div>
    </form>
  );
}

function Invite({ address }: { address: string | null }) {
  if (!address) {
    return (
      <section>
        <h2>Invite players</h2>
        <p>This phone is not on wifi. Connect to wifi or turn on your hotspot, and the code will appear here.</p>
      </section>
    );
  }
  return (
    <section class="invite">
      <img src={`/join.svg?for=${address}`} alt="Code for joining the game" width={148} height={148} />
      <div>
        <h2>Invite players</h2>
        <p>
          Scan this, or type <strong>{address}</strong> into a browser. In the app, tap Join a game. Everyone must be on
          the same wifi.
        </p>
      </div>
    </section>
  );
}

function Choices({ settings, send }: { settings: Settings; send: (body: Body) => void }) {
  const [cash, setCash] = useState(String(settings.startingCash));
  // Another board brings its own amount.
  useEffect(() => setCash(String(settings.startingCash)), [settings.startingCash]);
  const change = (some: Partial<Settings>) => send({ type: "settings", settings: { ...settings, ...some } });
  const keepCash = () => {
    const amount = amountIn(cash);
    if (amount > 0 && amount !== settings.startingCash) change({ startingCash: amount });
    if (amount === 0) setCash(String(settings.startingCash));
  };
  const tick = (key: "automaticBank" | "privateBalances" | "centrePot", label: string, help: string) => (
    <label class="tick">
      <input type="checkbox" checked={settings[key]} onChange={(event) => change({ [key]: event.currentTarget.checked })} />
      <span>
        <strong>{label}</strong>
        <br />
        {help}
      </span>
    </label>
  );
  return (
    <section>
      <h2>Settings</h2>
      <label for="cash">Starting cash</label>
      <input
        id="cash"
        inputMode="numeric"
        value={cash}
        autocomplete="off"
        onInput={(event) => setCash(event.currentTarget.value)}
        onChange={keepCash}
      />
      <label for="minutes">Length of the game</label>
      <select
        id="minutes"
        value={String(settings.minutes || 0)}
        onChange={(event) => change({ minutes: Number(event.currentTarget.value) || null })}
      >
        <option value="0">Until one player is left</option>
        {LENGTHS.map((minutes) => (
          <option key={minutes} value={String(minutes)}>
            {lengthText(minutes)}
          </option>
        ))}
      </select>
      {settings.minutes && <p>Whoever is worth the most when the time is up wins.</p>}
      {tick("centrePot", "Centre pot", "Fees go into the middle, for whoever lands on its space.")}
      {tick("privateBalances", "Private balances", "Players only see their own balance.")}
      {tick("automaticBank", "Automatic bank", "The bank says yes to everything, so nobody has to approve.")}
    </section>
  );
}

function Rules({ board, settings, words }: { board: Board; settings: Settings; words: Words }) {
  return (
    <section>
      <h2>Settings</h2>
      <ul class="plain-list">
        <li>The board is {board.name}</li>
        <li>Everyone starts with {words.money(settings.startingCash)}</li>
        <li>{settings.centrePot ? "Fees go to the centre pot" : "No centre pot"}</li>
        <li>{settings.privateBalances ? "Balances are private" : "Everyone can see all balances"}</li>
        <li>{settings.automaticBank ? "The bank says yes to everything" : "The host approves bank requests"}</li>
        {settings.minutes && <li>The game ends after {lengthText(settings.minutes)}, and whoever is worth the most wins</li>}
      </ul>
    </section>
  );
}
