import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { Connection, SILENCE_MS, type View } from "./connection";
import type { Body, Message, Result, Update } from "./protocol";

const PHONE = "this-phones-secret";

class FakeSocket {
  static readonly OPEN = 1;
  static all: FakeSocket[] = [];
  readyState = 0;
  sent: unknown[] = [];
  onopen: (() => void) | null = null;
  onmessage: ((event: { data: string }) => void) | null = null;
  onclose: (() => void) | null = null;
  constructor() {
    FakeSocket.all.push(this);
  }
  send(text: string) {
    this.sent.push(JSON.parse(text));
  }
  close() {
    this.readyState = 3;
  }
  accept() {
    this.readyState = 1;
    this.onopen?.();
  }
  say(update: Partial<Update>) {
    this.onmessage?.({ data: JSON.stringify(update) });
  }
}

let view: View;
let connection: Connection;
let problems: { body: Body; result: Result }[];
const latest = () => FakeSocket.all[FakeSocket.all.length - 1]!;
const join = (name: string): Body => ({ type: "join", name });

beforeEach(() => {
  vi.useFakeTimers();
  vi.stubGlobal("WebSocket", FakeSocket);
  FakeSocket.all = [];
  problems = [];
  connection = new Connection(
    "ws://host/live",
    PHONE,
    (next) => (view = next),
    (body, result) => problems.push({ body, result }),
  );
  connection.open();
  latest().accept();
  latest().say({ type: "table" });
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

test("the phone says who it is before anything else", () => {
  connection.send(join("Ann"));
  expect(latest().sent[0]).toEqual({ phone: PHONE });
  expect(latest().sent).toHaveLength(2);
});

test("an answered message stops waiting", () => {
  connection.send(join("Ann"));
  expect(view.waiting).toHaveLength(1);
  latest().say({ type: "reply", id: view.waiting[0]!.id, result: { type: "done" } });
  expect(view.waiting).toEqual([]);
  expect(problems).toEqual([]);
});

test("a refusal is reported with what was asked", () => {
  connection.send(join("Ann"));
  const result: Result = { type: "refused", reason: "No" };
  latest().say({ type: "reply", id: view.waiting[0]!.id, result });
  expect(problems).toEqual([{ body: join("Ann"), result }]);
});

test("messages sent offline go out, in order, once the host is back", () => {
  latest().onclose?.();
  expect(view.online).toBe(false);
  connection.send(join("Ann"));
  connection.send(join("Ben"));
  vi.advanceTimersByTime(300);
  expect(FakeSocket.all).toHaveLength(2);
  latest().accept();
  expect(latest().sent).toEqual([{ phone: PHONE }, ...view.waiting]);
  expect((latest().sent[1] as Message).body).toEqual(join("Ann"));
});

test("a silent connection counts as lost, and is replaced", () => {
  vi.advanceTimersByTime(SILENCE_MS);
  expect(view.online).toBe(false);
  vi.advanceTimersByTime(300);
  expect(FakeSocket.all).toHaveLength(2);
});

test("a beat keeps the connection alive", () => {
  vi.advanceTimersByTime(SILENCE_MS - 1);
  latest().say({ type: "beat", address: "192.168.0.7:8080" });
  vi.advanceTimersByTime(SILENCE_MS - 1);
  expect(view).toMatchObject({ online: true, address: "192.168.0.7:8080" });
});

test("waking reconnects at once when offline, and does nothing when online", () => {
  connection.wake();
  expect(FakeSocket.all).toHaveLength(1);
  latest().onclose?.();
  connection.wake();
  expect(FakeSocket.all).toHaveLength(2);
});
