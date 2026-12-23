export interface Snapshot {
  count: number;
  phones: number;
  applied: string[];
}

export interface Command {
  id: string;
  add: number;
}

export interface View {
  online: boolean;
  snapshot: Snapshot | null;
  /** Commands the host has not confirmed yet. */
  waiting: Command[];
}

/** The host repeats its state every 4 seconds, so this long without any means the link is dead. */
export const SILENCE_MS = 9_000;
const RETRY_MS = [300, 1_000, 2_000, 4_000];

/** Keeps a phone in step with the host, through sleep and lost wifi. */
export class Connection {
  private socket: WebSocket | null = null;
  private silence: ReturnType<typeof setTimeout> | undefined;
  private retry: ReturnType<typeof setTimeout> | undefined;
  private attempts = 0;
  private view: View = { online: false, snapshot: null, waiting: [] };

  constructor(
    private readonly url: string,
    private readonly onChange: (view: View) => void,
  ) {}

  open(): void {
    this.drop();
    const socket = new WebSocket(this.url);
    this.socket = socket;
    this.listenForSilence();
    socket.onopen = () => {
      // The host ignores any it already has, so sending them all again is safe.
      for (const command of this.view.waiting) socket.send(JSON.stringify(command));
    };
    socket.onmessage = (event) => {
      this.attempts = 0;
      this.listenForSilence();
      const snapshot = JSON.parse(String(event.data)) as Snapshot;
      const waiting = this.view.waiting.filter((command) => !snapshot.applied.includes(command.id));
      this.show({ online: true, snapshot, waiting });
    };
    socket.onclose = () => this.lost();
  }

  send(add: number): void {
    const command = { id: newId(), add };
    this.show({ ...this.view, waiting: [...this.view.waiting, command] });
    if (this.socket?.readyState === WebSocket.OPEN) this.socket.send(JSON.stringify(command));
  }

  /** Call when the phone wakes or finds a network, to skip the rest of the wait. */
  wake(): void {
    this.attempts = 0;
    if (!this.view.online) this.open();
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
function newId(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
}
