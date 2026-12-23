import { useRef, useState } from "preact/hooks";
import { AuctionPanel, AuctionResult } from "./Auction";
import { BuySheet } from "./BuySheet";
import { Ending, TimeLeft } from "./Ending";
import { Backup } from "./Lobby";
import { PaySheet, type Direction } from "./PaySheet";
import { Portfolio } from "./Portfolio";
import type { Group } from "./property";
import { Rent } from "./Rent";
import { Results } from "./Results";
import type { Action, Board, Body, Line, Request, Seat, SeatId, Table } from "./protocol";
import { Sheet } from "./Sheet";
import { NEW_TRADE, TradeSheet } from "./TradeSheet";
import type { Words } from "./words";

interface Props {
  table: Table;
  board: Board;
  all: Group[];
  words: Words;
  waiting: boolean;
  bidProblem: string | null;
  send: (body: Body) => void;
}

/** The game itself: one tab for the players on this phone, and one for the bank. */
export function Play(props: Props) {
  const { table, words, send } = props;
  const mine = table.seats.filter((seat) => seat.mine);
  const [tab, setTab] = useState<"game" | "bank">("game");
  const [playing, setPlaying] = useState<SeatId | null>(null);
  const me = mine.filter((seat) => seat.id === playing)[0] || mine[0];

  const act = (seat: SeatId, action: Action) => send({ type: "play", seat, action });
  const toAnswer = table.requests.filter((request) => {
    const answerers = words.answerers(request, table.banker);
    return mine.some((seat) => answerers.indexOf(seat.id) >= 0);
  });
  const forBank = toAnswer.filter((request) => request.ask.type === "bank");

  return (
    <>
      <nav class="tabs" aria-label="Main">
        <button
          type="button"
          class="game"
          aria-current={tab === "game" ? "page" : undefined}
          onClick={() => setTab("game")}
        >
          My game
        </button>
        <button
          type="button"
          class="bank"
          aria-current={tab === "bank" ? "page" : undefined}
          onClick={() => setTab("bank")}
        >
          Bank
          {forBank.length > 0 && (
            <span class="badge" aria-label={`, ${forBank.length} waiting`}>
              {forBank.length}
            </span>
          )}
        </button>
      </nav>
      <div class="notices">
        <AuctionResult table={table} words={words} />
        {table.auction && (
          <AuctionPanel
            key={table.auction.property}
            table={table}
            all={props.all}
            words={words}
            me={me && !me.out ? me : undefined}
            problem={props.bidProblem}
            act={(action) => act(me!.id, action)}
          />
        )}
      </div>
      {tab === "bank" ? (
        <Bank {...props} act={act} forBank={forBank} toAnswer={toAnswer} />
      ) : me ? (
        <Game {...props} me={me} mine={mine} pick={setPlaying} act={act} toAnswer={toAnswer} />
      ) : (
        <Watching table={table} send={send} />
      )}
    </>
  );
}

type Page = "account" | "property" | "rent";
const PAGES: { page: Page; name: string }[] = [
  { page: "account", name: "Account" },
  { page: "property", name: "Property" },
  { page: "rent", name: "Rent" },
];

type Act = (seat: SeatId, action: Action) => void;

function Game(props: Props & { me: Seat; mine: Seat[]; pick: (seat: SeatId) => void; act: Act; toAnswer: Request[] }) {
  const { table, board, all, words, waiting, me, mine, pick, act, toAnswer, send } = props;
  const [page, setPage] = useState<Page>("account");
  const [buying, setBuying] = useState(false);
  const [sheet, setSheet] = useState<{ direction: Direction; pot?: boolean } | null>(null);
  const [trading, setTrading] = useState(false);
  const once = useOnce();
  const asked = table.requests.filter((request) => request.by === me.id);
  const asksFor = (type: string) => asked.some(({ ask }) => ask.type === "bank" && ask.action.type === type);
  const lines = table.accounts[me.id] || [];
  const playing = !me.out && !table.winner;
  const does = (action: Action) => act(me.id, action);

  return (
    <>
      <header class="top">
        <div>
          {mine.length > 1 && (
            <div class="switch" role="group" aria-label="Playing as">
              {mine.map((seat) => (
                <button key={seat.id} type="button" aria-pressed={seat.id === me.id} onClick={() => pick(seat.id)}>
                  {seat.name}
                  {toAnswer.some(
                    (request) =>
                      request.ask.type !== "bank" && words.answerers(request, table.banker).indexOf(seat.id) >= 0,
                  ) && (
                    <span class="badge" aria-label=", has something to answer">
                      !
                    </span>
                  )}
                </button>
              ))}
            </div>
          )}

          <div class="balance">
            <h1 class={mine.length > 1 ? "hidden" : ""}>{me.name}</h1>
            <output>{words.money(me.cash || 0)}</output>
            {table.winner && (
              <p class="strong">
                {table.winner === me.id ? "You won the game!" : `${words.name(table.winner)} won the game.`}
              </p>
            )}
            {table.endsIn !== null && <TimeLeft left={table.endsIn} />}
            {me.out && !table.winner && <p class="strong">You are out of the game.</p>}
          </div>
        </div>
      </header>
      <div class="notices">
        <Answers requests={toAnswer} table={table} all={all} words={words} act={act} />
        {table.winner && table.host && (
          <button type="button" class="main wide" onClick={() => send({ type: "again" })}>
            New game with the same players
          </button>
        )}
      </div>
      {page === "property" && (
        <Portfolio
          key={me.id}
          table={table}
          board={board}
          all={all}
          words={words}
          me={me}
          playing={playing}
          act={does}
          buy={() => setBuying(true)}
        />
      )}
      {page === "rent" && playing && (
        <Rent key={me.id} table={table} board={board} all={all} words={words} me={me} act={does} />
      )}
      {page === "rent" && !playing && (
        <main class="game">
          <p>There is no more rent to pay.</p>
        </main>
      )}
      {page === "account" && (
        <main class="game">
          {table.winner && table.statistics && (
            <Results key={me.id} table={table} statistics={table.statistics} words={words} me={me.id} />
          )}
          {playing && (
            <div class="actions">
              {table.settings.payday > 0 && (
                <button
                  type="button"
                  class="dark"
                  disabled={waiting || asksFor("collect-payday")}
                  onClick={() => once(() => act(me.id, { type: "collect-payday" }))}
                >
                  {asksFor("collect-payday") ? "Asked for payday" : `Payday ${words.money(table.settings.payday)}`}
                </button>
              )}
              <button type="button" class="dark" onClick={() => setBuying(true)}>
                Buy property
              </button>
              <button type="button" onClick={() => setSheet({ direction: "pay" })}>
                Pay
              </button>
              <button type="button" onClick={() => setSheet({ direction: "collect" })}>
                Collect
              </button>
              <button type="button" onClick={() => setTrading(true)}>
                Trade
              </button>
              {table.settings.centrePot && (
                <button
                  type="button"
                  disabled={waiting || table.pot === 0 || asksFor("collect-pot")}
                  onClick={() => once(() => act(me.id, { type: "collect-pot" }))}
                >
                  {asksFor("collect-pot") ? "Asked for pot" : `Take pot ${words.money(table.pot)}`}
                </button>
              )}
            </div>
          )}

          {asked.length > 0 && (
            <section>
              <h2>Waiting for an answer</h2>
              <ul class="list">
                {asked.map((request) => (
                  <li key={request.id}>
                    <span>
                      <strong>{words.names(words.answerers(request, table.banker).map((id) => words.name(id)))}</strong>
                      <br />
                      {words.request(request.ask)}
                    </span>
                    <button
                      type="button"
                      class="small"
                      onClick={() => act(me.id, { type: "withdraw", request: request.id })}
                    >
                      Cancel
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          )}

          <section>
            <h2>Payments</h2>
            <ul class="list">
              {lines.map((line) => (
                <Entry
                  key={line.id}
                  line={line}
                  undo={playing ? does : null}
                  {...words.own(line, me.id)}
                  words={words}
                />
              ))}
            </ul>
          </section>
        </main>
      )}
      {sheet && (
        <PaySheet
          table={table}
          board={board}
          words={words}
          me={me}
          start={sheet}
          act={(action) => act(me.id, action)}
          close={() => setSheet(null)}
        />
      )}
      {trading && (
        <TradeSheet
          table={table}
          all={all}
          words={words}
          me={me}
          start={NEW_TRADE}
          act={does}
          close={() => setTrading(false)}
        />
      )}
      {buying && <BuySheet table={table} all={all} words={words} me={me} act={does} close={() => setBuying(false)} />}
      <nav class="pages" aria-label="My game">
        {PAGES.map((one) => (
          <button
            key={one.page}
            type="button"
            aria-current={page === one.page ? "page" : undefined}
            onClick={() => {
              setPage(one.page);
              window.scrollTo(0, 0);
            }}
          >
            {one.name}
          </button>
        ))}
      </nav>
    </>
  );
}

interface EntryProps {
  line: Line;
  title: string;
  detail: string;
  amount: string;
  incoming?: boolean;
  words: Words;
  /** Null when nobody on this phone can undo it. */
  undo: ((action: Action) => void) | null;
}

/** A line in a list of payments. It opens to offer an undo. */
function Entry({ line, title, detail, amount, incoming, words, undo }: EntryProps) {
  const [open, setOpen] = useState(false);
  const content = (
    <>
      <span>
        <strong>{title}</strong>
        {detail && <br />}
        {detail}
      </span>
      <span class="figures">
        <strong class={line.undo === "DONE" ? "undone" : incoming ? "in" : ""}>{amount}</strong>
        <br />
        {line.undo === "DONE" ? "Undone" : line.after !== null && words.money(line.after)}
      </span>
    </>
  );
  if (!undo || line.undo !== "POSSIBLE") return <li>{content}</li>;
  return (
    <li class="opens">
      <button type="button" class="split" onClick={() => setOpen(true)}>
        {content}
      </button>
      {open && (
        <Sheet title={title} close={() => setOpen(false)}>
          <p>
            {detail}
            {amount && `, ${amount}`}
          </p>
          <p>
            Undoing this puts back everything that happened with it. Everyone it affects has to agree, including the
            banker if the bank was involved.
          </p>
          <button
            type="button"
            class="main wide"
            onClick={() => {
              undo({ type: "undo", entry: line.entry });
              setOpen(false);
            }}
          >
            Undo
          </button>
        </Sheet>
      )}
    </li>
  );
}

const YES = { bank: "Approve", money: "Pay", trade: "Accept", undo: "Agree" };

/** Requests someone on this phone has to answer, whichever player is showing. */
function Answers(props: { requests: Request[]; table: Table; all: Group[]; words: Words; act: Act }) {
  const { requests, table, all, words, act } = props;
  const once = useOnce();
  const [countering, setCountering] = useState<Request | null>(null);
  const mine = table.seats.filter((seat) => seat.mine);
  if (requests.length === 0) return null;
  return (
    <>
      <ul class="answers" aria-live="polite" aria-label="To answer">
        {requests.map((request) => {
          const { ask, by } = request;
          const answerers = words.answerers(request, table.banker);
          const answerer = mine.filter((seat) => answerers.indexOf(seat.id) >= 0)[0]!;
          const answer = (type: "approve" | "decline") => once(() => act(answerer.id, { type, request: request.id }));
          return (
            <li key={request.id} class={ask.type === "bank" ? "bank" : ""}>
              <p>
                <strong>
                  {ask.type === "trade"
                    ? `${words.name(by)} offers ${answerer.name} a trade`
                    : `${words.name(by)} asks ${ask.type === "bank" ? "the bank" : answerer.name}`}
                </strong>
                <br />
                {ask.type === "trade" ? `You get ${words.side(ask.give)}` : words.request(ask)}
                {ask.type === "trade" && <br />}
                {ask.type === "trade" && `You give ${words.side(ask.get)}`}
              </p>
              {request.warnings.map((warning) => (
                <p key={warning}>{warning}</p>
              ))}
              <div class="row">
                <button type="button" onClick={() => answer("decline")}>
                  Decline
                </button>
                {ask.type === "trade" && (
                  <button type="button" onClick={() => setCountering(request)}>
                    Counter
                  </button>
                )}
                <button type="button" class="yes" onClick={() => answer("approve")}>
                  {YES[ask.type]}
                </button>
              </div>
            </li>
          );
        })}
      </ul>
      {countering && countering.ask.type === "trade" && (
        <TradeSheet
          table={table}
          all={all}
          words={words}
          me={table.seats.filter((seat) => countering.ask.type === "trade" && seat.id === countering.ask.with)[0]!}
          start={{ to: countering.by, give: countering.ask.get, get: countering.ask.give, answering: countering.id }}
          act={(action) => countering.ask.type === "trade" && act(countering.ask.with, action)}
          close={() => setCountering(null)}
        />
      )}
    </>
  );
}

function Bank(props: Props & { act: Act; forBank: Request[]; toAnswer: Request[] }) {
  const { table, all, words, act, forBank, toAnswer, send } = props;
  const runsBank = table.seats.some((seat) => seat.mine && seat.id === table.banker);
  const watching = runsBank ? [] : table.requests.filter((request) => request.ask.type === "bank");
  return (
    <main class="bank">
      <header>
        <h1>{runsBank ? "You run the bank" : `${words.name(table.banker)} runs the bank`}</h1>
        {table.settings.automaticBank && <p>The bank says yes to everything, so there is nothing to approve.</p>}
        {!table.settings.automaticBank && runsBank && forBank.length === 0 && <p>Nothing to approve.</p>}
        {table.settings.centrePot && (
          <p>
            Centre pot: <strong>{words.money(table.pot)}</strong>
          </p>
        )}
      </header>

      <Answers requests={toAnswer} table={table} all={all} words={words} act={act} />
      {watching.length > 0 && (
        <section>
          <h2>Waiting for {words.name(table.banker)}</h2>
          <ul class="list">
            {watching.map((request) => (
              <li key={request.id}>
                <span>
                  <strong>{words.name(request.by)}</strong>
                  <br />
                  {words.request(request.ask)}
                </span>
              </li>
            ))}
          </ul>
        </section>
      )}

      <section>
        <h2>Players</h2>
        <ul class="list">
          {table.seats.map((seat) => (
            <li key={seat.id}>
              <span>
                <strong>{seat.name}</strong>
                <br />
                {seat.out
                  ? "Out of the game"
                  : seat.free
                    ? "Waiting for a phone"
                    : seat.online
                      ? "Connected"
                      : "Not connected"}
                {table.host && !seat.free && !seat.online && !seat.mine && !seat.out && (
                  <button type="button" class="small below" onClick={() => send({ type: "free", seat: seat.id })}>
                    Let another phone play as {seat.name}
                  </button>
                )}
                {table.host && !table.winner && <Backup seat={seat} send={send} />}
              </span>
              <span class="figures">
                <strong>{seat.cash === null ? "Private" : words.money(seat.cash)}</strong>
              </span>
            </li>
          ))}
        </ul>
      </section>

      <Ending table={table} words={words} act={act} />

      <section>
        <h2>Bank payments</h2>
        <ul class="list">
          {table.bankLog.map((line) => (
            <Entry
              key={line.id}
              line={line}
              undo={runsBank && !table.winner ? (action) => act(table.banker!, action) : null}
              {...words.bank(line)}
              words={words}
            />
          ))}
        </ul>
      </section>
    </main>
  );
}

/** For a phone without a player, once the game is under way. */
function Watching({ table, send }: { table: Table; send: (body: Body) => void }) {
  const free = table.seats.filter((seat) => seat.free);
  return (
    <main>
      <h1>{free.length > 0 ? "Who are you?" : "This game has started"}</h1>
      {free.length > 0 ? (
        <div class="stack">
          {free.map((seat) => (
            <button key={seat.id} type="button" class="main" onClick={() => send({ type: "claim", seat: seat.id })}>
              Play as {seat.name}
            </button>
          ))}
        </div>
      ) : (
        <p>
          If you were already playing, close the game on your other phone. Then ask the host to open the Bank tab and
          let another phone play as you.
        </p>
      )}
    </main>
  );
}

/** Ignores a second tap that follows too closely, so a double tap never pays twice. */
function useOnce(): (action: () => void) => void {
  const last = useRef(0);
  return (action) => {
    const now = Date.now();
    if (now - last.current < 1000) return;
    last.current = now;
    action();
  };
}
