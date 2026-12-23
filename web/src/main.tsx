import { render } from "preact";
import { useEffect, useMemo, useState } from "preact/hooks";
import { Connection, NOTHING_YET, type View } from "./connection";
import { Lobby } from "./Lobby";
import { phoneSecret } from "./phone";
import { Play } from "./Play";
import type { Body, Result } from "./protocol";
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
  const connection = useMemo(
    () => new Connection(`ws://${location.host}/live`, phone, setView, (body, result) => setProblem({ body, result })),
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
  const words = new Words(
    board ? board.currency : "",
    table ? table.seats : [],
    table ? table.settings.payday : 0,
    table ? table.pot : 0,
  );
  const send = (body: Body) => connection.send(body);

  return (
    <>
      <p role="status" class={online ? "status hidden" : "status"}>
        {status(view)}
      </p>
      {board && table && !table.started && (
        <Lobby table={table} words={words} address={view.address} busy={waiting.length > 0} send={send} />
      )}
      {board && table && table.started && (
        <Play table={table} board={board} words={words} waiting={waiting.length > 0} send={send} />
      )}
      {problem && <Explain problem={problem} words={words} send={send} close={() => setProblem(null)} />}
    </>
  );
}

function status({ online, table, waiting }: View): string {
  if (online) return "Connected";
  if (!table) return "Connecting to the host…";
  if (waiting.length === 0) return "Reconnecting to the host…";
  return waiting.length === 1
    ? "Reconnecting. 1 thing will be sent when the host is back."
    : `Reconnecting. ${waiting.length} things will be sent when the host is back.`;
}

/** Says why the host did not do something, and offers to go ahead when it was only a warning. */
function Explain(props: { problem: Problem; words: Words; send: (body: Body) => void; close: () => void }) {
  const { problem, words, send, close } = props;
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
    return (
      <Sheet title="Not enough money" close={close}>
        <p>
          This costs {words.money(result.owed)}, and there is {words.money(result.cash)} left.
          {result.couldRaise > 0 && ` Selling and mortgaging could raise ${words.money(result.couldRaise)}.`}
        </p>
      </Sheet>
    );
  }
  return (
    <Sheet title="That did not work" close={close}>
      <p>{result.reason}</p>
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

render(<App phone={phoneSecret(location.hash, storage())} />, document.getElementById("app")!);
