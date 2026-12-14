import type { Page } from '../api/contracts';

export type PageState<T> = {
  items: T[];
  next: number;
  totalPages?: number;
  totalElements?: string;
  size?: number;
  loading: boolean;
  stale: boolean;
  error?: unknown;
};
export class PagedList<T> {
  private sequence = 0;
  private listeners = new Set<() => void>();
  private state: PageState<T> = { items: [], next: 0, loading: false, stale: false };
  constructor(private key: (item: T) => string, private valid: () => boolean) {}
  snapshot = () => this.state;
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  };
  private publish(state: PageState<T>) {
    this.state = state;
    this.listeners.forEach(listener => listener());
  }
  invalidate(keepRows = false) {
    this.sequence++;
    this.publish({ items: keepRows ? this.state.items : [], next: 0, loading: false, stale: keepRows });
  }
  accept(page: Page<T>) {
    const rows = new Map((page.page === 0 ? [] : this.state.items).map(row => [this.key(row), row]));
    for (const row of page.items) rows.set(this.key(row), row);
    this.publish({ items: [...rows.values()], next: page.page + 1, totalPages: page.totalPages,
      totalElements: page.totalElements, size: page.size, loading: false, stale: false });
  }
  async load(read: (page: number) => Promise<Page<T>>) {
    const { loading, next, totalPages } = this.state;
    if (loading || !this.valid() || (totalPages !== undefined && next >= totalPages)) return;
    const sequence = ++this.sequence;
    this.publish({ ...this.state, loading: true, error: undefined });
    try {
      const page = await read(next);
      if (sequence !== this.sequence || !this.valid()) return;
      if (page.page !== next) throw new Error('Máy chủ trả sai trang.');
      this.accept(page);
    } catch (error) {
      if (sequence === this.sequence && this.valid()) this.publish({ ...this.state, loading: false, error });
    }
  }
}
