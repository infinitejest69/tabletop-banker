import { useState } from "preact/hooks";
import { Sheet } from "./Sheet";
import { mortgageValue, owned, saleValue, type Group } from "./property";
import type { Action, Body, Debt, Table } from "./protocol";
import type { Words } from "./words";

type Play = Extract<Body, { type: "play" }>;

interface Props {
  body: Play;
  owed: number;
  table: Table;
  all: Group[];
  words: Words;
  send: (body: Body) => void;
  close: () => void;
}

/** When a player cannot pay: what they could sell or mortgage, and bankruptcy if that is not enough. */
export function RaiseSheet({ body, owed, table, all, words, send, close }: Props) {
  const [sure, setSure] = useState(false);
  const me = table.seats.filter((seat) => seat.id === body.seat)[0]!;
  const cash = me.cash || 0;
  const act = (action: Action) => send({ type: "play", seat: me.id, action });

  const options: { action: Action; label: string; amount: number }[] = [];
  let couldRaise = 0;
  for (const group of all) {
    const mine = owned(group, me.id, table.holdings);
    const built = mine.filter((street) => table.holdings[street.id]!.level > 0);
    const sale = built.reduce((sum, street) => sum + table.holdings[street.id]!.level, 0) * saleValue(group);
    const loans = mine.filter((property) => !table.holdings[property.id]!.mortgaged);
    couldRaise += sale + loans.reduce((sum, property) => sum + mortgageValue(property), 0);
    if (built.length > 0) {
      options.push({
        action: { type: "set-level", streets: built.map((street) => street.id), level: 0 },
        label: `Sell all ${group.name} buildings`,
        amount: sale,
      });
    } else {
      for (const property of loans) {
        options.push({
          action: { type: "mortgage", property: property.id },
          label: `Mortgage ${property.name}`,
          amount: mortgageValue(property),
        });
      }
    }
  }
  const asked = table.requests.filter((request) => request.by === me.id && request.ask.type === "bank");
  const waiting = asked.length > 0;
  const isAsked = (action: Action) =>
    asked.some(({ ask }) => {
      if (ask.type !== "bank") return false;
      if (ask.action.type === "mortgage") return action.type === "mortgage" && action.property === ask.action.property;
      return (
        ask.action.type === "set-level" && action.type === "set-level" && action.streets[0] === ask.action.streets[0]
      );
    });
  const debt = debtOf(body.action, table);
  const hopeless = cash + couldRaise < owed;

  if (cash >= owed) {
    return (
      <Sheet title="You have enough now" close={close}>
        <p>
          {me.name} has {words.money(cash)}, and this costs {words.money(owed)}.
        </p>
        <button
          type="button"
          class="main wide"
          onClick={() => {
            send(body);
            close();
          }}
        >
          Pay {words.money(owed)}
        </button>
      </Sheet>
    );
  }
  return (
    <Sheet title="Not enough money" close={close}>
      <p>
        This costs {words.money(owed)}, and {me.name} has {words.money(cash)}.{" "}
        {hopeless
          ? couldRaise > 0
            ? `Selling and mortgaging everything would only raise ${words.money(couldRaise)}.`
            : "There is nothing left to sell or mortgage."
          : `Raise ${words.money(owed - cash)} more to pay it.`}
      </p>
      {debt && <p>You could also close this and offer someone a trade.</p>}
      {waiting && <p role="status">Waiting for {words.name(table.banker)} to approve.</p>}
      {options.length > 0 && !(hopeless && debt) && (
        <div class="stack options">
          {options.map((option) => (
            <button
              key={option.label}
              type="button"
              class="split"
              disabled={isAsked(option.action)}
              onClick={() => act(option.action)}
            >
              <span>{option.label}</span>
              <strong>+{words.money(option.amount)}</strong>
            </button>
          ))}
        </div>
      )}
      {hopeless && debt && !sure && (
        <button type="button" class="wide danger" onClick={() => setSure(true)}>
          Declare bankruptcy
        </button>
      )}
      {hopeless && debt && sure && (
        <>
          <p class="strong">
            {me.name} will be out of the game. {heir(body.action, table, words)}
          </p>
          <button
            type="button"
            class="wide danger"
            onClick={() => {
              act({ type: "go-bankrupt", debt });
              close();
            }}
          >
            Yes, {me.name} is bankrupt
          </button>
        </>
      )}
    </Sheet>
  );
}

/** Only a bill, or a payment the rules demand, can bankrupt a player. */
function debtOf(action: Action, table: Table): Debt | null {
  if (action.type === "approve") {
    const bill = table.requests.some((request) => request.id === action.request && request.ask.type === "money");
    return bill ? { type: "bill", request: action.request } : null;
  }
  if (action.type === "pay-rent" || action.type === "pay-fee" || action.type === "pay-repairs")
    return { type: "payment", payment: action };
  if (action.type === "pay" && action.to.length === 1 && action.to[0]!.type !== "player")
    return { type: "payment", payment: action };
  return null;
}

function heir(action: Action, table: Table, words: Words): string {
  let owner: string | undefined;
  if (action.type === "pay-rent") owner = table.holdings[action.property]?.owner;
  if (action.type === "approve") owner = table.requests.filter((request) => request.id === action.request)[0]?.by;
  return owner ? `${words.name(owner)} gets everything they own.` : "Everything they own goes to the bank.";
}
