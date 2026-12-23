import type { Board, Body, Message, Result, Table, Update } from "./protocol";

export interface View {
  online: boolean;
  board: Board | null;
  table: Table | null;
  /** Where other phones can join. Null when the host is not on wifi. */
  address: string | null;
  /** Messages the host has not answered yet. */
  waiting: Message[];
}

export const NOTHING_YET: View = { online: false, board: null, table: null, address: null, waiting: [] };

/** The host says something every 4 seconds, so this long without any means the link is dead. */
export const SILENCE_MS = 9_000;
const RETRY_MS = [300, 1_000, 2_000, 4_000];

/** Keeps a phone in step with the host, through sleep and lost wifi. */
export class Connection {
  private socket: WebSocket | null = null;
  private silence: ReturnType<typeof setTimeout> | undefined;
  private retry: ReturnType<typeof setTimeout> | undefined;
  private attempts = 0;
  private view = NOTHING_YET;

  constructor(
    private readonly url: string,
    /** The secret that tells the host which players this phone holds. */
    private readonly phone: string,
    private readonly onChange: (view: View) => void,
    /** Called with the host's answer, unless it simply did what was asked. */
    private readonly onProblem: (body: Body, result: Exclude<Result, { type: "done" }>) => void,
  ) {}

  open(): void {
    this.drop();
    const socket = new WebSocket(this.url);
    this.socket = socket;
    this.listenForSilence();
    socket.onopen = () => {
      socket.send(JSON.stringify({ phone: this.phone }));
      // The host remembers what it has already done, so sending these again is safe.
      for (const message of this.view.waiting) socket.send(JSON.stringify(message));
    };
    socket.onmessage = (event) => {
      this.attempts = 0;
      this.listenForSilence();
      this.hear(JSON.parse(String(event.data)) as Update);
    };
    socket.onclose = () => this.lost();
  }

  close(): void {
    this.drop();
  }

  send(body: Body): void {
    const message = { id: newSecret(), body };
    this.show({ ...this.view, waiting: [...this.view.waiting, message] });
    if (this.socket && this.socket.readyState === WebSocket.OPEN) this.socket.send(JSON.stringify(message));
  }

  /** Call when the phone wakes or finds a network, to skip the rest of the wait. */
  wake(): void {
    this.attempts = 0;
    if (!this.view.online) this.open();
  }

  private hear(update: Update): void {
    switch (update.type) {
      case "board":
        return this.show({ ...this.view, board: update.board });
      case "beat":
        return this.show({ ...this.view, address: update.address });
      case "table":
        return this.show({ ...this.view, online: true, table: update });
      case "reply": {
        const answered = this.view.waiting.filter((message) => message.id === update.id)[0];
        if (!answered) return;
        this.show({ ...this.view, waiting: this.view.waiting.filter((message) => message !== answered) });
        if (update.result.type !== "done") this.onProblem(answered.body, update.result);
      }
    }
  }

  private lost(): void {
    this.drop();
    this.show({ ...this.view, online: false });
    const wait = RETRY_MS[Math.min(this.attempts++, RETRY_MS.length - 1)];
    this.retry = setTimeout(() => this.open(), wait);
  }

  private listenForSilence(): void {
    clearTimeout(this.silence);
    this.silence = setTimeout(() => this.lost(), SILENCE_MS);
  }

  private drop(): void {
    clearTimeout(this.silence);
    clearTimeout(this.retry);
    if (!this.socket) return;
    this.socket.onopen = this.socket.onmessage = this.socket.onclose = null;
    this.socket.close();
    this.socket = null;
  }

  private show(view: View): void {
    this.view = view;
    this.onChange(view);
  }
}

/** crypto.randomUUID only works on https pages, and the host serves plain http. */
export function newSecret(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
}
