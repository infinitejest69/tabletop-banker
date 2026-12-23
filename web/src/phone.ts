import { newSecret } from "./connection";

const KEY = "phone";

/**
 * This phone's secret. The app gives the host's screen its own in the address. Other phones make
 * one up and keep it, so a player gets their seat back after closing the page. They bring it along when
 * another phone takes over the game, because every host has its own storage.
 */
export function phoneSecret(hash: string, storage: Pick<Storage, "getItem" | "setItem">): string {
  const given = /^#(host|phone)=(.+)$/.exec(hash);
  const secret = given && decodeURIComponent(given[2]!);
  if (given && given[1] === "host") return secret!;
  try {
    if (secret) storage.setItem(KEY, secret);
    const kept = storage.getItem(KEY);
    if (kept) return kept;
    const made = newSecret();
    storage.setItem(KEY, made);
    return made;
  } catch {
    // Some private windows refuse storage. The phone keeps its seat until the page closes.
    return secret || newSecret();
  }
}
