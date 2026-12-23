import { render } from "preact";
import { useEffect, useMemo, useState } from "preact/hooks";
import { Connection, type View } from "./connection";
import "./style.css";

const INSTALL_URL = "https://github.com/infinitejest69/tabletop-banker/releases/latest/download/tabletop-banker.apk";

function App() {
  const [view, setView] = useState<View>({ online: false, snapshot: null, waiting: [] });
  const connection = useMemo(() => new Connection(`ws://${location.host}/live`, setView), []);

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
    };
  }, [connection]);

  const { online, snapshot, waiting } = view;
  const count = (snapshot?.count ?? 0) + waiting.reduce((sum, command) => sum + command.add, 0);
  // The app shows this page too, and Android marks that with "wv".
  const canInstall = /Android/.test(navigator.userAgent) && !/; wv\)/.test(navigator.userAgent);

  return (
    <main>
      <h1>Connection test</h1>
      <p>Every phone should show the same number.</p>
      <output class="count">{count}</output>
      <div class="buttons">
        <button type="button" onClick={() => connection.send(-1)}>
          Take 1
        </button>
        <button type="button" class="main" onClick={() => connection.send(1)}>
          Add 1
        </button>
      </div>
      <p role="status" class={online ? "status" : "status off"}>
        {status(view)}
      </p>
      {canInstall && (
        <p>
          You can play here in your browser. To host a game yourself, <a href={INSTALL_URL}>get the Android app</a>.
        </p>
      )}
    </main>
  );
}

function status({ online, snapshot, waiting }: View): string {
  if (!snapshot) return "Connecting to the host…";
  if (online) return snapshot.phones === 1 ? "Connected. 1 phone here." : `Connected. ${snapshot.phones} phones here.`;
  return waiting.length > 0 ? "Reconnecting. Your changes will be sent." : "Reconnecting…";
}

// Preact needs this, and browsers from before 2019 do not have it.
if (!("queueMicrotask" in window)) {
  Object.assign(window, { queueMicrotask: (task: () => void) => void Promise.resolve().then(task) });
}

render(<App />, document.getElementById("app")!);
