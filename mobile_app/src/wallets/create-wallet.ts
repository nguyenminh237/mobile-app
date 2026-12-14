import type { WalletInput, WalletList, WalletResponse } from '../api/contracts';
import type { Session } from '../auth/session';
import { ClientError } from '../api/errors';
import { PendingCreationStore, type PendingCreation } from './pending-creation-store';
import { normalizeWallet } from './validation';
import { walletsApi } from './api';

export class WalletCreation {
  private flight?: { epoch: number; promise: Promise<string | undefined> };
  constructor(private session: Session, public store: PendingCreationStore, private uuid: () => string,
    private onConfirmed: () => void, private synchronizeViews?: (pending: PendingCreation) => Promise<void>) {}
  private context() {
    const user = this.session.state.user;
    if (this.session.state.phase !== 'ready' || !user) throw new ClientError('stale', 'Cần xác nhận hồ sơ trước khi tiếp tục.');
    return { owner: user.id, epoch: this.session.epoch };
  }
  create(input: WalletInput): Promise<string | undefined> {
    const context = this.context();
    if (this.flight?.epoch === context.epoch) return this.flight.promise;
    return this.run(context.epoch, async () => {
      const existing = await this.store.read(context.owner); this.session.assert(context.epoch);
      if (existing) throw new ClientError('storage', 'Hãy giải quyết thao tác đã lưu trước khi tạo mới.');
      const body = JSON.stringify(normalizeWallet(input));
      const pending: PendingCreation = Object.freeze({ environment: this.store.environment, ownerId: context.owner, key: this.uuid(), method: 'POST', path: '/api/v1/wallets', body, state: 'pending' });
      await this.store.write(pending); this.session.assert(context.epoch);
      return this.send(pending, context.epoch);
    });
  }
  retry(): Promise<string | undefined> {
    const context = this.context();
    if (this.flight?.epoch === context.epoch) return this.flight.promise;
    return this.run(context.epoch, async () => {
      const pending = await this.store.read(context.owner); this.session.assert(context.epoch);
      if (!pending) return;
      if (pending.state === 'conflict') throw new ClientError('storage', 'Xung đột khóa thao tác. Cần đối chiếu yêu cầu gốc; chưa thể tạo mới.');
      return pending.state === 'confirmed' ? this.synchronize(pending, context.epoch) : this.send(pending, context.epoch);
    });
  }
  private run(epoch: number, action: () => Promise<string | undefined>) {
    const flight = Promise.resolve().then(action); this.flight = { epoch, promise: flight };
    void flight.finally(() => { if (this.flight?.promise === flight) this.flight = undefined; }).catch(() => {});
    return flight;
  }
  private async send(pending: PendingCreation, epoch: number) {
    let wallet: WalletResponse;
    try { wallet = await walletsApi(this.session).createWallet(pending); this.session.assert(epoch); }
    catch (error) {
      this.session.assert(epoch);
      if (error instanceof ClientError && error.kind === 'api') {
        if (error.code === 'IDEMPOTENCY_KEY_REUSED') await this.store.write({ ...pending, state: 'conflict' });
        else if ([400, 409, 422, 429].includes(error.status)) await this.store.clear(pending.ownerId);
      }
      throw error;
    }
    // Retain the original request if this write fails: replay still resolves the same wallet ID.
    if (typeof wallet.id !== 'string' || !/^\d+$/.test(wallet.id)) throw new ClientError('transport', 'Chưa nhận được ID ví hợp lệ. Hãy thử lại yêu cầu đã lưu.');
    const confirmed: PendingCreation = { ...pending, state: 'confirmed', walletId: wallet.id };
    await this.store.write(confirmed); this.session.assert(epoch); this.onConfirmed();
    return this.synchronize(confirmed, epoch);
  }
  private async synchronize(pending: PendingCreation, epoch: number) {
    await this.session.loadProfile(this.session.state.user?.walletSetupRequired === false); this.session.assert(epoch);
    if (this.session.state.phase !== 'ready') throw new ClientError('transport', 'Ví đã được tạo. Hãy thử tải lại hồ sơ.');
    const list: WalletList = await walletsApi(this.session).listWallets(); this.session.assert(epoch);
    if (!list.items.some(w => w.id === pending.walletId)) throw new ClientError('transport', 'Đã có biên nhận tạo ví. Chưa đồng bộ được ví này trong danh sách.');
    await this.synchronizeViews?.(pending);
    this.session.assert(epoch);
    await this.store.clear(pending.ownerId); this.session.assert(epoch);
    return pending.walletId;
  }
}
