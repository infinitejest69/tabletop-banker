import { useState } from "preact/hooks";
import { Sheet } from "./Sheet";
import { builtText, HOTEL, mortgageValue, owned, payOffCost, saleValue, type Group, type Property } from "./property";
import type { Action, Board, Seat, Table } from "./protocol";
import type { Words } from "./words";

interface Props {
  table: Table;
  board: Board;
  all: Group[];
  words: Words;
  me: Seat;
  playing: boolean;
  act: (action: Action) => void;
  buy: () => void;
}

/** Everything the player owns, with what they can do about it. */
export function Portfolio({ table, board, all, words, me, playing, act, buy }: Props) {
  const [open, setOpen] = useState<Property | null>(null);
  const mine = all.filter((group) => owned(group, me.id, table.holdings).length > 0);
  const cardsOut = table.seats.reduce((sum, seat) => sum + seat.releaseCards, 0);
  return (
    <main class="game">
      {playing && (
        <button type="button" class="main wide" onClick={buy}>
          Buy property
        </button>
      )}
      {mine.length === 0 && <p>{me.name} has no property yet.</p>}
      {mine.map((group) => {
        const properties = owned(group, me.id, table.holdings);
        return (
          <section key={group.id} class="deeds">
            <h2 style={{ background: group.color, color: group.ink }}>
              <span>{group.name}</span>
              <span>
                {properties.length === group.properties.length
                  ? "Full set"
                  : `${properties.length} of ${group.properties.length}`}
              </span>
            </h2>
            {properties.map((property) => {
              const holding = table.holdings[property.id]!;
              return (
                <button key={property.id} type="button" class="split" onClick={() => setOpen(property)}>
                  <span>{property.name}</span>
                  <span class="quiet">
                    {holding.mortgaged ? "Mortgaged" : property.kind === "street" ? builtText(holding.level) : ""}
                  </span>
                </button>
              );
            })}
          </section>
        );
      })}

      <section>
        <h2>Release cards</h2>
        <p>
          {me.name} has {me.releaseCards === 0 ? "none" : me.releaseCards}. Keep one to leave jail later.
        </p>
        {playing && (
          <div class="actions">
            <button
              type="button"
              disabled={cardsOut >= board.releaseCards}
              onClick={() => act({ type: "keep-release-card" })}
            >
              Keep a card
            </button>
            <button type="button" disabled={me.releaseCards === 0} onClick={() => act({ type: "use-release-card" })}>
              Use a card
            </button>
          </div>
        )}
      </section>

      {open && table.holdings[open.id]?.owner === me.id && (
        <Deed
          property={open}
          table={table}
          board={board}
          words={words}
          me={me}
          playing={playing}
          act={act}
          close={() => setOpen(null)}
        />
      )}
    </main>
  );
}

interface DeedProps {
  property: Property;
  table: Table;
  board: Board;
  words: Words;
  me: Seat;
  playing: boolean;
  act: (action: Action) => void;
  close: () => void;
}

function Deed({ property, table, board, words, me, playing, act, close }: DeedProps) {
  const holding = table.holdings[property.id]!;
  const does = (action: Action) => {
    act(action);
    close();
  };
  return (
    <Sheet title={property.name} close={close}>
      <Rents property={property} level={holding.level} multiplier={board.fullSetMultiplier} words={words} />
      {playing && property.kind === "street" && !holding.mortgaged && (
        <Build group={property.group} first={property} table={table} words={words} me={me} does={does} />
      )}
      {playing && (
        <section>
          <h2>Mortgage</h2>
          {holding.mortgaged ? (
            <button
              type="button"
              class="wide first"
              onClick={() => does({ type: "pay-off-mortgage", property: property.id })}
            >
              Pay off for {words.money(payOffCost(property))}
            </button>
          ) : holding.level > 0 ? (
            <p>Sell the buildings here before you mortgage it.</p>
          ) : (
            <button type="button" class="wide first" onClick={() => does({ type: "mortgage", property: property.id })}>
              Mortgage for {words.money(mortgageValue(property))}
            </button>
          )}
        </section>
      )}
    </Sheet>
  );
}

function Rents(props: { property: Property; level: number; multiplier: number; words: Words }) {
  const { property, level, multiplier, words } = props;
  const rows: [string, string, boolean][] =
    property.kind === "street"
      ? [
          ["Rent", words.money(property.rents[0]!), false],
          ["With the full set", words.money(property.rents[0]! * multiplier), false],
          ...property.rents
            .slice(1)
            .map((rent, at): [string, string, boolean] => [builtText(at + 1), words.money(rent), level === at + 1]),
        ]
      : property.rents.map((rent, at) => [
          `${at + 1} owned`,
          property.kind === "utility" ? `${rent} × the dice` : words.money(rent),
          false,
        ]);
  return (
    <table class="rents">
      <caption class="hidden">Rent</caption>
      <tbody>
        {rows.map(([name, rent, now]) => (
          <tr key={name} class={now ? "now" : ""}>
            <th scope="row">
              {name}
              {now && " (now)"}
            </th>
            <td>{rent}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

interface BuildProps {
  group: Group;
  first: Property;
  table: Table;
  words: Words;
  me: Seat;
  does: (action: Action) => void;
}

/** Moves one street, or the whole set, straight to any level. */
function Build({ group, first, table, words, me, does }: BuildProps) {
  const mine = owned(group, me.id, table.holdings).filter((street) => !table.holdings[street.id]!.mortgaged);
  const fullSet = mine.length === group.properties.length;
  const [chosen, setChosen] = useState<string[]>(fullSet ? mine.map((street) => street.id) : [first.id]);
  const [level, setLevel] = useState<number | null>(null);
  const picked = mine.filter((street) => chosen.indexOf(street.id) >= 0);

  const steps =
    level === null ? [] : picked.map((street) => level - table.holdings[street.id]!.level).filter((step) => step !== 0);
  const up = steps.filter((step) => step > 0).reduce((sum, step) => sum + step, 0);
  const down = steps.filter((step) => step < 0).reduce((sum, step) => sum - step, 0);
  const mixed = up > 0 && down > 0;

  return (
    <section>
      <h2>Buildings</h2>
      <p class="first">
        {words.money(group.buildCost)} each, sold back for {words.money(saleValue(group))}. The bank has{" "}
        {table.housesLeft} houses and {table.hotelsLeft} hotels left.
      </p>
      {mine.length > 1 && (
        <div class="stack streets">
          {mine.map((street) => (
            <button
              key={street.id}
              type="button"
              class="split"
              aria-pressed={chosen.indexOf(street.id) >= 0}
              onClick={() =>
                setChosen((now) =>
                  now.indexOf(street.id) >= 0 ? now.filter((id) => id !== street.id) : [...now, street.id],
                )
              }
            >
              <span>{street.name}</span>
              <span>{builtText(table.holdings[street.id]!.level)}</span>
            </button>
          ))}
        </div>
      )}
      <div class="chips levels" role="group" aria-label="Build up to">
        {[0, 1, 2, 3, 4, HOTEL].map((one) => (
          <button key={one} type="button" aria-pressed={level === one} onClick={() => setLevel(one)}>
            {one === 0 ? "None" : builtText(one)}
          </button>
        ))}
      </div>
      {mixed && <p class="problem">Some of these would go up and some down. Choose fewer streets.</p>}
      <button
        type="button"
        class="main wide"
        disabled={level === null || mixed || up + down === 0}
        onClick={() => does({ type: "set-level", streets: picked.map((street) => street.id), level: level! })}
      >
        {down > 0 && !mixed
          ? `Sell for ${words.money(down * saleValue(group))}`
          : up > 0 && !mixed
            ? `Build for ${words.money(up * group.buildCost)}`
            : "Choose what to build"}
      </button>
    </section>
  );
}
