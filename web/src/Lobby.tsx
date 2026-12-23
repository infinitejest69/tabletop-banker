import { useState } from "preact/hooks";
import type { Body, Settings, Table } from "./protocol";
import { amountIn, type Words } from "./words";

const INSTALL_URL = "https://github.com/infinitejest69/tabletop-banker/releases/latest/download/tabletop-banker.apk";

interface Props {
  table: Table;
  words: Words;
  address: string | null;
  busy: boolean;
  send: (body: Body) => void;
}

/** Before the game: players add themselves, and the host picks the settings. */
export function Lobby({ table, words, address, busy, send }: Props) {
  const mine = table.seats.filter((seat) => seat.mine);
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
        <Rules settings={table.settings} words={words} />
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
      {tick("centrePot", "Centre pot", "Fees go into the middle, for whoever lands on its space.")}
      {tick("privateBalances", "Private balances", "Players only see their own balance.")}
      {tick("automaticBank", "Automatic bank", "The bank says yes to everything, so nobody has to approve.")}
    </section>
  );
}

function Rules({ settings, words }: { settings: Settings; words: Words }) {
  return (
    <section>
      <h2>Settings</h2>
      <ul class="plain-list">
        <li>Everyone starts with {words.money(settings.startingCash)}</li>
        <li>{settings.centrePot ? "Fees go to the centre pot" : "No centre pot"}</li>
        <li>{settings.privateBalances ? "Balances are private" : "Everyone can see all balances"}</li>
        <li>{settings.automaticBank ? "The bank says yes to everything" : "The host approves bank requests"}</li>
      </ul>
    </section>
  );
}
