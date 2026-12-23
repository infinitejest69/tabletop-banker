import { newSecret } from "./connection";

const KEY = "phone";

/**
 * This phone's secret. The app gives the host's screen its own in the address. Other phones make
 * one up and keep it, so a player gets their seat back after closing the page.
 */
export function phoneSecret(hash: string, storage: Pick<Storage, "getItem" | "setItem">): string {
  const host = /^#host=(.+)$/.exec(hash);
  if (host) return host[1]!;
  try {
    const kept = storage.getItem(KEY);
    if (kept) return kept;
    const made = newSecret();
    storage.setItem(KEY, made);
    return made;
  } catch {
    // Some private windows refuse storage. The phone keeps its seat until the page closes.
    return newSecret();
  }
}
