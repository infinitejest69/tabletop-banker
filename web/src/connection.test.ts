import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { Connection, SILENCE_MS, type Command, type Snapshot, type View } from "./connection";

class FakeSocket {
  static readonly OPEN = 1;
  static all: FakeSocket[] = [];
  readyState = 0;
  sent: Command[] = [];
  onopen: (() => void) | null = null;
  onmessage: ((event: { data: string }) => void) | null = null;
  onclose: (() => void) | null = null;
  constructor() {
    FakeSocket.all.push(this);
  }
  send(text: string) {
    this.sent.push(JSON.parse(text) as Command);
  }
  close() {
    this.readyState = 3;
  }
  accept() {
    this.readyState = 1;
    this.onopen?.();
  }
  say(count: number, applied: string[] = []) {
    this.onmessage?.({ data: JSON.stringify({ count, phones: 1, applied } satisfies Snapshot) });
  }
}

let view: View;
let connection: Connection;
const latest = () => FakeSocket.all.at(-1)!;

beforeEach(() => {
  vi.useFakeTimers();
  vi.stubGlobal("WebSocket", FakeSocket);
  FakeSocket.all = [];
  connection = new Connection("ws://host/live", (next) => (view = next));
  connection.open();
  latest().accept();
  latest().say(0);
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

test("a confirmed command stops waiting", () => {
  connection.send(1);
  expect(view.waiting).toHaveLength(1);
  latest().say(1, [view.waiting[0]!.id]);
  expect(view).toMatchObject({ online: true, snapshot: { count: 1 }, waiting: [] });
});

test("taps made offline are sent once the host is back", () => {
  latest().onclose?.();
  expect(view.online).toBe(false);
  connection.send(1);
  connection.send(1);
  vi.advanceTimersByTime(300);
  expect(FakeSocket.all).toHaveLength(2);
  latest().accept();
  expect(latest().sent).toEqual(view.waiting);
  expect(latest().sent).toHaveLength(2);
});

test("a silent connection counts as lost, and is replaced", () => {
  vi.advanceTimersByTime(SILENCE_MS);
  expect(view.online).toBe(false);
  vi.advanceTimersByTime(300);
  expect(FakeSocket.all).toHaveLength(2);
});

test("waking reconnects at once when offline, and does nothing when online", () => {
  connection.wake();
  expect(FakeSocket.all).toHaveLength(1);
  latest().onclose?.();
  connection.wake();
  expect(FakeSocket.all).toHaveLength(2);
});
