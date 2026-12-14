import { stale } from './errors';

export type QueryKey = Readonly<{
  origin: string;
  owner: string;
  epoch: number;
  kind: string;
  params: readonly (string | number | boolean)[];
}>;
export type ReadTicket = Readonly<{ sequence: number; revision: number }>;
type ReadState<T> = { loading: boolean; data?: T; error?: unknown };
type Reader<T> = () => Promise<T>;

export class ScopedQuery<T> {
  private sequence = 0;
  revision = 0;
  private state: ReadState<T> = { loading: true };
  private flight?: { ticket: ReadTicket; promise: Promise<T> };
  private listeners = new Set<() => void>();
  private readers = new Map<symbol, Reader<T>>();
  private disposed = false;

  constructor(readonly key: QueryKey) {}
  get active() { return this.readers.size > 0; }
  snapshot = () => this.state;
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  };
  private publish(state: ReadState<T>) {
    this.state = state;
    this.listeners.forEach(listener => listener());
  }
  watch(read: Reader<T>) {
    const watcher = Symbol();
    this.readers.set(watcher, read);
    return () => {
      this.readers.delete(watcher);
      if (!this.readers.size) this.reset();
    };
  }
  private reset() {
    this.sequence++;
    this.flight = undefined;
    this.publish({ loading: true });
  }
  invalidate() {
    this.revision++;
    this.reset();
    const read = this.readers.values().next().value;
    if (!read) return;
    return { key: this.key, promise: this.load(read), retry: () => this.load(read) };
  }
  dispose() {
    this.disposed = true;
    this.readers.clear();
    this.reset();
  }
  load(read: Reader<T>): Promise<T> {
    if (this.disposed) return Promise.reject(stale());
    if (this.flight) return this.flight.promise;
    const ticket = { sequence: ++this.sequence, revision: this.revision };
    const current = () => !this.disposed && ticket.sequence === this.sequence && ticket.revision === this.revision;
    const promise = Promise.resolve().then(() => {
      if (!current()) throw stale();
      return read();
    }).then(data => {
      if (!current()) throw stale();
      this.flight = undefined;
      this.publish({ data, loading: false });
      return data;
    }, error => {
      if (current()) {
        this.flight = undefined;
        this.publish({ error, loading: false });
      }
      throw error;
    });
    this.flight = { ticket, promise };
    this.publish({ loading: true });
    return promise;
  }
}

export class ScopedReads {
  private queries = new Map<string, ScopedQuery<unknown>>();
  query<T>(key: QueryKey): ScopedQuery<T> {
    const id = JSON.stringify([key.origin, key.owner, key.epoch, key.kind, key.params]);
    let query = this.queries.get(id);
    if (!query) {
      query = new ScopedQuery(key);
      this.queries.set(id, query);
    }
    return query as ScopedQuery<T>;
  }
  invalidate(matches: (key: QueryKey, active: boolean) => boolean) {
    return [...this.queries.values()].filter(query => matches(query.key, query.active)).flatMap(query => query.invalidate() ?? []);
  }
  clear() {
    const queries = [...this.queries.values()];
    this.queries.clear();
    queries.forEach(query => query.dispose());
  }
}
