import type { GameTag } from "./protocol";

const ASK_EVERY_MS = 3_000;
const WAIT_MS = 2_000;

/** Whether `there` is a later version of the same game, because another phone took over. */
export function replaces(there: GameTag, here: GameTag): boolean {
  if (!here.id || there.id !== here.id) return false;
  return there.term !== here.term ? there.term > here.term : there.host > here.host;
}

/** Asks each address in turn whether the game went there. Returns a way to stop. */
export function findGame(here: GameTag, addresses: string[], found: (address: string) => void): () => void {
  let stopped = false;
  const ask = () => {
    for (const address of addresses) {
      const request = new XMLHttpRequest();
      request.open("GET", `http://${address}/game`);
      request.timeout = WAIT_MS;
      request.onload = () => {
        if (stopped || request.status !== 200) return;
        try {
          if (!replaces(JSON.parse(request.responseText) as GameTag, here)) return;
        } catch {
          return;
        }
        stop();
        found(address);
      };
      request.send();
    }
  };
  const timer = setInterval(ask, ASK_EVERY_MS);
  const stop = () => {
    stopped = true;
    clearInterval(timer);
  };
  return stop;
}

/** Opens the game at its new address. Pages cannot share storage, so the phone's secret goes along. */
export const follow = (address: string, phone: string): void =>
  location.replace(`http://${address}/#phone=${encodeURIComponent(phone)}`);
