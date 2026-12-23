import { useState } from "preact/hooks";
import { Sheet } from "./Sheet";
import type { Group } from "./property";
import type { Action, Seat, Table } from "./protocol";
import type { Words } from "./words";

interface Props {
  table: Table;
  all: Group[];
  words: Words;
  me: Seat;
  act: (action: Action) => void;
  close: () => void;
}

/** Pick a set, then see every property in it, with who owns what. */
export function BuySheet({ table, all, words, me, act, close }: Props) {
  const [picked, setPicked] = useState<Group>(all[0]!);
  const asked = (id: string) =>
    table.requests.some(
      ({ by, ask }) =>
        by === me.id &&
        ask.type === "bank" &&
        (ask.action.type === "buy" || ask.action.type === "start-auction") &&
        ask.action.property === id,
    );
  const inAuction = (id: string) =>
    (table.auction !== null && table.auction.property === id) || table.auctionQueue.indexOf(id) >= 0;
  return (
    <Sheet title="Buy property" close={close}>
      <SetPicker all={all} picked={picked} pick={setPicked} />
      <h2>{picked.name}</h2>
      <ul class="list">
        {picked.properties.map((property) => {
          const holding = table.holdings[property.id];
          return (
            <li key={property.id}>
              <span>
                <strong>{property.name}</strong>
                <br />
                {holding
                  ? `${holding.owner === me.id ? "Yours" : `Owned by ${words.name(holding.owner)}`}`
                  : words.money(property.price)}
              </span>
              {!holding && (
                <span class="row">
                  {inAuction(property.id) || asked(property.id) ? (
                    <span>{asked(property.id) ? "Asked" : "In auction"}</span>
                  ) : (
                    (["start-auction", "buy"] as const).map((type) => (
                      <button
                        key={type}
                        type="button"
                        class={type === "buy" ? "small main" : "small"}
                        aria-label={`${type === "buy" ? "Buy" : "Auction"} ${property.name}`}
                        onClick={() => {
                          act({ type, property: property.id });
                          close();
                        }}
                      >
                        {type === "buy" ? "Buy" : "Auction"}
                      </button>
                    ))
                  )}
                </span>
              )}
            </li>
          );
        })}
      </ul>
    </Sheet>
  );
}

export function SetPicker(props: { all: Group[]; picked: Group | null; pick: (group: Group) => void }) {
  return (
    <div class="chips" role="group" aria-label="Sets">
      {props.all.map((group) => (
        <button
          key={group.id}
          type="button"
          class="set"
          aria-pressed={props.picked === group}
          style={{ background: group.color, color: group.ink }}
          onClick={() => props.pick(group)}
        >
          {group.name}
        </button>
      ))}
    </div>
  );
}
