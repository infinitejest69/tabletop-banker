import { render } from "preact";
import { useEffect, useMemo, useState } from "preact/hooks";
import { Connection, NOTHING_YET, type View } from "./connection";
import { Lobby } from "./Lobby";
import { findGame, follow } from "./moved";
import { phoneSecret } from "./phone";
import { Play } from "./Play";
import { groups, type Group } from "./property";
import type { Body, Result, Table } from "./protocol";
import { RaiseSheet } from "./RaiseSheet";
import { Sheet } from "./Sheet";
import "./style.css";
import { Words } from "./words";

interface Problem {
  body: Body;
  result: Exclude<Result, { type: "done" }>;
}

function App({ phone }: { phone: string }) {
  const [view, setView] = useState<View>(NOTHING_YET);
  const [problem, setProblem] = useState<Problem | null>(null);
  const [bidProblem, setBidProblem] = useState<string | null>(null);
  const connection = useMemo(
    () =>
      new Connection(`ws://${location.host}/live`, phone, setView, (body, result) => {
        if (body.type === "play" && body.action.type === "bid" && result.type === "refused")
          setBidProblem(result.reason);
        else setProblem({ body, result });
      }),
    [phone],
  );

  useEffect(() => {
    connection.open();
    const wake = () => {
      if (document.visibilityState === "visible") connection.wake();
    };
    document.addEventListener("visibilitychange", wake);
    window.addEventListener("online", wake);
    window.addEventListener("pageshow", wake);
    return () => {
      document.removeEventListener("visibilitychange", wake);
      window.removeEventListener("online", wake);
      window.removeEventListener("pageshow", wake);
      connection.close();
    };
  }, [connection]);

  const { board, table, online, waiting } = view;
  // The app itself moves the host's own screen.
  const movedTo = table && !table.host ? table.movedTo : null;
  useEffect(() => {
    if (movedTo) follow(movedTo, phone);
  }, [movedTo, phone]);
  const keepers = table ? table.keepers.filter((address) => address !== location.host).join() : "";
  useEffect(() => {
    if (online || !keepers || !table || !table.game) return;
    return findGame(table.game, keepers.split(","), (address) => follow(address, phone));
  }, [online, keepers, phone]);
  const words = new Words(board, table);
  const all = useMemo(() => (board ? groups(board) : []), [board]);
  const send = (body: Body) => {
    setBidProblem(null);
    connection.send(body);
  };

  return (
    <>
      <p role="status" class={online ? "status hidden" : "status"}>
        {status(view)}
      </p>
      {board && table && !table.started && (
        <Lobby
          table={table}
          board={board}
          failed={problem !== null}
          words={words}
          address={view.address}
          busy={waiting.length > 0}
          send={send}
        />
      )}
      {board && table && table.started && (
        <Play
          table={table}
          board={board}
          all={all}
          words={words}
          waiting={waiting.length > 0}
          bidProblem={bidProblem}
          send={send}
        />
      )}
      {problem && table && (
        <Explain problem={problem} table={table} all={all} words={words} send={send} close={() => setProblem(null)} />
      )}
    </>
  );
}

function status({ online, table, waiting }: View): string {
  if (online) return "Connected";
  if (!table) return "Connecting to the host…";
  const backups = table.seats.filter((seat) => seat.keeps && !seat.mine).map((seat) => seat.name);
  if (waiting.length === 0) {
    if (backups.length === 0) return "Reconnecting to the host…";
    return `Reconnecting to the host… If its phone is off, ${backups.join(" or ")} can take over in the app.`;
  }
  return waiting.length === 1
    ? "Reconnecting. 1 thing will be sent when the host is back."
    : `Reconnecting. ${waiting.length} things will be sent when the host is back.`;
}

/** Says why the host did not do something, and offers to go ahead when it was only a warning. */
function Explain(props: {
  problem: Problem;
  table: Table;
  all: Group[];
  words: Words;
  send: (body: Body) => void;
  close: () => void;
}) {
  const { problem, table, all, words, send, close } = props;
  const { body, result } = problem;
  if (result.type === "warned") {
    return (
      <Sheet title="Are you sure?" close={close}>
        {result.warnings.map((warning) => (
          <p key={warning}>{warning}</p>
        ))}
        <button
          type="button"
          class="main wide"
          onClick={() => {
            if (body.type === "play") send({ ...body, override: true });
            close();
          }}
        >
          Go ahead anyway
        </button>
      </Sheet>
    );
  }
  if (result.type === "cannot-pay") {
    if (body.type !== "play") return null;
    return (
      <RaiseSheet body={body} owed={result.owed} table={table} all={all} words={words} send={send} close={close} />
    );
  }
  return (
    <Sheet title="That did not work" close={close}>
      <p class="lines">{result.reason}</p>
    </Sheet>
  );
}

// Preact needs this, and browsers from before 2019 do not have it.
if (!("queueMicrotask" in window)) {
  Object.assign(window, { queueMicrotask: (task: () => void) => void Promise.resolve().then(task) });
}

function storage(): Pick<Storage, "getItem" | "setItem"> {
  try {
    return window.localStorage;
  } catch {
    return { getItem: () => null, setItem: () => undefined };
  }
}

const phone = phoneSecret(location.hash, storage());
// Someone might share the address, and the secret must not go with it.
if (/^#phone=/.test(location.hash)) history.replaceState(null, "", location.pathname);
render(<App phone={phone} />, document.getElementById("app")!);
